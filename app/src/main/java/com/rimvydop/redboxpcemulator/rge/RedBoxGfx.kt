package com.rimvydop.redboxpcemulator.rge

import android.graphics.Bitmap

/**
 * RedBox Graphics Engine v2 (RGE) JNI bridge to QEMU DisplaySurface.
 *
 * Provides direct access to the guest framebuffer, dirty-rectangle NEON
 * format conversion, live guest FPS telemetry, and refresh rate control.
 */
object RedBoxGfx {

    init {
        try {
            System.loadLibrary("redboxpcemulator")
        } catch (_: Throwable) {
            // Already loaded or loaded by service
        }
    }

    @JvmStatic
    external fun nativeGetWidth(): Int

    @JvmStatic
    external fun nativeGetHeight(): Int

    /**
     * Real guest presentation FPS measured by RGE v2's render thread.
     */
    @JvmStatic
    external fun nativeGetFps(): Int

    @JvmStatic
    external fun nativeCopyFrame(bitmap: Bitmap): Int

    @JvmStatic
    external fun nativeSetRefreshRate(hz: Int)

    @JvmStatic
    external fun nativeIsRgeActive(): Boolean
}
