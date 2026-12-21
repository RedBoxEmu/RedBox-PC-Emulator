package com.rimvydop.redboxpcemulator

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceView
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

data class RedBoxRecordingSpec(
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrateBps: Int
)

/**
 * Pure-Kotlin helper for RedBox v2.0.0 MP4 Screen Recorder encoder sizing & formatting.
 * Fully unit-testable on the JVM.
 */
object RedBoxRecorderSpecHelper {
    const val DEFAULT_MAX_LONG_EDGE = 1280
    const val DEFAULT_FPS = 24
    const val MAX_RECORDING_SECONDS = 30 * 60L // 30 minutes safety cap

    fun computeRecordingSpec(
        sourceWidth: Int,
        sourceHeight: Int,
        maxLongEdge: Int = DEFAULT_MAX_LONG_EDGE,
        fps: Int = DEFAULT_FPS
    ): RedBoxRecordingSpec {
        val safeSrcW = sourceWidth.coerceAtLeast(320)
        val safeSrcH = sourceHeight.coerceAtLeast(240)
        val longEdge = maxOf(safeSrcW, safeSrcH)
        val scale = if (longEdge > maxLongEdge) {
            maxLongEdge.toFloat() / longEdge.toFloat()
        } else {
            1.0f
        }

        // Round to multiples of 16 for universal Adreno/Mali/Exynos H.264 encoder compatibility
        val alignedW = (((safeSrcW * scale).toInt() / 16) * 16).coerceIn(320, maxLongEdge)
        val alignedH = (((safeSrcH * scale).toInt() / 16) * 16).coerceIn(240, maxLongEdge)
        val safeFps = fps.coerceIn(15, 30)

        // ~0.16 bits/pixel/frame gives crisp desktop text & smooth motion at 2.5 - 6.0 Mbps
        val estimatedBitrate = (alignedW.toLong() * alignedH.toLong() * safeFps.toLong() * 16L / 100L).toInt()
        val bitrateBps = estimatedBitrate.coerceIn(2_500_000, 6_000_000)

        return RedBoxRecordingSpec(
            width = alignedW,
            height = alignedH,
            fps = safeFps,
            bitrateBps = bitrateBps
        )
    }

    fun formatDuration(elapsedSeconds: Long): String {
        val safe = elapsedSeconds.coerceAtLeast(0L)
        val mins = safe / 60L
        val secs = safe % 60L
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    fun buildRecordingFileName(vmName: String, timestamp: String): String {
        val safeVm = vmName.replace(Regex("""[^A-Za-z0-9_-]"""), "_")
            .trim('_')
            .take(24)
            .ifBlank { "VM" }
        return "RedBox_${safeVm}_${timestamp}.mp4"
    }
}

/**
 * RedBox v2.0.0 Built-in Hardware H.264 MP4 Screen Recorder.
 *
 * Captures frames directly from the VM SurfaceView via PixelCopy onto a hardware
 * MediaCodec H.264 input Surface and muxes into an MP4 file saved to Android's
 * Movies/RedBox/ gallery (zero MediaProjection permission dialogs, works with both
 * RGE v3.0 GPU and SDL2 backends!).
 */
class RedBoxScreenRecorder(private val context: Context) {
    companion object {
        private const val TAG = "RedBoxRecorder"
    }

    private val recording = AtomicBoolean(false)
    private val copyInFlight = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var mediaCodec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var mediaMuxer: MediaMuxer? = null
    private var muxerStarted = false
    private var videoTrackIndex = -1

    private var frameBitmap: Bitmap? = null
    private var tempFile: File? = null
    private var currentVmName: String = "VM"
    private var activeSurfaceView: SurfaceView? = null
    private var spec: RedBoxRecordingSpec = RedBoxRecorderSpecHelper.computeRecordingSpec(1280, 720)
    private var startTimeMs: Long = 0L
    private var lastTickSec: Long = -1L

    private var onTickCallback: ((Long) -> Unit)? = null
    private var onFinishCallback: ((Boolean, String) -> Unit)? = null

    private val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val bufferInfo = MediaCodec.BufferInfo()

    val isRecording: Boolean
        get() = recording.get()

