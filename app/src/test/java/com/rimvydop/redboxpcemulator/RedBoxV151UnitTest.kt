package com.rimvydop.redboxpcemulator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream

class RedBoxV151UnitTest {

    // =========================================================================
    // PRIORITY 1: UnsatisfiedLinkError & Native Library Loader Tests
    // =========================================================================

    @Test
    fun nativeLoader_loadsAllLibrariesInOrderOnArm64Devices() {
        val loadedOrder = mutableListOf<String>()
        // Matches both Redmi Pad Pro and Samsung Galaxy A05s ABI lists
        val state = RedBoxNativeLoader.loadWith(
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a", "armeabi"),
            includeQemu = true,
            loader = { lib -> loadedOrder.add(lib) }
        )

        assertTrue(state.attempted)
        assertTrue(state.isCoreReady)
        assertTrue(state.isQemuReady)
        assertTrue(state.isFullyReady)
        assertTrue(state.isArm64Supported)
        assertNull(state.failedLibrary)
        assertNull(state.errorDetail)
        assertEquals(
            listOf("SDL2", "compat-SDL2-ext", "redboxpcemulator", "qemu-system-x86_64"),
            loadedOrder
        )
    }

    @Test
    fun nativeLoader_handlesMissingSdl2On32BitDeviceWithoutHidingError() {
        val state = RedBoxNativeLoader.loadWith(
            supportedAbis = listOf("armeabi-v7a", "armeabi"),
            includeQemu = true,
            loader = { lib ->
                if (lib == "SDL2") {
                    throw UnsatisfiedLinkError("dlopen failed: library \"libSDL2.so\" not found")
                }
            }
        )

        assertTrue(state.attempted)
        assertFalse(state.isCoreReady)
        assertFalse(state.isQemuReady)
        assertFalse(state.isArm64Supported)
        assertEquals("SDL2", state.failedLibrary)
        assertNotNull(state.errorDetail)
        assertTrue(state.errorDetail!!.contains("libSDL2.so"))
        assertTrue(state.userFacingReason().contains("arm64-v8a"))
        assertTrue(state.diagnosticSummary().contains("Failed Library: libSDL2.so"))
    }

    @Test
    fun nativeLoader_reportsMissingQemuEngineSeparatelyWhenCoreLoads() {
        val state = RedBoxNativeLoader.loadWith(
            supportedAbis = listOf("arm64-v8a"),
            includeQemu = true,
            loader = { lib ->
                if (lib == "qemu-system-x86_64") {
                    throw UnsatisfiedLinkError("dlopen failed: library \"libqemu-system-x86_64.so\" not found")
                }
            }
        )

        assertTrue(state.isCoreReady)
        assertFalse(state.isQemuReady)
        assertFalse(state.isFullyReady)
        assertEquals("qemu-system-x86_64", state.failedLibrary)
        assertEquals(listOf("SDL2", "compat-SDL2-ext", "redboxpcemulator"), state.loadedLibraries)
        assertTrue(state.diagnosticSummary().contains("libqemu-system-x86_64.so"))
    }

    // =========================================================================
    // PRIORITY 2: OutOfMemoryError & Bounded Streaming I/O Tests
    // =========================================================================

    @Test
    fun safeIo_readUtf8StrictRejectsOversizedBinaryWithoutReadingFullStream() {
        // Simulates a 500 MB ISO mistakenly selected in JSON import — verifies we abort right after 256 KB
        var totalBytesPulled = 0L
        val giantStream = object : InputStream() {
            override fun read(): Int {
                totalBytesPulled++
                return 'A'.code
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                b.fill('A'.code.toByte(), off, off + len)
                totalBytesPulled += len
                return len
            }
        }

        val result = RedBoxSafeIo.readUtf8Strict(giantStream, RedBoxSafeIo.MAX_VM_CONFIG_JSON_BYTES)
        assertTrue("Expected TooLarge result", result is BoundedTextReadResult.TooLarge)
        assertTrue(
            "Stream must abort immediately past 256 KB cap (pulled=$totalBytesPulled)",
            totalBytesPulled <= RedBoxSafeIo.MAX_VM_CONFIG_JSON_BYTES + 16_384L
        )
    }

    @Test
    fun safeIo_readUtf8StrictAcceptsValidVmJson() {
        val sample = """{"name":"Windows 10","architecture":"x86_64","ram":"3072 MB"}"""
        val result = RedBoxSafeIo.readUtf8Strict(
            ByteArrayInputStream(sample.toByteArray(Charsets.UTF_8)),
            RedBoxSafeIo.MAX_VM_CONFIG_JSON_BYTES
        )
        assertTrue(result is BoundedTextReadResult.Success)
        val ok = result as BoundedTextReadResult.Success
        assertEquals(sample, ok.text)
        assertFalse(ok.truncated)
    }

