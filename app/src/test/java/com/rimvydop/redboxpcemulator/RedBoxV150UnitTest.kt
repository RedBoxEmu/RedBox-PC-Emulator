package com.rimvydop.redboxpcemulator

import com.rimvydop.redboxpcemulator.ui.theme.RedBoxThemePack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RedBoxV150UnitTest {

    @Test
    fun vmModel_hasBackwardCompatibleV150Defaults() {
        val vm = VMModel(
            name = "Minimal VM",
            architecture = "x86_64",
            ram = "2048 MB",
            cpuCores = "2 cores",
            diskImage = "",
            diskImageName = "",
            isoImage = "",
            isoImageName = ""
        )
        assertEquals("Auto", vm.displayResolution)
        assertEquals(32, vm.vramMb)
        assertEquals("Writeback", vm.diskCacheMode)
        assertFalse(vm.bootMenu)
        assertFalse(vm.virtioBalloon)
        assertEquals("", vm.usbDriveImage)
        assertEquals("", vm.usbDriveImageName)
        assertEquals("", vm.notes)
        assertFalse(vm.isFavorite)
        assertEquals(0L, vm.lastRunEpochMs)
        assertEquals(0L, vm.totalRuntimeSeconds)
    }

    @Test
    fun aiAssistantV2_autoOptimizeAppliesSafeFixesWithoutBreakingWindowsIdeBus() {
        val unoptimizedWin10 = VMModel(
            name = "Windows 10 Pro",
            architecture = "x86_64",
            ram = "4096 MB",
            cpuCores = "4 cores",
            diskImage = "content://disk/win10.qcow2",
            diskImageName = "win10.qcow2",
            isoImage = "",
            isoImageName = "",
            cpuModel = "n270",
            diskInterface = "IDE",
            graphicsEngine = "SDL",
            usbController = "UHCI",
            tcgCache = "1024 MB",
            multiThreadedTcg = false,
            disableHpet = true,
            virtioIoThread = true,
            threeDAcceleration = true,
            displayResolution = "Auto",
            vramMb = 16,
            bigCorePinning = false
        )

        val proposal = RedBoxAiEngine.buildOptimizationProposal(unoptimizedWin10, vmIndex = 2)
        assertNotNull("Expected optimization proposal", proposal)
        proposal!!
        assertEquals(2, proposal.targetVmIndex)
        assertTrue(proposal.changes.isNotEmpty())

        val fixed = proposal.optimizedVm
        assertEquals("RGE", fixed.graphicsEngine)
        assertEquals("Haswell", fixed.cpuModel)
        assertEquals("XHCI", fixed.usbController)
        assertEquals("256 MB", fixed.tcgCache)
        assertTrue(fixed.multiThreadedTcg)
        assertFalse(fixed.disableHpet)
        assertFalse(fixed.virtioIoThread)
        assertFalse(fixed.threeDAcceleration)
        assertEquals("1280x720", fixed.displayResolution)
        assertEquals(32, fixed.vramMb)
        assertTrue(fixed.bigCorePinning)
        // Crucial safety guarantee: NEVER auto-flip IDE -> AHCI on Windows (prevents BSOD 0x7B)
        assertEquals("IDE", fixed.diskInterface)
    }

    @Test
    fun aiAssistantV2_vmBuilderCreatesTunedBlueprintsForPopularOses() {
        val xp = RedBoxAiEngine.buildVmFromPrompt("Build a Windows XP VM for classic games")
        assertNotNull(xp)
        assertEquals("x86", xp!!.vm.architecture)
        assertEquals("IDE", xp.vm.diskInterface)
        assertEquals("UHCI", xp.vm.usbController)

        val linux = RedBoxAiEngine.buildVmFromPrompt("Create a Linux VM for coding")
        assertNotNull(linux)
        assertEquals("x86_64", linux!!.vm.architecture)
        assertEquals("VirtIO SCSI", linux.vm.diskInterface)
        assertEquals("VirtIO Sound", linux.vm.soundCard)
        assertTrue(linux.vm.virtioBalloon)

        val reactOs = RedBoxAiEngine.buildVmFromPrompt("Make me a ReactOS PC")
        assertNotNull(reactOs)
        assertEquals("x86", reactOs!!.vm.architecture)
        assertEquals("AC97", reactOs.vm.soundCard)

        val ignored = RedBoxAiEngine.buildVmFromPrompt("How fast is Windows 10?")
        assertNull(ignored)
    }

    @Test
    fun aiAssistantV2_logDoctorDetectsOomThermalAndPermissionErrors() {
        val emptyDiag = RedBoxAiEngine.diagnoseSupportLog("", emptyList())
        assertTrue(emptyDiag.contains("No diagnostic log entries"))

        val crashLog = """
            2026-12-08 10:00:01  Memory guard clamped RAM from 6144 MB to 3072 MB
            2026-12-08 10:02:14  Thermal status SEVERE — auto-pacing FPS
            2026-12-08 10:04:55  :qemu service disconnected unexpectedly
        """.trimIndent()
        val diag = RedBoxAiEngine.diagnoseSupportLog(crashLog, emptyList())
        assertTrue(diag.contains("Memory Pressure"))
        assertTrue(diag.contains("Thermal Throttling"))
        assertTrue(diag.contains("Process Stopped"))
    }

    @Test
    fun deviceReadiness_computesSafeRecommendationsAcrossTiers() {
        val flagship = RedBoxDeviceReadiness.computeRecommendation(
            cpuCores = 8,
            bigCores = 4,
            maxCpuFreqMhz = 3200,
            totalRamMb = 12288,
            availableRamMb = 6400,
            freeStorageGb = 64.0,
            batteryTempC = 32.5f,
            thermalStatus = 0
        )
        assertEquals("Flagship Ready", flagship.rating)
        assertTrue(flagship.recommendedMaxRamMb >= 4096)
        assertEquals(4, flagship.recommendedMaxCores)
        assertTrue(flagship.recommendedTcgCacheMb >= 256)

        val budget = RedBoxDeviceReadiness.computeRecommendation(
            cpuCores = 4,
            bigCores = 2,
            maxCpuFreqMhz = 1800,
            totalRamMb = 4096,
            availableRamMb = 1600,
            freeStorageGb = 2.5,
            batteryTempC = 43.0f,
            thermalStatus = 2
        )
        assertEquals("Lightweight", budget.rating)
        assertTrue(budget.recommendedMaxRamMb <= 2048)
        assertEquals(2, budget.recommendedMaxCores)
        assertTrue(budget.recommendedTcgCacheMb in 128..256)
        assertTrue(budget.advice.any { it.contains("Low free storage") })
        assertTrue(budget.advice.any { it.contains("warm") })
    }

    @Test
    fun fullBackupCodec_sanitizesContentUrisAndPreservesV150Metadata() {
        val vm = VMModel(
            name = "Backup Win10",
            architecture = "x86_64",
            ram = "4096 MB",
            cpuCores = "4 cores",
            diskImage = "content://com.android.externalstorage/win10.qcow2",
            diskImageName = "win10.qcow2",
            isoImage = "/data/user/0/app/files/marketplace_downloads/TinyCorePure64-current.iso",
            isoImageName = "TinyCorePure64-current.iso",
            displayResolution = "1280x720",
            vramMb = 64,
            diskCacheMode = "Turbo (No-Flush)",
            bootMenu = true,
            virtioBalloon = true,
            usbDriveImage = "content://com.android.externalstorage/usb.img",
            usbDriveImageName = "usb.img",
            notes = "Admin password hint",
            isFavorite = true,
            lastRunEpochMs = 1796630000000L,
            totalRuntimeSeconds = 4200L
        )

        val sanitized = RedBoxFullBackupCodec.sanitizeVmForBackup(vm)
        // Device-scoped content:// URIs must be stripped cleanly
        assertEquals("", sanitized.diskImage)
        assertEquals("", sanitized.usbDriveImage)
        // Local marketplace ISO path stays intact
        assertTrue(sanitized.isoImage.endsWith("TinyCorePure64-current.iso"))
        // v1.5.0 metadata & hardware preserved
        assertEquals("1280x720", sanitized.displayResolution)
        assertEquals(64, sanitized.vramMb)
        assertEquals("Turbo (No-Flush)", sanitized.diskCacheMode)
        assertTrue(sanitized.bootMenu)
        assertTrue(sanitized.virtioBalloon)
        assertEquals("Admin password hint", sanitized.notes)
        assertTrue(sanitized.isFavorite)
        assertEquals(4200L, sanitized.totalRuntimeSeconds)

        // Toolbar config includes v1.5.0 CRT_FILTER action
        val entries = VmToolbarConfigStore.deserialize("keys:1,hud:1")
        assertTrue(entries.any { it.action == VmToolbarAction.CRT_FILTER })
    }

    @Test
    fun marketplace20_hasNewFreeOsesAndZipIsoExtractorAndSourceForgeUa() {
        val ids = RedBoxMarketplaceCatalog.items.map { it.id }.toSet()
        assertTrue("tinycore-pure64-15" in ids)
        assertTrue("slitaz-core64" in ids)
        assertTrue("reactos-0-4-15-live" in ids)

        assertEquals(
            "Wget/1.21",
            RedBoxMarketplaceCatalog.resolveUserAgentForUrl("https://sourceforge.net/projects/reactos/files/test.zip/download")
        )
        assertTrue(
            RedBoxMarketplaceCatalog.resolveUserAgentForUrl("https://distro.ibiblio.org/test.iso")
                .contains("RedBox-PC-Emulator/1.5.0")
        )

        // Test built-in ZIP ISO extractor
        val tempRoot = java.nio.file.Files.createTempDirectory("redbox_zip_test").toFile()
        try {
            val zipFile = File(tempRoot, "liveos.zip")
            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                zos.putNextEntry(ZipEntry("readme.txt"))
                zos.write("hello".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("nested/ReactOS-Live.iso"))
                zos.write(ByteArray(2048) { 0x42 })
                zos.closeEntry()
            }
            val outDir = File(tempRoot, "out")
            val extracted = RedBoxMarketplaceCatalog.extractIsoFromZip(zipFile, outDir)
            assertNotNull(extracted)
            assertEquals("ReactOS-Live.iso", extracted!!.name)
            assertEquals(2048L, extracted.length())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun macroStore_roundTripsCustomMacros() {
        val macros = listOf(
            RedBoxMacroEntry("IP Info", "ipconfig /all"),
            RedBoxMacroEntry("Update", "sudo apt update && sudo apt upgrade")
        )
        val encoded = RedBoxMacroStore.encode(macros)
        val decoded = RedBoxMacroStore.decode(encoded)
        assertEquals(macros, decoded)
    }

    @Test
    fun aiAssistantV2_richReplyAttachesActionCardsForOptimizeAndBuild() {
        val unoptimized = VMModel(
            name = "Windows 10",
            architecture = "x86_64",
            ram = "4096 MB",
            cpuCores = "4 cores",
            diskImage = "",
            diskImageName = "",
            isoImage = "",
            isoImageName = "",
            graphicsEngine = "SDL",
            cpuModel = "n270"
        )
        val optReply = RedBoxAiEngine.generateOfflineRichReply(
            prompt = "Auto-optimize my VM",
            savedVMs = listOf(unoptimized),
            focusedVM = unoptimized,
            focusedVmIndex = 0
        )
        assertNotNull(optReply.fixProposal)
        assertEquals("RGE", optReply.fixProposal!!.optimizedVm.graphicsEngine)

        val buildReply = RedBoxAiEngine.generateOfflineRichReply(
            prompt = "Build a Linux VM",
            savedVMs = emptyList()
        )
        assertNotNull(buildReply.vmBlueprint)
        assertEquals("x86_64", buildReply.vmBlueprint!!.vm.architecture)
    }
}