    fun start(
        surfaceView: SurfaceView?,
        vmName: String,
        onTickSeconds: (Long) -> Unit,
        onFinished: (Boolean, String) -> Unit
    ): Boolean {
        if (surfaceView == null || surfaceView.width <= 0 || surfaceView.height <= 0 ||
            !surfaceView.holder.surface.isValid
        ) {
            onFinished(false, "VM display surface is not ready yet")
            return false
        }
        if (!recording.compareAndSet(false, true)) {
            return false
        }

        currentVmName = vmName
        activeSurfaceView = surfaceView
        onTickCallback = onTickSeconds
        onFinishCallback = onFinished
        spec = RedBoxRecorderSpecHelper.computeRecordingSpec(surfaceView.width, surfaceView.height)
        startTimeMs = System.currentTimeMillis()
        lastTickSec = 0L
        muxerStarted = false
        videoTrackIndex = -1
        copyInFlight.set(false)

        val thread = HandlerThread("RedBoxMp4Recorder")
        thread.start()
        workerThread = thread
        val handler = Handler(thread.looper)
        workerHandler = handler

        handler.post {
            if (!initEncoderOnWorker()) {
                cleanupAndPublishOnWorker(success = false, errorMsg = "Could not initialize H.264 encoder")
                return@post
            }
            mainHandler.post { onTickCallback?.invoke(0L) }
            RedBoxSupportLog.add("Started MP4 recording (${spec.width}x${spec.height} @ ${spec.fps} FPS) for '$vmName'")
            scheduleNextFrameOnWorker()
        }
        return true
    }

    fun stop() {
        if (!recording.compareAndSet(true, false)) {
            return
        }
        workerHandler?.post {
            cleanupAndPublishOnWorker(success = true, errorMsg = null)
        }
    }

    private fun initEncoderOnWorker(): Boolean {
        return try {
            val cacheFile = File(context.cacheDir, "redbox_rec_${System.currentTimeMillis()}.mp4")
            tempFile = cacheFile

            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, spec.width, spec.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, spec.bitrateBps)
                setInteger(MediaFormat.KEY_FRAME_RATE, spec.fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }

            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surf = codec.createInputSurface()
            codec.start()

            val muxer = MediaMuxer(cacheFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val bmp = Bitmap.createBitmap(spec.width, spec.height, Bitmap.Config.ARGB_8888)

            mediaCodec = codec
            inputSurface = surf
            mediaMuxer = muxer
            frameBitmap = bmp
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Encoder init failed", t)
            false
        }
    }

    private fun scheduleNextFrameOnWorker() {
        if (!recording.get()) return
        val handler = workerHandler ?: return

        val elapsedSec = ((System.currentTimeMillis() - startTimeMs) / 1000L).coerceAtLeast(0L)
        if (elapsedSec != lastTickSec) {
            lastTickSec = elapsedSec
            mainHandler.post { onTickCallback?.invoke(elapsedSec) }
        }
        if (elapsedSec >= RedBoxRecorderSpecHelper.MAX_RECORDING_SECONDS) {
            stop()
            return
        }

        val sv = activeSurfaceView
        val bmp = frameBitmap
        if (sv != null && bmp != null && !bmp.isRecycled && sv.holder.surface.isValid &&
            copyInFlight.compareAndSet(false, true)
        ) {
            try {
                PixelCopy.request(
                    sv,
                    bmp,
                    { result ->
                        copyInFlight.set(false)
                        if (result == PixelCopy.SUCCESS && recording.get()) {
                            encodeBitmapFrameOnWorker(bmp)
                        }
                    },
                    handler
                )
            } catch (t: Throwable) {
                copyInFlight.set(false)
                Log.w(TAG, "PixelCopy frame skipped: ${t.message}")
            }
        }

        val framePeriodMs = (1000L / spec.fps.coerceAtLeast(15)).coerceAtLeast(33L)
        handler.postDelayed({ scheduleNextFrameOnWorker() }, framePeriodMs)
    }

    private fun encodeBitmapFrameOnWorker(bmp: Bitmap) {
        val surf = inputSurface ?: return
        if (!surf.isValid || bmp.isRecycled) return
        try {
            val canvas = surf.lockCanvas(null)
            try {
                val dst = Rect(0, 0, canvas.width, canvas.height)
                canvas.drawBitmap(bmp, null, dst, drawPaint)
            } finally {
                surf.unlockCanvasAndPost(canvas)
            }
            drainEncoderOnWorker(endOfStream = false)
        } catch (t: Throwable) {
            Log.w(TAG, "Frame encode skipped: ${t.message}")
        }
    }

