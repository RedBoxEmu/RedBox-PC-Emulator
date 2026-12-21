package org.libsdl.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Process;
import android.util.Log;

/**
 * RedBox v2.0 Low-Latency Self-Healing Android AudioTrack Engine for SDL2/QEMU.
 *
 * Fixes:
 * 1. Removed legacy 1,000 ms blocking Thread.sleep(1000) stall during audioOpen().
 * 2. Replaced deprecated CHANNEL_CONFIGURATION_* & AudioTrack(STREAM_MUSIC, ...) with
 *    modern AudioTrack.Builder + USAGE_GAME + PERFORMANCE_MODE_LOW_LATENCY (FastTrack).
 * 3. Bounded buffer sizing prevents 250-400 ms lag while avoiding TCG underrun crackling.
 * 4. Elevates the SDL audio thread to THREAD_PRIORITY_URGENT_AUDIO so vCPU threads never
 *    starve audio playback.
 * 5. Automatically recovers from ERROR_DEAD_OBJECT / audio route changes (headphones,
 *    Bluetooth connect/disconnect, audioserver restart) so sound never dies permanently.
 * 6. Thread-safe open/write/close + AudioFocus + live master volume/mute control.
 */
public class SDLAudioManager {
    protected static final String TAG = "SDLAudio";

    private static final Object AUDIO_LOCK = new Object();

    // Preserved public fields for SDL/JNI backward compatibility
    public static AudioTrack mAudioTrack;
    public static AudioRecord mAudioRecord;

    private static AudioFocusRequest sAudioFocusRequest;
    private static volatile float sMasterVolume = 1.0f;

    // Remembered open parameters for automatic self-healing recovery on ERROR_DEAD_OBJECT
    private static int sLastSampleRate = 48000;
    private static boolean sLastIs16Bit = true;
    private static boolean sLastIsStereo = true;
    private static int sLastDesiredFrames = 1024;
    private static long sLastReopenAttemptMs = 0L;

    private static final ThreadLocal<Boolean> sAudioThreadBoosted = new ThreadLocal<Boolean>() {
        @Override
        protected Boolean initialValue() {
            return Boolean.FALSE;
        }
    };

    public static void initialize() {
        synchronized (AUDIO_LOCK) {
            releaseAudioTrackLocked();
            releaseAudioRecordLocked();
            abandonAudioFocusLocked();
        }
    }

    /**
     * Live master volume / mute control called from QemuService via IPC (0.0f = mute, 1.0f = max).
     */
    public static void setOutputVolume(float volume) {
        float clamped = Math.max(0.0f, Math.min(1.0f, volume));
        sMasterVolume = clamped;
        synchronized (AUDIO_LOCK) {
            if (mAudioTrack != null && mAudioTrack.getState() == AudioTrack.STATE_INITIALIZED) {
                try {
                    mAudioTrack.setVolume(clamped);
                } catch (Throwable t) {
                    Log.w(TAG, "setOutputVolume skipped: " + t.getMessage());
                }
            }
        }
    }

    public static float getOutputVolume() {
        return sMasterVolume;
    }

