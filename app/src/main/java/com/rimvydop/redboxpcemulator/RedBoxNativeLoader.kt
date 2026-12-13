package com.rimvydop.redboxpcemulator

import android.os.Build
import android.util.Log

/**
 * Structured snapshot of native library initialization in either the UI process
 * or the isolated :qemu service process.
 *
 * Failures are always preserved and surfaced to logs and UI — never silently hidden.
 */
data class RedBoxNativeLoadState(
    val attempted: Boolean = false,
    val isCoreReady: Boolean = false,
    val isQemuReady: Boolean = false,
    val loadedLibraries: List<String> = emptyList(),
    val failedLibrary: String? = null,
    val errorDetail: String? = null,
    val deviceAbis: List<String> = emptyList(),
    val isArm64Supported: Boolean = false
) {
    val isFullyReady: Boolean
        get() = isCoreReady && isQemuReady

    fun userFacingReason(): String {
        if (isCoreReady && failedLibrary == null) {
            return "All native libraries loaded successfully."
        }
        val missing = failedLibrary ?: "native engine"
        val abiNote = if (!isArm64Supported && deviceAbis.isNotEmpty()) {
            "This device reports ABIs [${deviceAbis.joinToString(", ")}], but RedBox's QEMU/SDL2 native libraries require a 64-bit arm64-v8a Android OS."
        } else {
            "Required native library 'lib$missing.so' could not be loaded. Reinstall RedBox from Google Play or install the complete arm64-v8a APK."
        }
        val raw = errorDetail?.take(280)?.takeIf { it.isNotBlank() }
        return if (raw != null) "$abiNote\n\nTechnical detail: $raw" else abiNote
    }

    fun diagnosticSummary(): String = buildString {
        appendLine("RedBox Native Loader Diagnostics")
        appendLine("Core Ready: $isCoreReady | QEMU Ready: $isQemuReady")
        appendLine("Device ABIs: ${deviceAbis.joinToString(", ").ifBlank { "unknown" }}")
        appendLine("ARM64 Supported: $isArm64Supported")
        appendLine("Loaded: ${loadedLibraries.joinToString(", ").ifBlank { "none" }}")
        if (failedLibrary != null) {
            appendLine("Failed Library: lib$failedLibrary.so")
        }
        if (!errorDetail.isNullOrBlank()) {
            appendLine("Error: $errorDetail")
        }
    }
}

/**
 * Centralized, crash-safe native library loader for RedBox PC Emulator (v1.5.1).
 *
 * Prevents uncaught UnsatisfiedLinkError crashes inside Kotlin companion `init`
 * (`<clinit>`) blocks while ensuring every failure is explicitly logged and
 * reported to the user and diagnostics.
 */
object RedBoxNativeLoader {
    private const val TAG = "RedBoxNativeLoader"

    val REQUIRED_CORE_LIBRARIES: List<String> = listOf(
        "SDL2",
        "compat-SDL2-ext",
        "redboxpcemulator"
    )

    const val QEMU_ENGINE_LIBRARY: String = "qemu-system-x86_64"
    const val SUPPORTED_ABI: String = "arm64-v8a"

    @Volatile
    private var cachedState: RedBoxNativeLoadState = RedBoxNativeLoadState()

    private val loadedSet = LinkedHashSet<String>()

    fun currentState(): RedBoxNativeLoadState = cachedState

    fun isLibraryLoaded(libName: String): Boolean = synchronized(this) {
        libName in loadedSet
    }

    /**
     * Loads the core UI libraries (SDL2, compat-SDL2-ext, redboxpcemulator) and
     * checks optional preload of qemu-system-x86_64 without crashing the process.
     */
    @Synchronized
    fun ensureUiLibrariesLoaded(): RedBoxNativeLoadState {
        return loadInternal(
            supportedAbis = currentDeviceAbis(),
            includeQemu = true,
            loader = { System.loadLibrary(it) }
        )
    }

    /**
     * Loads all native libraries required inside the isolated :qemu service process.
     */
    @Synchronized
    fun ensureServiceLibrariesLoaded(): RedBoxNativeLoadState {
        return loadInternal(
            supportedAbis = currentDeviceAbis(),
            includeQemu = true,
            loader = { System.loadLibrary(it) }
        )
    }