    private fun drainEncoderOnWorker(endOfStream: Boolean) {
        val codec = mediaCodec ?: return
        val muxer = mediaMuxer ?: return

        if (endOfStream) {
            try {
                codec.signalEndOfInputStream()
            } catch (_: Throwable) {}
        }

        var loops = 0
        while (loops < 64) {
            loops++
            val outputIndex = try {
                codec.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            } catch (_: Throwable) {
                break
            }

            if (outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) break
            } else if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!muxerStarted) {
                    videoTrackIndex = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxerStarted = true
                }
            } else if (outputIndex >= 0) {
                val encodedData = codec.getOutputBuffer(outputIndex)
                if (encodedData != null && bufferInfo.size > 0 &&
                    (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                    muxerStarted && videoTrackIndex >= 0
                ) {
                    encodedData.position(bufferInfo.offset)
                    encodedData.limit(bufferInfo.offset + bufferInfo.size)
                    muxer.writeSampleData(videoTrackIndex, encodedData, bufferInfo)
                }
                codec.releaseOutputBuffer(outputIndex, false)
                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    break
                }
            }
        }
    }

    private fun cleanupAndPublishOnWorker(success: Boolean, errorMsg: String?) {
        recording.set(false)
        workerHandler?.removeCallbacksAndMessages(null)

        if (success && mediaCodec != null && muxerStarted) {
            try {
                drainEncoderOnWorker(endOfStream = true)
            } catch (t: Throwable) {
                Log.w(TAG, "Drain EOS warning: ${t.message}")
            }
        }

        try { mediaCodec?.stop() } catch (_: Throwable) {}
        try { mediaCodec?.release() } catch (_: Throwable) {}
        mediaCodec = null

        try { inputSurface?.release() } catch (_: Throwable) {}
        inputSurface = null

        val hadFrames = muxerStarted
        try { if (muxerStarted) mediaMuxer?.stop() } catch (_: Throwable) {}
        try { mediaMuxer?.release() } catch (_: Throwable) {}
        mediaMuxer = null
        muxerStarted = false

        try { frameBitmap?.recycle() } catch (_: Throwable) {}
        frameBitmap = null
        activeSurfaceView = null

        val rawFile = tempFile
        tempFile = null

        var finalOk = false
        var finalMsg = errorMsg ?: "No frames recorded"

        if (success && hadFrames && rawFile != null && rawFile.exists() && rawFile.length() > 1024L) {
            val savedPath = publishMp4ToGallery(rawFile, currentVmName)
            if (savedPath != null) {
                finalOk = true
                finalMsg = savedPath
                RedBoxSupportLog.add("Saved VM MP4 video: $savedPath")
            } else {
                finalMsg = "Could not save MP4 video file"
            }
        }

        try { rawFile?.delete() } catch (_: Throwable) {}

        val cb = onFinishCallback
        onFinishCallback = null
        onTickCallback = null
        mainHandler.post { cb?.invoke(finalOk, finalMsg) }

        val thread = workerThread
        workerThread = null
        workerHandler = null
        thread?.quitSafely()
    }

    private fun publishMp4ToGallery(sourceMp4: File, vmName: String): String? {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = RedBoxRecorderSpecHelper.buildRecordingFileName(vmName, stamp)
        val appCtx = context.applicationContext

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/RedBox")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val resolver = appCtx.contentResolver
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceMp4).use { inp ->
                        RedBoxSafeIo.copyStreamBuffered(inp, out)
                    }
                } ?: return null
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "Movies/RedBox/$fileName"
            } else {
                val dir = File(appCtx.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "RedBox")
                dir.mkdirs()
                val outFile = File(dir, fileName)
                FileOutputStream(outFile).use { out ->
                    FileInputStream(sourceMp4).use { inp ->
                        RedBoxSafeIo.copyStreamBuffered(inp, out)
                    }
                }
                outFile.absolutePath
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to publish MP4 recording", t)
            null
        }
    }
}
