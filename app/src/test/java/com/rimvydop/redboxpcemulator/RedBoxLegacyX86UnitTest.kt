package com.rimvydop.redboxpcemulator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression test suite for RedBox 2.0 legacy 32-bit x86 compatibility fix.
 *
 * Verifies:
 * 1. Windows XP x86 (32-bit) receives safe 32-bit PCI MMIO headroom (<= 3072 MB,
 *    max-ram-below-4g=3072M), clean 32-bit CPU default (`coreduo`), UHCI legacy USB
 *    input, single-BAR Standard VGA (`edid=off`), and safe legacy VRAM (<= 32 MB).
 * 2. Windows XP x64 (64-bit) remains 100% untouched (full 4096 MB RAM, 3584M below-4G,
 *    existing CPU/USB/EDID configuration preserved).
 * 3. Windows 7 x86 (32-bit) retains up to 3072 MB usable RAM, PAE/SSE2/NX-capable
 *    `coreduo` (or user-selected `SandyBridge`), and working UHCI tablet/mouse.
 * 4. Preconfigured VM Market & Compatibility Database Windows XP SP3 profiles use
 *    known-good Standard VGA + Core Duo + UHCI + IDE settings.
 */
class RedBoxLegacyX86UnitTest {

    @Test
    fun windowsXpX86GetsSafe32BitDisplayMemoryCpuAndLegacyUsbConfig() {
        val cfg = RedBoxLegacyX86Policy.resolveLaunchConfig(
            architecture = "x86",
            requestedRamMb = 4096,
            cpuModel = "Default",
            machineType = "pc",
            usbController = "XHCI",
            displayAdapter = "Standard VGA",
            vramMb = 64
        )

        assertEquals("x86", cfg.architecture)
        assertEquals(3072, cfg.effectiveRamMb)
        assertEquals(3072, cfg.pcMaxRamBelow4gMb)
        assertEquals("coreduo", cfg.effectiveCpuModel)
        assertEquals("UHCI", cfg.effectiveUsbController)
        assertEquals(32, cfg.effectiveVramMb)
        assertFalse(cfg.allowStdVgaEdidBar)
        assertTrue(cfg.adjustments.size >= 4)
    }

    @Test
    fun windowsXpX64RemainsCompletelyUnchanged() {
        val cfg = RedBoxLegacyX86Policy.resolveLaunchConfig(
            architecture = "x86_64",
            requestedRamMb = 4096,
            cpuModel = "Default",
            machineType = "pc",
            usbController = "XHCI",
            displayAdapter = "Standard VGA",
            vramMb = 64
        )

        assertEquals("x86_64", cfg.architecture)
        assertEquals(4096, cfg.effectiveRamMb)
        assertEquals(3584, cfg.pcMaxRamBelow4gMb)
        assertEquals("Default", cfg.effectiveCpuModel)
        assertEquals("XHCI", cfg.effectiveUsbController)
        assertEquals(64, cfg.effectiveVramMb)
        assertTrue(cfg.allowStdVgaEdidBar)
        assertTrue(cfg.adjustments.isEmpty())
    }

    @Test
    fun windows7X86PreservesExplicitCpuAndUpTo3GbUsableRam() {
        val cfg = RedBoxLegacyX86Policy.resolveLaunchConfig(
            architecture = "x86",
            requestedRamMb = 2048,
            cpuModel = "SandyBridge",
            machineType = "pc",
            usbController = "UHCI",
            displayAdapter = "Standard VGA",
            vramMb = 32
        )

        assertEquals("x86", cfg.architecture)
        assertEquals(2048, cfg.effectiveRamMb)
        assertEquals("SandyBridge", cfg.effectiveCpuModel)
        assertEquals("UHCI", cfg.effectiveUsbController)
        assertEquals(32, cfg.effectiveVramMb)
        assertFalse(cfg.allowStdVgaEdidBar)
        assertTrue(cfg.adjustments.isEmpty())
    }

    @Test
    fun legacyX86OnQ35RespectsExplicitXhciAndVirtioVram() {
        val cfg = RedBoxLegacyX86Policy.resolveLaunchConfig(
            architecture = "x86",
            requestedRamMb = 2048,
            cpuModel = "core2duo",
            machineType = "q35",
            usbController = "XHCI",
            displayAdapter = "VirtIO VGA",
            vramMb = 64
        )

        assertEquals("x86", cfg.architecture)
        assertEquals("XHCI", cfg.effectiveUsbController)
        assertEquals(64, cfg.effectiveVramMb)
        assertEquals("core2duo", cfg.effectiveCpuModel)
    }

    @Test
    fun preconfiguredWindowsXpSp3TemplatesUseReliableLegacyX86Settings() {
        val marketXp = RedBoxPreconfiguredVmCatalog.profiles.first { it.id == "prebuilt_winxp_retro" }
        assertEquals("x86", marketXp.template.architecture)
        assertEquals("Standard VGA", marketXp.template.displayAdapter)
        assertEquals("coreduo", marketXp.template.cpuModel)
        assertEquals("UHCI", marketXp.template.usbController)
        assertEquals("IDE", marketXp.template.diskInterface)
        assertEquals("pc", marketXp.template.machineType)

        val rcdXp = RedBoxCompatibilityDb.entries.first { it.id == "rcd_winxp" }
        assertEquals("Standard VGA", rcdXp.displayAdapter)
        assertEquals("coreduo", rcdXp.cpuModel)
        assertEquals("UHCI", rcdXp.usbController)
        assertEquals("IDE", rcdXp.diskInterface)
    }

    @Test
    fun ipcArchitectureKeyIsDefinedAndNonBlank() {
        assertEquals("architecture", QemuIpc.KEY_ARCHITECTURE)
    }
}