    /**
     * Attempts to load a single library safely (used by RedBoxGfx fallback).
     */
    @Synchronized
    fun ensureLibraryLoaded(libName: String): Boolean {
        if (libName in loadedSet) return true
        return try {
            System.loadLibrary(libName)
            loadedSet.add(libName)
            true
        } catch (error: Throwable) {
            safeLogError("Failed to load native library lib$libName.so", error)
            false
        }
    }

    /**
     * Pure deterministic loader entry point for unit testing across simulated ABIs
     * and failure modes without touching Android runtime `System.loadLibrary`.
     */
    fun loadWith(
        supportedAbis: List<String>,
        includeQemu: Boolean = true,
        loader: (String) -> Unit
    ): RedBoxNativeLoadState {
        val localLoaded = mutableListOf<String>()
        val isArm64 = supportedAbis.any { it.equals(SUPPORTED_ABI, ignoreCase = true) }

        for (lib in REQUIRED_CORE_LIBRARIES) {
            try {
                loader(lib)
                localLoaded.add(lib)
            } catch (error: Throwable) {
                val detail = buildErrorDetail(lib, error)
                return RedBoxNativeLoadState(
                    attempted = true,
                    isCoreReady = false,
                    isQemuReady = false,
                    loadedLibraries = localLoaded.toList(),
                    failedLibrary = lib,
                    errorDetail = detail,
                    deviceAbis = supportedAbis,
                    isArm64Supported = isArm64
                )
            }
        }

        if (!includeQemu) {
            return RedBoxNativeLoadState(
                attempted = true,
                isCoreReady = true,
                isQemuReady = false,
                loadedLibraries = localLoaded.toList(),
                failedLibrary = null,
                errorDetail = null,
                deviceAbis = supportedAbis,
                isArm64Supported = isArm64
            )
        }

        return try {
            loader(QEMU_ENGINE_LIBRARY)
            localLoaded.add(QEMU_ENGINE_LIBRARY)
            RedBoxNativeLoadState(
                attempted = true,
                isCoreReady = true,
                isQemuReady = true,
                loadedLibraries = localLoaded.toList(),
                failedLibrary = null,
                errorDetail = null,
                deviceAbis = supportedAbis,
                isArm64Supported = isArm64
            )
        } catch (error: Throwable) {
            val detail = buildErrorDetail(QEMU_ENGINE_LIBRARY, error)
            RedBoxNativeLoadState(
                attempted = true,
                isCoreReady = true,
                isQemuReady = false,
                loadedLibraries = localLoaded.toList(),
                failedLibrary = QEMU_ENGINE_LIBRARY,
                errorDetail = detail,
                deviceAbis = supportedAbis,
                isArm64Supported = isArm64
            )
        }
    }

    private fun loadInternal(
        supportedAbis: List<String>,
        includeQemu: Boolean,
        loader: (String) -> Unit
    ): RedBoxNativeLoadState {
        if (cachedState.isFullyReady || (!includeQemu && cachedState.isCoreReady)) {
            return cachedState
        }

        val state = loadWith(
            supportedAbis = supportedAbis,
            includeQemu = includeQemu,
            loader = { lib ->
                if (lib !in loadedSet) {
                    loader(lib)
                    loadedSet.add(lib)
                    safeLogInfo("Loaded native library lib$lib.so")
                }
            }
        )

        cachedState = state
        if (!state.isCoreReady) {
            safeLogError("Core native initialization FAILED: ${state.diagnosticSummary()}", null)
        } else if (includeQemu && !state.isQemuReady) {
            safeLogError("QEMU engine library FAILED to load: ${state.diagnosticSummary()}", null)
        }
        return state
    }

    private fun currentDeviceAbis(): List<String> = try {
        Build.SUPPORTED_ABIS?.toList().orEmpty()
    } catch (_: Throwable) {
        emptyList()
    }

    private fun buildErrorDetail(lib: String, error: Throwable): String {
        val type = error.javaClass.simpleName
        val msg = error.message?.trim().orEmpty()
        return if (msg.isNotEmpty()) "$type loading lib$lib.so: $msg" else "$type loading lib$lib.so"
    }

    private fun safeLogInfo(message: String) {
        try {
            Log.i(TAG, message)
        } catch (_: Throwable) {
        }
    }

    private fun safeLogError(message: String, error: Throwable?) {
        try {
            if (error != null) Log.e(TAG, message, error) else Log.e(TAG, message)
        } catch (_: Throwable) {
        }
    }
}