    @Test
    fun safeIo_readUtf8TruncatedCapsOversizedHttpResponses() {
        val huge = "x".repeat(800_000)
        val result = RedBoxSafeIo.readUtf8Truncated(
            ByteArrayInputStream(huge.toByteArray(Charsets.UTF_8)),
            RedBoxSafeIo.MAX_HTTP_RESPONSE_BYTES
        )
        assertTrue(result is BoundedTextReadResult.Success)
        val ok = result as BoundedTextReadResult.Success
        assertTrue(ok.truncated)
        assertEquals(RedBoxSafeIo.MAX_HTTP_RESPONSE_BYTES, ok.bytesRead)
        assertEquals(RedBoxSafeIo.MAX_HTTP_RESPONSE_BYTES.toInt(), ok.text.length)
    }

    @Test
    fun safeIo_readTailLogLinesBoundedPreventsLogcatOomAndKeepsNewestTail() {
        val sb = StringBuilder()
        val longLine = "L".repeat(2000)
        for (i in 1..2000) {
            sb.append("line-").append(i).append(' ').append(if (i == 1999) longLine else "qemu-ok").append('\n')
        }
        val output = RedBoxSafeIo.readTailLogLinesBounded(
            inputStream = ByteArrayInputStream(sb.toString().toByteArray(Charsets.UTF_8)),
            maxBytes = RedBoxSafeIo.MAX_LOGCAT_BYTES,
            maxLines = RedBoxSafeIo.MAX_LOGCAT_LINES
        )
        assertTrue("Output length (${output.length}) must respect cap", output.length <= RedBoxSafeIo.MAX_LOGCAT_BYTES + 128)
        assertTrue("Should keep newest tail lines", output.contains("line-2000"))
        assertFalse("Should drop oldest lines", output.contains("line-1 qemu-ok"))
        assertTrue("Should note trimming/truncation", output.contains("trimmed") || output.contains("truncated"))
    }

    @Test
    fun safeIo_streamingWriteAndBufferedCopyRoundTripCleanly() {
        val payload = "RedBox PC Emulator v1.5.1 — UTF-8 ✓ 🚀\n".repeat(250)
        val written = ByteArrayOutputStream()
        RedBoxSafeIo.writeUtf8Streaming(written, payload)
        assertEquals(payload, written.toString(Charsets.UTF_8.name()))

        val copied = ByteArrayOutputStream()
        val count = RedBoxSafeIo.copyStreamBuffered(ByteArrayInputStream(written.toByteArray()), copied)
        assertEquals(written.size().toLong(), count)
        assertEquals(payload, copied.toString(Charsets.UTF_8.name()))
    }

    @Test
    fun safeIo_computeInSampleSizeDownsamplesHighMegapixelAvatars() {
        // 12 MP camera photo (4000x3000) -> 256px target
        val sample12Mp = RedBoxSafeIo.computeInSampleSize(4000, 3000, 256, 256)
        assertTrue("12 MP photo should downsample by >= 4x (got $sample12Mp)", sample12Mp >= 4)

        // 48 MP camera photo (8000x6000) -> 256px target
        val sample48Mp = RedBoxSafeIo.computeInSampleSize(8000, 6000, 256, 256)
        assertTrue("48 MP photo should downsample by >= 8x (got $sample48Mp)", sample48Mp >= 8)

        // Small avatar (200x200) -> stays 1x
        assertEquals(1, RedBoxSafeIo.computeInSampleSize(200, 200, 256, 256))
    }

    @Test
    fun backupCodec_rejectsOversizedRawStringImmediately() {
        val hugeString = "a".repeat(RedBoxSafeIo.MAX_FULL_BACKUP_JSON_BYTES.toInt() + 1024)
        assertNull(RedBoxFullBackupCodec.parseBackupJson(hugeString))
    }

    // =========================================================================
    // DEVICE COMPATIBILITY: Redmi Pad Pro & Samsung Galaxy A05s + Android 10-16
    // =========================================================================

