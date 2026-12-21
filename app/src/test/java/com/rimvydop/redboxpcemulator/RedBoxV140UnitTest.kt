package com.rimvydop.redboxpcemulator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedBoxV140UnitTest {

    @Test
    fun osPresets_allHaveSupportedCpusAndSafeUsbDrivers() {
        val presets = RedBoxOsPresetCatalog.presets
        assertEquals(6, presets.size)
        assertEquals(presets.size, presets.map { it.id }.toSet().size)

        presets.forEach { preset ->
            assertTrue(
                "Preset ${preset.id} CPU ${preset.cpuModel} should be in catalog",
                RedBoxCpuCatalog.isSupported(preset.cpuModel)
            )
            assertTrue(
                "Preset ${preset.id} USB controller must be XHCI or UHCI",
                preset.usbController == "XHCI" || preset.usbController == "UHCI"
            )
            assertTrue(
                "Preset ${preset.id} pointerMode must be Tablet or Mouse",
                preset.pointerMode == "Tablet" || preset.pointerMode == "Mouse"
            )
        }

        val win10 = presets.first { it.id == "win10_11_turbo" }
        assertEquals("XHCI", win10.usbController)
        assertEquals("Turbo", win10.performancePreset)
        assertEquals("4 cores", win10.cpuCores)
        assertEquals("256 MB", win10.tcgCache)
        assertFalse(win10.disableHpet) // Stable multi-core Windows TCG timers

        // Windows 7 SP1 lacks inbox USB 3.0 XHCI driver, so it must default to UHCI
        val win7 = presets.first { it.id == "win7_fast" }
        assertEquals("UHCI", win7.usbController)
        assertEquals("Tablet", win7.pointerMode)

        val linux = presets.first { it.id == "linux_turbo" }
        assertEquals("VirtIO SCSI", linux.diskInterface)
        assertEquals("XHCI", linux.usbController)
        assertEquals("256 MB", linux.tcgCache)
        assertTrue(linux.disableHpet)
    }

    @Test
    fun portForwardValidator_acceptsSafeUnprivilegedRulesAndRejectsInvalidOnes() {
        val valid = RedBoxPortForwardValidator.parseValidRules(
            "tcp:2222-22, UDP:8080-80, tcp:3389-3389"
        )
        assertEquals(
            listOf("tcp:2222-22", "udp:8080-80", "tcp:3389-3389"),
            valid
        )

        // Privileged Android host ports (< 1024), bad protocols, and malformed strings must be dropped
        val filtered = RedBoxPortForwardValidator.parseValidRules(
            "tcp:80-80, tcp:443-443, icmp:2222-22, tcp:70000-22, tcp:2222-0, bogus, tcp:9090-9000"
        )
        assertEquals(listOf("tcp:9090-9000"), filtered)

        assertTrue(RedBoxPortForwardValidator.parseValidRules("").isEmpty())
    }

    @Test
    fun marketplaceCatalog_includesBootableFreeOsCategoryWithValidUrls() {
        val freeOsItems = RedBoxMarketplaceCatalog.items.filter {
            it.category == MarketplaceCategory.FREE_OS
        }
        assertTrue("Expected at least 3 bootable Free OS items", freeOsItems.size >= 3)
        freeOsItems.forEach { item ->
            assertTrue("Expected HTTPS URL for ${item.id}", item.downloadUrl.startsWith("https://"))
            assertTrue("Expected ISO or ZIP archive for ${item.id}",
                item.fileName.endsWith(".iso", ignoreCase = true) ||
                    item.fileName.endsWith(".zip", ignoreCase = true)
            )
        }
    }

    @Test
    fun toolbarConfig_includesV14ControlsAndUpgradesLegacyConfigs() {
        val defaults = VmToolbarConfigStore.defaultEntries()
        // v2.0.0 streamlined default toolbar has exactly: Keys, HUD, Settings, Logs, Rec, Stop, Hide
        assertTrue(defaults.any { it.action == VmToolbarAction.KEYS && it.enabled })
        assertTrue(defaults.any { it.action == VmToolbarAction.HUD && it.enabled })
        assertTrue(defaults.any { it.action == VmToolbarAction.SETTINGS && it.enabled })
        assertTrue(defaults.any { it.action == VmToolbarAction.KEYS_BAR })
        assertTrue(defaults.any { it.action == VmToolbarAction.TOUCH_MODE })
        assertTrue(defaults.any { it.action == VmToolbarAction.SCALING })

        // Existing saved toolbar config must automatically append newly added actions
        val upgraded = VmToolbarConfigStore.deserialize("keys:1,mouse:1,cdrom:1,logs:1,screenshot:1")
        assertEquals(VmToolbarAction.entries.size, upgraded.size)
        assertTrue(upgraded.any { it.action == VmToolbarAction.KEYS_BAR })
        assertTrue(upgraded.any { it.action == VmToolbarAction.TOUCH_MODE })
        assertTrue(upgraded.any { it.action == VmToolbarAction.SCALING })
    }

    @Test
    fun vmModel_hasBackwardCompatibleV14PerformanceDefaults() {
        val vm = VMModel(
            name = "Legacy VM",
            architecture = "x86_64",
            ram = "2048 MB",
            cpuCores = "2",
            diskImage = "",
            diskImageName = "",
            isoImage = "",
            isoImageName = ""
        )
        assertEquals("XHCI", vm.usbController)
        assertEquals("Tablet", vm.pointerMode)
        assertEquals("256 MB", vm.tcgCache)
        assertFalse(vm.disableHpet)
        assertFalse(vm.virtioIoThread)
        assertTrue(vm.bigCorePinning)
        assertEquals("", vm.portForwards)
        assertFalse(vm.sharedFolderEnabled)
    }

    @Test
    fun memoryGuard_preventsLmkdOomAndClampsExcessiveTcgCache() {
        // 8 GB tablet requesting 4096 MB RAM + 1024 MB TCG cache -> keeps full 4096 MB RAM, clamps TCG to 512 MB
        val eightGb = RedBoxMemoryGuard.computeSafeBudget(
            requestedRamMb = 4096,
            requestedTcgCacheMb = 1024,
            hostTotalRamMb = 8192,
            hostAvailRamMb = 2200
        )
        assertEquals(4096, eightGb.effectiveRamMb)
        assertEquals(512, eightGb.effectiveTcgCacheMb)
        assertTrue(eightGb.wasClamped)

        // 4 GB phone requesting 4096 MB RAM -> clamps RAM safely below OOM cliff (<= 2048 MB)
        val fourGbTight = RedBoxMemoryGuard.computeSafeBudget(
            requestedRamMb = 4096,
            requestedTcgCacheMb = 512,
            hostTotalRamMb = 4096,
            hostAvailRamMb = 1800
        )
        assertEquals(128, fourGbTight.effectiveTcgCacheMb)
        assertTrue("Expected RAM clamp on 4 GB host", fourGbTight.effectiveRamMb <= 2048)
        assertTrue(fourGbTight.effectiveRamMb >= 1024)

        // 12 GB flagship with generous headroom -> keeps 4096 MB RAM + 512 MB TCG intact
        val flagship = RedBoxMemoryGuard.computeSafeBudget(
            requestedRamMb = 4096,
            requestedTcgCacheMb = 512,
            hostTotalRamMb = 12288,
            hostAvailRamMb = 6500
        )
        assertEquals(4096, flagship.effectiveRamMb)
        assertEquals(512, flagship.effectiveTcgCacheMb)
        assertFalse(flagship.wasClamped)
    }

    @Test
    fun marketplaceRedirectResolver_upgradesHttpDowngradesToHttps() {
        val upgraded = RedBoxMarketplaceCatalog.resolveSafeRedirectUrl(
            currentUrl = "https://fedorapeople.org/groups/virt/virtio-win/direct-downloads/stable-virtio/virtio-win.iso",
            location = "http://fedorapeople.org/groups/virt/virtio-win/direct-downloads/archive-virtio/virtio-win-0.1.302-1/virtio-win-0.1.302.iso"
        )
        assertEquals(
            "https://fedorapeople.org/groups/virt/virtio-win/direct-downloads/archive-virtio/virtio-win-0.1.302-1/virtio-win-0.1.302.iso",
            upgraded
        )

        val relative = RedBoxMarketplaceCatalog.resolveSafeRedirectUrl(
            currentUrl = "https://fedorapeople.org/groups/virt/virtio-win/direct-downloads/stable-virtio/virtio-win.iso",
            location = "../archive-virtio/virtio-win-0.1.302-1/virtio-win.iso"
        )
        assertTrue(relative.startsWith("https://fedorapeople.org/"))
    }

    @Test
    fun redBoxAiEngine_auditsMisconfiguredVmsAndAnswersHelpQueries() {
        val slowWin10 = VMModel(
            name = "Windows 10",
            architecture = "x86_64",
            ram = "2048 MB",
            cpuCores = "4 cores",
            diskImage = "content://disk/win10.qcow2",
            diskImageName = "win10.qcow2",
            isoImage = "",
            isoImageName = "",
            cpuModel = "n270",
            machineType = "pc",
            diskInterface = "IDE",
            usbController = "UHCI",
            disableHpet = true
        )
        val win10Audit = RedBoxAiEngine.auditVm(slowWin10)
        assertTrue(win10Audit.contains("Haswell"))
        assertTrue(win10Audit.contains("IDE"))
        assertTrue(win10Audit.contains("XHCI"))
        assertTrue(win10Audit.contains("HPET"))

        val win7WithXhci = VMModel(
            name = "Windows 7 SP1",
            architecture = "x86_64",
            ram = "2048 MB",
            cpuCores = "4",
            diskImage = "content://disk/win7.qcow2",
            diskImageName = "win7.qcow2",
            isoImage = "",
            isoImageName = "",
            usbController = "XHCI"
        )
        val win7Audit = RedBoxAiEngine.auditVm(win7WithXhci)
        assertTrue("Expected UHCI warning for Win 7 XHCI", win7Audit.contains("UHCI"))

        val tunedLinux = VMModel(
            name = "Linux Turbo",
            architecture = "x86_64",
            ram = "2048 MB",
            cpuCores = "4",
            diskImage = "content://disk/linux.qcow2",
            diskImageName = "linux.qcow2",
            isoImage = "",
            isoImageName = "",
            cpuModel = "Skylake-Client",
            machineType = "q35",
            diskInterface = "VirtIO SCSI",
            usbController = "XHCI",
            graphicsEngine = "RGE",
            displayResolution = "1280x720",
            vramMb = 32,
            disableHpet = true,
            virtioIoThread = false,
            bigCorePinning = true
        )
        val linuxAudit = RedBoxAiEngine.auditVm(tunedLinux)
        assertTrue(linuxAudit.contains("100 / 100"))

        val virtioReply = RedBoxAiEngine.generateOfflineReply("How to install virtio drivers?", listOf(slowWin10))
        assertTrue(virtioReply.contains("VirtIO-Win Stable Drivers ISO"))

        val portReply = RedBoxAiEngine.generateOfflineReply("How does port forwarding work?", emptyList())
        assertTrue(portReply.contains("tcp:2222-22"))

        val infoReply = RedBoxAiEngine.generateOfflineReply("Tell me RedBox info", listOf(slowWin10), deviceSummary = "Test Tablet")
        assertTrue(infoReply.contains("v2.0.0"))
        assertTrue(infoReply.contains("Test Tablet"))
        assertTrue(infoReply.contains("paypal.me/RimvydopLTU"))
        assertEquals("https://paypal.me/RimvydopLTU", REDBOX_PAYPAL_DONATE_URL)
    }
}
