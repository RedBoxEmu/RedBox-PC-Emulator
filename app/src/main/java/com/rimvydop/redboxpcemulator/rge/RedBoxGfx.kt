package com.rimvydop.redboxpcemulator.rge

import android.graphics.Bitmap
import android.util.Log
import com.rimvydop.redboxpcemulator.RedBoxNativeLoader

enum class RgeShaderMode(
    val id: Int,
    val label: String,
    val shortLabel: String,
    val description: String
) {
    STANDARD(0, "Standard (GPU Bilinear)", "GPU", "Smooth hardware bilinear scaling on Adreno/Mali GPU"),
    CAS_SHARP(1, "CAS Sharp (Crisp UI)", "Sharp", "Contrast-Adaptive Sharpening for razor-sharp Windows & Linux text"),
    PIXEL_PERFECT(2, "Pixel-Perfect (Nearest)", "Pixel", "Crisp nearest-neighbor pixels for DOS & Windows 95/98"),
    CRT_SCANLINES(3, "CRT Scanlines (GPU)", "CRT", "Hardware GLSL CRT scanlines with subtle curvature & vignette"),
    WARM_AMBER(4, "Warm Amber CRT (GPU)", "Amber", "Classic P3 monochrome amber phosphor monitor shader"),
    RETRO_GREEN(5, "Retro Green CRT (GPU)", "Green", "Classic P31 monochrome green terminal phosphor shader");

    companion object {
        fun fromId(id: Int): RgeShaderMode =
            entries.firstOrNull { it.id == id } ?: STANDARD

        fun fromLegacyFilterName(name: String): RgeShaderMode = when (name) {
            "CAS Sharp", "CAS Sharp (Crisp UI)" -> CAS_SHARP
            "Pixel-Perfect", "Pixel-Perfect (Nearest)" -> PIXEL_PERFECT
            "CRT Scanlines", "CRT Scanlines (GPU)" -> CRT_SCANLINES
            "Warm Amber", "Warm Amber CRT (GPU)" -> WARM_AMBER
            "Retro Green", "Retro Green CRT (GPU)" -> RETRO_GREEN
            else -> STANDARD
        }
    }
}

/**
 * RedBox Graphics Engine v3.0 (RGE GPU) JNI bridge to QEMU DisplaySurface.
 *
 * Provides native OpenGL ES 3.0 GPU presentation, dirty-rectangle partial uploads,
 * live GLSL fragment shaders, frame capture for live thumbnails, and FPS telemetry.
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

    @JvmStatic
    external fun nativeGetFps(): Int

    @JvmStatic
    external fun nativeCopyFrame(bitmap: Bitmap): Int

    @JvmStatic
    external fun nativeSetRefreshRate(hz: Int)

    @JvmStatic
    external fun nativeIsRgeActive(): Boolean

    @JvmStatic
    external fun nativeSetShaderMode(mode: Int)

    @JvmStatic
    external fun nativeGetShaderMode(): Int

    @JvmStatic
    external fun nativeSetGpuEnabled(enabled: Boolean)

    @JvmStatic
    external fun nativeIsGpuActive(): Boolean

    @JvmStatic
    external fun nativeGetRendererName(): String

    @JvmStatic
    external fun nativeGetGeneration(): Long

    @JvmStatic
    external fun nativeGetGpuSwapCount(): Long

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

    fun safeGetGeneration(): Long = if (ensureNativeReady()) {
        try { nativeGetGeneration() } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "nativeGetGeneration link error", e); 0L
        }
    } else 0L

    fun safeCopyFrame(bitmap: Bitmap): Int = if (ensureNativeReady()) {
        try { nativeCopyFrame(bitmap) } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "nativeCopyFrame link error", e); 0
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

    fun safeSetShaderMode(mode: Int) {
        if (!ensureNativeReady()) return
        try {
            nativeSetShaderMode(mode)
        } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "nativeSetShaderMode link error", e)
        }
    }

    fun safeSetGpuEnabled(enabled: Boolean) {
        if (!ensureNativeReady()) return
        try {
            nativeSetGpuEnabled(enabled)
        } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "nativeSetGpuEnabled link error", e)
        }
    }

    fun safeIsGpuActive(): Boolean = if (ensureNativeReady()) {
        try { nativeIsGpuActive() } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "nativeIsGpuActive link error", e); false
        }
    } else false

    fun safeGetRendererName(): String = if (ensureNativeReady()) {
        try { nativeGetRendererName() } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "nativeGetRendererName link error", e); ""
        }
    } else ""

    fun safeGetGpuSwapCount(): Long = if (ensureNativeReady()) {
        try { nativeGetGpuSwapCount() } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "nativeGetGpuSwapCount link error", e); 0L
        }
    } else 0L
}