    @Test
    fun deviceCompatibility_redmiPadProAndGalaxyA05sBudgetsAreSafe() {
        // Redmi Pad Pro (8 GB RAM, Snapdragon 7s Gen 2: 4x big + 4x little, arm64-v8a, Android 16)
        val redmiPadPro = RedBoxDeviceReadiness.computeRecommendation(
            deviceModel = "Redmi Pad Pro",
            androidVersion = "Android 16 (API 36)",
            abi = "arm64-v8a",
            cpuCores = 8,
            bigCores = 4,
            maxCpuFreqMhz = 2400,
            totalRamMb = 8192L,
            availableRamMb = 4200L,
            freeStorageGb = 85.0,
            batteryTempC = 32.0f,
            thermalStatus = 0
        )
        assertEquals("arm64-v8a", redmiPadPro.abi)
        assertTrue(redmiPadPro.recommendedMaxRamMb >= 3072)
        assertTrue(redmiPadPro.recommendedMaxCores >= 4)

        val redmiWin10Budget = RedBoxMemoryGuard.computeSafeBudget(
            requestedRamMb = 3072,
            requestedTcgCacheMb = 256,
            hostTotalRamMb = 8192,
            hostAvailRamMb = 4200
        )
        assertEquals(3072, redmiWin10Budget.effectiveRamMb)
        assertEquals(256, redmiWin10Budget.effectiveTcgCacheMb)
        assertFalse(redmiWin10Budget.wasClamped)

        // Samsung Galaxy A05s (4 GB RAM variant, Snapdragon 680: 4x big + 4x little, arm64-v8a, Android 14)
        val galaxyA05s4Gb = RedBoxDeviceReadiness.computeRecommendation(
            deviceModel = "samsung SM-A057F",
            androidVersion = "Android 14 (API 34)",
            abi = "arm64-v8a",
            cpuCores = 8,
            bigCores = 4,
            maxCpuFreqMhz = 2400,
            totalRamMb = 4096L,
            availableRamMb = 1800L,
            freeStorageGb = 30.0,
            batteryTempC = 34.0f,
            thermalStatus = 0
        )
        assertEquals("arm64-v8a", galaxyA05s4Gb.abi)
        assertTrue("Galaxy A05s 4GB should keep safe <= 2048 MB guest RAM", galaxyA05s4Gb.recommendedMaxRamMb <= 2048)

        // If a Galaxy A05s 4 GB user tries to launch a 4096 MB Windows 10 VM, MemoryGuard clamps safely
        val a05sClamped = RedBoxMemoryGuard.computeSafeBudget(
            requestedRamMb = 4096,
            requestedTcgCacheMb = 512,
            hostTotalRamMb = 4096,
            hostAvailRamMb = 1800
        )
        assertTrue(a05sClamped.wasClamped)
        assertEquals(128, a05sClamped.effectiveTcgCacheMb)
        assertTrue("Clamped RAM (${a05sClamped.effectiveRamMb} MB) must prevent lmkd kill", a05sClamped.effectiveRamMb <= 2176)
    }

    // =========================================================================
    // WINDOWS XP, VISTA, 7, 10, 11 VM WORKFLOWS VERIFICATION
    // =========================================================================

    @Test
    fun windowsWorkflows_xpVista71011PresetsAndConfigsRemainValid() {
        val xpPreset = RedBoxOsPresetCatalog.presets.first { it.id == "winxp_classic" }
        assertEquals("x86", xpPreset.architecture)
        assertEquals("IDE", xpPreset.diskInterface)
        assertEquals("AC97", xpPreset.soundCard)
        assertEquals("UHCI", xpPreset.usbController)

        val win7Preset = RedBoxOsPresetCatalog.presets.first { it.id == "win7_fast" }
        assertEquals("x86_64", win7Preset.architecture)
        assertEquals("AHCI", win7Preset.diskInterface)
        assertEquals("UHCI", win7Preset.usbController)
        assertEquals("pc", win7Preset.machineType)

        val win1011Preset = RedBoxOsPresetCatalog.presets.first { it.id == "win10_11_turbo" }
        assertEquals("x86_64", win1011Preset.architecture)
        assertEquals("q35", win1011Preset.machineType)
        assertEquals("AHCI", win1011Preset.diskInterface)
        assertEquals("XHCI", win1011Preset.usbController)
        assertEquals("Haswell", win1011Preset.cpuModel)

        // Verify Windows Vista custom config (PC i440FX + AHCI/IDE + Intel HDA + UHCI + Tablet)
        val vistaVm = VMModel(
            name = "Windows Vista SP2",
            architecture = "x86_64",
            ram = "2048 MB",
            cpuCores = "2 cores",
            diskImage = "content://com.android.externalstorage.documents/vista.qcow2",
            diskImageName = "vista.qcow2",
            isoImage = "",
            isoImageName = "",
            cpuModel = "core2duo",
            machineType = "pc",
            diskInterface = "AHCI",
            displayAdapter = "Standard VGA",
            graphicsEngine = "RGE",
            soundCard = "Intel HDA",
            networkAdapter = "Intel E1000",
            usbController = "UHCI",
            pointerMode = "Tablet"
        )
        val sanitizedVista = RedBoxFullBackupCodec.sanitizeVmForBackup(vistaVm)
        assertEquals("", sanitizedVista.diskImage)
        assertEquals("vista.qcow2", sanitizedVista.diskImageName)
        assertEquals("UHCI", sanitizedVista.usbController)
        assertTrue(RedBoxCpuCatalog.isSupported(vistaVm.cpuModel))

        // Verify Windows 11 AI blueprint builds safely with modern Q35/Haswell/XHCI defaults
        val win11Blueprint = RedBoxAiEngine.buildVmFromPrompt("Build a Windows 11 VM")
        assertNotNull(win11Blueprint)
        assertEquals("x86_64", win11Blueprint!!.vm.architecture)
        assertEquals("q35", win11Blueprint.vm.machineType)
        assertEquals("XHCI", win11Blueprint.vm.usbController)
        assertEquals("RGE", win11Blueprint.vm.graphicsEngine)
    }
}
