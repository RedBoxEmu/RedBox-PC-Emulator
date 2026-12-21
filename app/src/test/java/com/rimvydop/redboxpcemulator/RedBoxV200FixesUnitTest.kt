package com.rimvydop.redboxpcemulator

import androidx.compose.ui.graphics.luminance
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxThemePack
import com.rimvydop.redboxpcemulator.ui.theme.redBoxPaletteFor
import com.rimvydop.redboxpcemulator.ui.theme.redBoxThemeIconsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit verification for RedBox v2.0.0 Fixes & Feature Pack:
 * - Full 4 GB+ guest RAM fix (Windows no longer clamped to 2 GB on 6-8 GB devices)
 * - New 7-button default toolbar: Keys, HUD, Settings, Logs, Rec, Stop, Hide
 * - Optional KVM safe defaults
 * - Theme Pack 2 palettes + custom theme icons
 * - News & Announcements + NativeBox promotion
 * - RedBox Compatibility Database (RCD)
 * - Preconfigured VM Market catalog
 * - RedBox AI QCOW2 / IMG / VHD / VDI import tutorial
 * - Updated v2.0.0 What's New catalog
 */
class RedBoxV200FixesUnitTest {

    @Test
    fun memoryGuard_givesFull4GbOn6GbAnd8GbHostsEvenWithCachedApps() {
        // 6 GB Snapdragon tablet/phone (totalMem ~5600 MB after modem/GPU carveout) passes FULL 4096 MB!
        val sixGbQualcomm = RedBoxMemoryGuard.computeSafeBudget(
            requestedRamMb = 4096,
            requestedTcgCacheMb = 256,
            hostTotalRamMb = 5600,
            hostAvailRamMb = 1800
        )
        assertEquals(4096, sixGbQualcomm.effectiveRamMb)
        assertEquals(256, sixGbQualcomm.effectiveTcgCacheMb)
        assertFalse(sixGbQualcomm.wasClamped)

        // 8 GB tablet (e.g. Redmi Pad Pro reporting ~7450 MB totalMem) with cached apps
        val eightGb = RedBoxMemoryGuard.computeSafeBudget(
            requestedRamMb = 4096,
            requestedTcgCacheMb = 512,
            hostTotalRamMb = 7450,
            hostAvailRamMb = 2100
        )
        assertEquals(4096, eightGb.effectiveRamMb)
        assertEquals(512, eightGb.effectiveTcgCacheMb)
        assertFalse(eightGb.wasClamped)

        // Q35 and PC below-4G layout prevents Q35's 2.0 GiB truncation (1.8 GB Hardware Reserved bug)
        val q35Layout = RedBoxMemoryGuard.computeGuestMemoryLayout(4096, "q35")
        assertEquals(2816, q35Layout.maxRamBelow4gMb)
        assertEquals(2816, q35Layout.below4gMb)
        assertEquals(1280, q35Layout.above4gMb)

        val pcLayout = RedBoxMemoryGuard.computeGuestMemoryLayout(4096, "pc")
        assertEquals(3584, pcLayout.maxRamBelow4gMb)
        assertEquals(3584, pcLayout.below4gMb)
        assertEquals(512, pcLayout.above4gMb)

        // 12 GB flagship requesting 8 GB RAM
        val twelveGb = RedBoxMemoryGuard.computeSafeBudget(
            requestedRamMb = 8192,
            requestedTcgCacheMb = 512,
            hostTotalRamMb = 12288,
            hostAvailRamMb = 3200
        )
        assertEquals(8192, twelveGb.effectiveRamMb)
        assertFalse(twelveGb.wasClamped)

        // RAM string parser handles GB and MB cleanly
        assertEquals(4096, RedBoxMemoryGuard.parseRamMb("4096 MB"))
        assertEquals(4096, RedBoxMemoryGuard.parseRamMb("4 GB"))
        assertEquals(4096, RedBoxMemoryGuard.parseRamMb("4"))
        assertEquals(2048, RedBoxMemoryGuard.parseRamMb("2048"))
        assertEquals(4608, RedBoxMemoryGuard.parseRamMb("4.5 GB"))
    }

    @Test
    fun defaultToolbar_matchesExactSevenRequestedButtons() {
        val enabledByDefault = VmToolbarConfigStore.defaultEntries()
            .filter { it.enabled }
            .map { it.action }

        assertEquals(
            listOf(
                VmToolbarAction.KEYS,
                VmToolbarAction.HUD,
                VmToolbarAction.SETTINGS,
                VmToolbarAction.LOGS,
                VmToolbarAction.RECORD,
                VmToolbarAction.STOP,
                VmToolbarAction.HIDE
            ),
            enabledByDefault
        )
    }

