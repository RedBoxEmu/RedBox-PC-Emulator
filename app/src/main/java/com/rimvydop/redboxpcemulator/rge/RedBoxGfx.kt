package com.rimvydop.redboxpcemulator.rge

import android.graphics.Bitmap

/**
 * RedBox Graphics Engine (RGE) JNI bridge to QEMU DisplaySurface.
 *
 * Provides direct access to the guest framebuffer, hardware-accelerated
 * SIMD format conversion, and refresh rate synchronization.
 */
object RedBoxGfx {

    init {
        try {
            System.loadLibrary("redboxpcemulator")
        } catch (_: Throwable) {
            // Already loaded or loaded by service
        }
    }

    /**
     * Current guest display width, or 0 if no frame is available yet.
     */
    @JvmStatic
    external fun nativeGetWidth(): Int

    /**
     * Current guest display height, or 0 if no frame is available yet.
     */
    @JvmStatic
    external fun nativeGetHeight(): Int

    /**
     * Copies the current guest frame into an ARGB_8888 bitmap.
     * Returns the generation counter (or 0 if unavailable).
     * Callers can compare with the previous generation to skip redundant draws.
     */
    @JvmStatic
    external fun nativeCopyFrame(bitmap: Bitmap): Int

    /**
     * Sets the display refresh rate (in Hz) for the QEMU graphics pump.
     */
    @JvmStatic
    external fun nativeSetRefreshRate(hz: Int)

    /**
     * Returns whether RGE is active for the current VM session.
     */
    @JvmStatic
    external fun nativeIsRgeActive(): Boolean
}
