package com.rimvydop.redboxpcemulator

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import com.rimvydop.redboxpcemulator.rge.RedBoxGfx
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors

/**
 * RedBox v2.0.0 Live VM Desktop Thumbnail Store.
 *
 * Captures lightweight bounded JPEG previews (<= 384x216, ~12-25 KB) for each VM
 * into `<filesDir>/vm_thumbnails/` (shared between :qemu and main UI process!).
 * Uses atomic temp-file writes and downsampled OOM-safe decoding.
 */
object RedBoxThumbnailStore {
    private const val TAG = "RedBoxThumbnails"
    private const val THUMB_DIR = "vm_thumbnails"
    const val MAX_THUMB_WIDTH = 384
    const val MAX_THUMB_HEIGHT = 216
    private const val JPEG_QUALITY = 78

    private val thumbExecutor = Executors.newSingleThreadExecutor()

    /**
     * Pure-Kotlin deterministic filename generator safe for any Unicode/symbol VM name.
     */
    fun thumbnailFileNameForVm(vmName: String): String {
        val normalized = vmName.trim().lowercase(Locale.US).ifBlank { "default_vm" }
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        val hex = buildString(16) {
            for (i in 0 until 8) {
                append(String.format(Locale.US, "%02x", digest[i]))
            }
        }
        return "vm_${hex}.jpg"
    }

    /**
     * Pure-Kotlin bounded aspect-preserving target dimensions for thumbnails.
     */
    fun computeThumbnailSize(srcWidth: Int, srcHeight: Int): Pair<Int, Int> {
        if (srcWidth <= 0 || srcHeight <= 0) return Pair(MAX_THUMB_WIDTH, MAX_THUMB_HEIGHT)
        val scaleW = MAX_THUMB_WIDTH.toFloat() / srcWidth.toFloat()
        val scaleH = MAX_THUMB_HEIGHT.toFloat() / srcHeight.toFloat()
        val scale = minOf(1.0f, scaleW, scaleH)
        val outW = (srcWidth * scale).toInt().coerceIn(64, MAX_THUMB_WIDTH)
        val outH = (srcHeight * scale).toInt().coerceIn(48, MAX_THUMB_HEIGHT)
        return Pair(outW, outH)
    }

    fun thumbnailFile(context: Context, vmName: String): File {
        val dir = File(context.filesDir, THUMB_DIR)
        return File(dir, thumbnailFileNameForVm(vmName))
    }

    fun thumbnailLastModified(context: Context, vmName: String): Long {
        val f = thumbnailFile(context, vmName)
        return if (f.exists() && f.length() > 0L) f.lastModified() else 0L
    }

    fun saveBitmapAsThumbnail(context: Context, vmName: String, source: Bitmap): Boolean {
        if (vmName.isBlank() || source.isRecycled || source.width <= 0 || source.height <= 0) {
            return false
        }
        var scaled: Bitmap? = null
        var tempFile: File? = null
        return try {
            val dir = File(context.filesDir, THUMB_DIR)
            dir.mkdirs()
            val target = File(dir, thumbnailFileNameForVm(vmName))
            tempFile = File(dir, ".${target.name}.tmp")

            val (tw, th) = computeThumbnailSize(source.width, source.height)
            val bitmapToSave = if (source.width > tw || source.height > th) {
                scaled = Bitmap.createScaledBitmap(source, tw, th, true)
                scaled
            } else {
                source
            }

            FileOutputStream(tempFile).use { fos ->
                bitmapToSave.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, fos)
                fos.flush()
            }

            if (target.exists()) target.delete()
            if (!tempFile.renameTo(target)) {
                tempFile.copyTo(target, overwrite = true)
                tempFile.delete()
            }
            tempFile = null
            true
        } catch (t: Throwable) {
            try { tempFile?.delete() } catch (_: Throwable) {}
            Log.w(TAG, "Failed to save thumbnail for '$vmName': ${t.message}")
            false
        } finally {
            try { scaled?.recycle() } catch (_: Throwable) {}
        }
    }

    /**
     * Captures a live desktop thumbnail directly from RGE inside the :qemu process.
     * Must be called from a background thread (never main thread).
     */
    fun captureFromRge(context: Context, vmName: String): Boolean {
        if (vmName.isBlank() || !RedBoxGfx.safeIsRgeActive()) return false
        val gw = RedBoxGfx.safeGetWidth()
        val gh = RedBoxGfx.safeGetHeight()
        if (gw <= 0 || gh <= 0 || gw > 2560 || gh > 1600) return false

        var frameBmp: Bitmap? = null
        return try {
            frameBmp = Bitmap.createBitmap(gw, gh, Bitmap.Config.ARGB_8888)
            val gen = RedBoxGfx.safeCopyFrame(frameBmp)
            if (gen > 0) {
                saveBitmapAsThumbnail(context, vmName, frameBmp)
            } else {
                false
            }
        } catch (_: OutOfMemoryError) {
            Log.w(TAG, "Skipped RGE thumbnail due to low memory (${gw}x${gh})")
            false
        } catch (t: Throwable) {
            Log.w(TAG, "RGE thumbnail capture error: ${t.message}")
            false
        } finally {
            try { frameBmp?.recycle() } catch (_: Throwable) {}
        }
    }

    /**
     * Captures a downscaled live preview directly from a visible SurfaceView via PixelCopy
     * (works for both RGE v3.0 GPU and SDL2 backends, allocating only ~330 KB!).
     */
    fun captureFromSurfaceView(
        context: Context,
        surfaceView: SurfaceView?,
        vmName: String,
        onSaved: (() -> Unit)? = null
    ) {
        if (vmName.isBlank() || surfaceView == null) return
        val sw = surfaceView.width
        val sh = surfaceView.height
        if (sw <= 0 || sh <= 0 || !surfaceView.holder.surface.isValid) return

        val (tw, th) = computeThumbnailSize(sw, sh)
        val bmp = try {
            Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            return
        }

        val appCtx = context.applicationContext
        try {
            PixelCopy.request(
                surfaceView,
                bmp,
                { result ->
                    if (result == PixelCopy.SUCCESS) {
                        thumbExecutor.execute {
                            val ok = saveBitmapAsThumbnail(appCtx, vmName, bmp)
                            try { bmp.recycle() } catch (_: Throwable) {}
                            if (ok && onSaved != null) {
                                Handler(Looper.getMainLooper()).post { onSaved() }
                            }
                        }
                    } else {
                        try { bmp.recycle() } catch (_: Throwable) {}
                    }
                },
                Handler(Looper.getMainLooper())
            )
        } catch (_: Throwable) {
            try { bmp.recycle() } catch (_: Throwable) {}
        }
    }

    /**
     * Loads a VM thumbnail safely off the UI thread with strict OOM bounds.
     */
    fun loadThumbnailBitmap(context: Context, vmName: String): Bitmap? {
        if (vmName.isBlank()) return null
        val file = thumbnailFile(context, vmName)
        if (!file.exists() || file.length() <= 0L || file.length() > 512 * 1024L) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            var sample = 1
            while ((w / sample) > MAX_THUMB_WIDTH * 2 || (h / sample) > MAX_THUMB_HEIGHT * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Throwable) {
            null
        }
    }

    fun deleteThumbnail(context: Context, vmName: String) {
        try {
            val file = thumbnailFile(context, vmName)
            if (file.exists()) file.delete()
        } catch (_: Throwable) {}
    }
}