    @Test
    fun vmModel_optionalKvmDefaultsSafelyToFalse() {
        val vm = VMModel(
            name = "Test PC",
            architecture = "x86_64",
            ram = "4096 MB",
            cpuCores = "4 cores",
            diskImage = "",
            diskImageName = "",
            isoImage = "",
            isoImageName = ""
        )
        assertFalse(vm.enableKvm)
    }

    @Test
    fun themePack2_hasFourNewThemesWithValidLuminanceAndCustomIcons() {
        val pack2 = RedBoxThemePack.entries.filter { it.isPack2 }
        assertEquals(4, pack2.size)
        assertTrue(RedBoxThemePack.CYBERPUNK in pack2)
        assertTrue(RedBoxThemePack.EMERALD_PRO in pack2)
        assertTrue(RedBoxThemePack.ROSE_GOLD in pack2)
        assertTrue(RedBoxThemePack.MIDNIGHT_AMOLED in pack2)

        val defaultIcons = redBoxThemeIconsFor(RedBoxThemePack.DEFAULT)
        pack2.forEach { pack ->
            val dark = redBoxPaletteFor(pack, darkTheme = true)
            val light = redBoxPaletteFor(pack, darkTheme = false)
            assertTrue("${pack.id} dark bg must be dark", dark.background.luminance() < 0.10f)
            assertTrue("${pack.id} light bg must be light", light.background.luminance() > 0.85f)

            val icons = redBoxThemeIconsFor(pack)
            assertNotEquals("Pack 2 theme ${pack.id} must change theme emblem icon", defaultIcons.emblem, icons.emblem)
            assertNotEquals("Pack 2 theme ${pack.id} must change Home icon", defaultIcons.home, icons.home)
            assertTrue(icons.styleLabel.isNotBlank())
        }
    }

    @Test
    fun newsCatalog_containsNativeBoxPromotionAndV200Release() {
        assertTrue(RedBoxNewsCatalog.articles.any { it.isPartnerPromo && it.title.contains("NativeBox", ignoreCase = true) })
        assertTrue(RedBoxNewsCatalog.articles.any { it.title.contains("2.0.0") })
    }

    @Test
    fun rcdDatabase_providesVerifiedProfilesAndOptimalNvmeVmCreation() {
        assertTrue(RedBoxCompatibilityDb.entries.size >= 15)
        val win11Results = RedBoxCompatibilityDb.search("Windows 11", RcdCategory.WINDOWS, null)
        assertTrue(win11Results.isNotEmpty())

        val optimalWin11 = win11Results.first().toOptimalVmModel()
        assertEquals("q35", optimalWin11.machineType)
        assertEquals("NVMe", optimalWin11.diskInterface)
        assertEquals("4096 MB", optimalWin11.ram)
    }

    @Test
    fun vmMarket_includesPreconfiguredVirtualMachinesCatalog() {
        assertTrue(MarketplaceCategory.PRECONFIGURED_VMS in MarketplaceCategory.entries)
        assertTrue(RedBoxPreconfiguredVmCatalog.profiles.size >= 8)
        val win11 = RedBoxPreconfiguredVmCatalog.profiles.first { it.id == "prebuilt_win11_pro" }
        assertEquals("q35", win11.template.machineType)
        assertEquals("NVMe", win11.template.diskInterface)
        assertEquals("4096 MB", win11.template.ram)
    }

    @Test
    fun redBoxAi_providesQcow2AndImgImportTutorial() {
        val reply = RedBoxAiEngine.generateOfflineReply(
            prompt = "How to add & import QCOW2 / IMG disk images?",
            savedVMs = emptyList()
        )
        assertTrue(reply.contains("QCOW2", ignoreCase = true))
        assertTrue(reply.contains(".img", ignoreCase = true))
        assertTrue(reply.contains(".vhd", ignoreCase = true))
        assertTrue(reply.contains("Disk Studio", ignoreCase = true))
        assertTrue(reply.contains("NVMe", ignoreCase = true))
    }

    @Test
    fun whatsNewCatalog_isUpdatedToV200MasterEdition() {
        assertTrue(RedBoxWhatsNewCatalog.VERSION_TITLE.contains("2.0.0"))
        assertFalse(RedBoxWhatsNewCatalog.VERSION_TITLE.contains("1.5.1"))
        assertTrue(RedBoxWhatsNewCatalog.highlights.size >= 5)
    }
}