    private static void boostAudioThreadPriorityOnce() {
        if (!Boolean.TRUE.equals(sAudioThreadBoosted.get())) {
            sAudioThreadBoosted.set(Boolean.TRUE);
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
            } catch (Throwable t) {
                Log.w(TAG, "Could not elevate audio thread priority: " + t.getMessage());
            }
        }
    }

    private static AudioAttributes buildPlaybackAttributes() {
        return new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
    }

    private static void requestAudioFocusLocked() {
        try {
            Context ctx = SDL.getContext();
            if (ctx == null) return;
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (sAudioFocusRequest == null) {
                    sAudioFocusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                            .setAudioAttributes(buildPlaybackAttributes())
                            .setAcceptsDelayedFocusGain(true)
                            .setOnAudioFocusChangeListener(focusChange -> {
                                // Keep playback alive gracefully; Android ducks automatically if needed
                            })
                            .build();
                }
                am.requestAudioFocus(sAudioFocusRequest);
            }
        } catch (Throwable t) {
            Log.w(TAG, "AudioFocus request skipped: " + t.getMessage());
        }
    }

    private static void abandonAudioFocusLocked() {
        try {
            Context ctx = SDL.getContext();
            if (ctx == null || sAudioFocusRequest == null) return;
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                am.abandonAudioFocusRequest(sAudioFocusRequest);
            }
        } catch (Throwable ignored) {
        } finally {
            sAudioFocusRequest = null;
        }
    }

    private static void releaseAudioTrackLocked() {
        if (mAudioTrack != null) {
            try {
                if (mAudioTrack.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
                    mAudioTrack.pause();
                    mAudioTrack.flush();
                }
            } catch (Throwable ignored) {
            }
            try {
                mAudioTrack.stop();
            } catch (Throwable ignored) {
            }
            try {
                mAudioTrack.release();
            } catch (Throwable ignored) {
            }
            mAudioTrack = null;
        }
    }

    private static void releaseAudioRecordLocked() {
        if (mAudioRecord != null) {
            try {
                mAudioRecord.stop();
            } catch (Throwable ignored) {
            }
            try {
                mAudioRecord.release();
            } catch (Throwable ignored) {
            }
            mAudioRecord = null;
        }
    }

    private static AudioTrack createAudioTrackLocked(
            int sampleRate,
            boolean is16Bit,
            boolean isStereo,
            int desiredFrames,
            boolean tryLowLatency
    ) {
        int safeSampleRate = (sampleRate >= 8000 && sampleRate <= 192000) ? sampleRate : 48000;
        int channelMask = isStereo ? AudioFormat.CHANNEL_OUT_STEREO : AudioFormat.CHANNEL_OUT_MONO;
        int encoding = is16Bit ? AudioFormat.ENCODING_PCM_16BIT : AudioFormat.ENCODING_PCM_8BIT;
        int frameSize = (isStereo ? 2 : 1) * (is16Bit ? 2 : 1);

        int minBytes = AudioTrack.getMinBufferSize(safeSampleRate, channelMask, encoding);
        if (minBytes <= 0) {
            minBytes = safeSampleRate / 25 * frameSize; // 40 ms safe fallback
        }

        int requestedBytes = Math.max(desiredFrames, 256) * frameSize;
        // Target 2x HAL minimum buffer (or SDL's desired size) capped near 100 ms to avoid
        // deep-buffer lag while providing enough headroom for TCG translation bursts.
        int maxLowLatencyBytes = Math.max(minBytes * 2, (safeSampleRate * frameSize * 100) / 1000);
        int bufferBytes = Math.min(Math.max(minBytes * 2, requestedBytes), maxLowLatencyBytes);
        // Align to whole audio frames
        bufferBytes = Math.max(minBytes, (bufferBytes / frameSize) * frameSize);

        AudioFormat format = new AudioFormat.Builder()
                .setSampleRate(safeSampleRate)
                .setChannelMask(channelMask)
                .setEncoding(encoding)
                .build();

        AudioTrack.Builder builder = new AudioTrack.Builder()
                .setAudioAttributes(buildPlaybackAttributes())
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STREAM);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && tryLowLatency) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY);
        }

        AudioTrack track = builder.build();
        if (track.getState() != AudioTrack.STATE_INITIALIZED) {
            try {
                track.release();
            } catch (Throwable ignored) {
            }
            return null;
        }
        return track;
    }

    private static boolean openOrReopenTrackLocked(
            int sampleRate,
            boolean is16Bit,
            boolean isStereo,
            int desiredFrames
    ) {
        releaseAudioTrackLocked();
        requestAudioFocusLocked();

        AudioTrack track = null;
        try {
            track = createAudioTrackLocked(sampleRate, is16Bit, isStereo, desiredFrames, true);
        } catch (Throwable t) {
            Log.w(TAG, "Low-latency AudioTrack build failed, trying standard mode: " + t.getMessage());
        }

        if (track == null) {
            try {
                track = createAudioTrackLocked(sampleRate, is16Bit, isStereo, desiredFrames, false);
            } catch (Throwable t) {
                Log.e(TAG, "Standard AudioTrack build failed: " + t.getMessage());
            }
        }

        if (track == null) {
            mAudioTrack = null;
            return false;
        }

        mAudioTrack = track;
        try {
            mAudioTrack.setVolume(sMasterVolume);
            mAudioTrack.play();
        } catch (Throwable t) {
            Log.e(TAG, "AudioTrack.play() failed: " + t.getMessage());
            releaseAudioTrackLocked();
            return false;
        }

        Log.i(TAG, "RedBox Audio ready: " +
                ((mAudioTrack.getChannelCount() >= 2) ? "stereo" : "mono") + " " +
                ((mAudioTrack.getAudioFormat() == AudioFormat.ENCODING_PCM_16BIT) ? "16-bit" : "8-bit") + " " +
                (mAudioTrack.getSampleRate() / 1000f) + "kHz, bufFrames=" + mAudioTrack.getBufferSizeInFrames());
        return true;
    }

    /**
     * Called by SDL2 via JNI when QEMU opens the SDL audio output device.
     */
    public static int audioOpen(int sampleRate, boolean is16Bit, boolean isStereo, int desiredFrames) {
        boostAudioThreadPriorityOnce();
        synchronized (AUDIO_LOCK) {
            sLastSampleRate = sampleRate;
            sLastIs16Bit = is16Bit;
            sLastIsStereo = isStereo;
            sLastDesiredFrames = desiredFrames;

            Log.i(TAG, "SDL audioOpen: " + (isStereo ? "stereo" : "mono") + " " +
                    (is16Bit ? "16-bit" : "8-bit") + " " + (sampleRate / 1000f) +
                    "kHz, desiredFrames=" + desiredFrames);

            return openOrReopenTrackLocked(sampleRate, is16Bit, isStereo, desiredFrames) ? 0 : -1;
        }
    }

    private static boolean recoverDeadTrackLocked() {
        long now = System.currentTimeMillis();
        if (now - sLastReopenAttemptMs < 350L) {
            return false;
        }
        sLastReopenAttemptMs = now;
        Log.w(TAG, "AudioTrack lost/dead (headphone/BT switch or HAL reset) — recovering automatically");
        return openOrReopenTrackLocked(sLastSampleRate, sLastIs16Bit, sLastIsStereo, sLastDesiredFrames);
    }

    /**
     * Called by SDL2 via JNI for 16-bit PCM buffers.
     */
    public static void audioWriteShortBuffer(short[] buffer) {
        if (buffer == null || buffer.length == 0) return;
        boostAudioThreadPriorityOnce();

        synchronized (AUDIO_LOCK) {
            if (mAudioTrack == null && !recoverDeadTrackLocked()) {
                return;
            }
            AudioTrack track = mAudioTrack;
            if (track == null) return;

            if (track.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) {
                try {
                    track.play();
                } catch (Throwable t) {
                    if (!recoverDeadTrackLocked()) return;
                    track = mAudioTrack;
                }
            }

            int offset = 0;
            int zeroSpins = 0;
            while (offset < buffer.length) {
                int written = track.write(buffer, offset, buffer.length - offset, AudioTrack.WRITE_BLOCKING);
                if (written > 0) {
                    offset += written;
                    zeroSpins = 0;
                } else if (written == 0) {
                    zeroSpins++;
                    if (zeroSpins > 8) return;
                    try {
                        Thread.sleep(2);
                    } catch (InterruptedException ignored) {
                        return;
                    }
                } else {
                    Log.w(TAG, "SDL audioWriteShortBuffer error=" + written + "; attempting recovery");
                    if (recoverDeadTrackLocked() && mAudioTrack != null) {
                        mAudioTrack.write(buffer, offset, buffer.length - offset, AudioTrack.WRITE_NON_BLOCKING);
                    }
                    return;
                }
            }
        }
    }

    /**
     * Called by SDL2 via JNI for 8-bit PCM buffers.
     */
    public static void audioWriteByteBuffer(byte[] buffer) {
        if (buffer == null || buffer.length == 0) return;
        boostAudioThreadPriorityOnce();

        synchronized (AUDIO_LOCK) {
            if (mAudioTrack == null && !recoverDeadTrackLocked()) {
                return;
            }
            AudioTrack track = mAudioTrack;
            if (track == null) return;

            if (track.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) {
                try {
                    track.play();
                } catch (Throwable t) {
                    if (!recoverDeadTrackLocked()) return;
                    track = mAudioTrack;
                }
            }

            int offset = 0;
            int zeroSpins = 0;
            while (offset < buffer.length) {
                int written = track.write(buffer, offset, buffer.length - offset, AudioTrack.WRITE_BLOCKING);
                if (written > 0) {
                    offset += written;
                    zeroSpins = 0;
                } else if (written == 0) {
                    zeroSpins++;
                    if (zeroSpins > 8) return;
                    try {
                        Thread.sleep(2);
                    } catch (InterruptedException ignored) {
                        return;
                    }
                } else {
                    Log.w(TAG, "SDL audioWriteByteBuffer error=" + written + "; attempting recovery");
                    if (recoverDeadTrackLocked() && mAudioTrack != null) {
                        mAudioTrack.write(buffer, offset, buffer.length - offset, AudioTrack.WRITE_NON_BLOCKING);
                    }
                    return;
                }
            }
        }
    }

    /**
     * Called by SDL2 via JNI for audio capture (unused by playback-only hda-output, kept safe).
     */
    public static int captureOpen(int sampleRate, boolean is16Bit, boolean isStereo, int desiredFrames) {
        synchronized (AUDIO_LOCK) {
            int channelConfig = isStereo ? AudioFormat.CHANNEL_IN_STEREO : AudioFormat.CHANNEL_IN_MONO;
            int audioFormat = is16Bit ? AudioFormat.ENCODING_PCM_16BIT : AudioFormat.ENCODING_PCM_8BIT;
            int frameSize = (isStereo ? 2 : 1) * (is16Bit ? 2 : 1);

            int minBytes = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat);
            if (minBytes <= 0) return -1;
            int bufBytes = Math.max(desiredFrames * frameSize, minBytes);

            releaseAudioRecordLocked();
            try {
                mAudioRecord = new AudioRecord(
                        MediaRecorder.AudioSource.DEFAULT,
                        sampleRate,
                        channelConfig,
                        audioFormat,
                        bufBytes
                );
                if (mAudioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
                    releaseAudioRecordLocked();
                    return -1;
                }
                mAudioRecord.startRecording();
                return 0;
            } catch (Throwable t) {
                Log.w(TAG, "AudioRecord unavailable: " + t.getMessage());
                releaseAudioRecordLocked();
                return -1;
            }
        }
    }

    public static int captureReadShortBuffer(short[] buffer, boolean blocking) {
        synchronized (AUDIO_LOCK) {
            if (mAudioRecord == null) return 0;
            return mAudioRecord.read(
                    buffer,
                    0,
                    buffer.length,
                    blocking ? AudioRecord.READ_BLOCKING : AudioRecord.READ_NON_BLOCKING
            );
        }
    }

    public static int captureReadByteBuffer(byte[] buffer, boolean blocking) {
        synchronized (AUDIO_LOCK) {
            if (mAudioRecord == null) return 0;
            return mAudioRecord.read(
                    buffer,
                    0,
                    buffer.length,
                    blocking ? AudioRecord.READ_BLOCKING : AudioRecord.READ_NON_BLOCKING
            );
        }
    }

    public static void audioClose() {
        synchronized (AUDIO_LOCK) {
            releaseAudioTrackLocked();
            abandonAudioFocusLocked();
        }
    }

    public static void captureClose() {
        synchronized (AUDIO_LOCK) {
            releaseAudioRecordLocked();
        }
    }

    public static native int nativeSetupJNI();
}
