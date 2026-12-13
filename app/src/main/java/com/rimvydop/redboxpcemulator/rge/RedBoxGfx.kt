package com.rimvydop.redboxpcemulator.rge

import android.graphics.Bitmap
import android.util.Log
import com.rimvydop.redboxpcemulator.RedBoxNativeLoader

/**
 * RedBox Graphics Engine v2 (RGE) JNI bridge to QEMU DisplaySurface.
 *
 * Provides direct access to the guest framebuffer, dirty-rectangle NEON
 * format conversion, live guest FPS telemetry, and refresh rate control.
 *
 * v1.5.1: Uses RedBoxNativeLoader instead of uncaught static System.loadLibrary
 * and explicitly logs any native link errors without silently hiding them.
 */
object RedBoxGfx {
    private const val TAG = "RedBoxGfx"

    @Volatile
    private var nativeReady: Boolean = false

    private fun ensureNativeReady(): Boolean {
        if (nativeReady) return true
        val ok = RedBoxNativeLoader.ensureLibraryLoaded("redboxpcemulator")
        nativeReady = ok
        if (!ok) {
            Log.e(TAG, "libredboxpcemulator.so is not loaded; RGE JNI call skipped")
        }
        return ok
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

    fun safeGetWidth(): Int = if (ensureNativeReady()) {
        try { nativeGetWidth() } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "nativeGetWidth link error", e); 0
        }
    } else 0

    fun safeGetHeight(): Int = if (ensureNativeReady()) {
        try { nativeGetHeight() } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "nativeGetHeight link error", e); 0
        }
    } else 0

    fun safeGetFps(): Int = if (ensureNativeReady()) {
        try { nativeGetFps() } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "nativeGetFps link error", e); 0
        }
    } else 0

    fun safeSetRefreshRate(hz: Int) {
        if (!ensureNativeReady()) return
        try {
            nativeSetRefreshRate(hz)
        } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "nativeSetRefreshRate link error", e)
        }
    }

    fun safeIsRgeActive(): Boolean = if (ensureNativeReady()) {
        try { nativeIsRgeActive() } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "nativeIsRgeActive link error", e); false
        }
    } else false
}
