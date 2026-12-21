package com.rimvydop.redboxpcemulator

import androidx.compose.ui.graphics.luminance
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxThemePack
import com.rimvydop.redboxpcemulator.ui.theme.redBoxPaletteFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedBoxV130UnitTest {

    @Test
    fun themePack1_lightAndDarkPalettes_haveProperContrastAndLuminance() {
        val packs = RedBoxThemePack.entries
        assertTrue(packs.size >= 6)
        assertTrue(packs.contains(RedBoxThemePack.WINTER))
        assertTrue(packs.contains(RedBoxThemePack.HALLOWEEN))
        assertTrue(packs.contains(RedBoxThemePack.AUTUMN))
        assertTrue(packs.contains(RedBoxThemePack.SUMMER))
        assertTrue(packs.contains(RedBoxThemePack.LIQUID_GLASS))

        packs.forEach { pack ->
            assertEquals(pack, RedBoxThemePack.fromId(pack.id))

            val dark = redBoxPaletteFor(pack, darkTheme = true)
            val light = redBoxPaletteFor(pack, darkTheme = false)

            assertTrue("Dark palette ${pack.id} should be marked dark", dark.isDark)
            assertFalse("Light palette ${pack.id} should be marked light", light.isDark)

            // Verify dark background is dark and light background is truly light
            assertTrue("Dark bg luminance too high for ${pack.id}", dark.background.luminance() < 0.10f)
            assertTrue("Light bg luminance too low for ${pack.id}", light.background.luminance() > 0.85f)

            // Verify primary text has high contrast against background in both modes
            assertTrue("Dark text should be bright for ${pack.id}", dark.textPrimary.luminance() > 0.80f)
            assertTrue("Light text should be dark for ${pack.id}", light.textPrimary.luminance() < 0.12f)
        }
    }

    @Test
    fun marketplaceCatalog_coversAllCategoriesWithValidHttpsUrls() {
        val items = RedBoxMarketplaceCatalog.items
        assertTrue(items.size >= 12)
        assertEquals(items.size, items.map { it.id }.toSet().size)

        listOf(
            MarketplaceCategory.DRIVERS,
            MarketplaceCategory.RETRO_GAMES,
            MarketplaceCategory.OLD_FIREFOX,
            MarketplaceCategory.APPS
        ).forEach { category ->
            val inCategory = items.filter { it.category == category }
            assertTrue("Expected multiple items in $category", inCategory.size >= 3)
        }

        items.forEach { item ->
            assertTrue("Expected HTTPS URL for ${item.id}", item.downloadUrl.startsWith("https://"))
            assertTrue("Expected default reviews for ${item.id}", item.defaultReviews.isNotEmpty())
            assertTrue("Expected positive download count for ${item.id}", item.baseDownloads > 0)
        }

        assertEquals("18.4K+", RedBoxMarketplaceCatalog.formatDownloadCount(18420))
        assertEquals("500+", RedBoxMarketplaceCatalog.formatDownloadCount(500))
    }

    @Test
    fun toolbarConfig_supportsReorderingTogglingAndRoundTrip() {
        val defaults = VmToolbarConfigStore.defaultEntries()
        assertTrue(defaults.any { it.action == VmToolbarAction.LOGS && it.enabled })
        assertTrue(defaults.any { it.action == VmToolbarAction.SETTINGS && it.enabled })
        assertTrue(defaults.any { it.action == VmToolbarAction.CDROM })
        assertTrue(defaults.any { it.action == VmToolbarAction.SCREENSHOT })

        val moved = VmToolbarConfigStore.moveUp(defaults, 2)
        assertEquals(defaults[2].action, moved[1].action)
        assertEquals(defaults[1].action, moved[2].action)

        val toggled = VmToolbarConfigStore.toggle(moved, VmToolbarAction.LOGS, false)
        assertFalse(toggled.first { it.action == VmToolbarAction.LOGS }.enabled)

        val serialized = VmToolbarConfigStore.serialize(toggled)
        val restored = VmToolbarConfigStore.deserialize(serialized)
        assertEquals(toggled, restored)

        // Partial legacy string automatically appends any missing actions
        val upgraded = VmToolbarConfigStore.deserialize("keys:1,mouse:0")
        assertEquals(VmToolbarAction.entries.size, upgraded.size)
        assertFalse(upgraded.first { it.action == VmToolbarAction.MOUSE }.enabled)
        assertTrue(upgraded.any { it.action == VmToolbarAction.SCREENSHOT })
    }

    @Test
    fun cpuCatalog_supportsN270AndAbove_andBoosts6And8CoreTcg() {
        val expected = listOf(
            "Default", "n270", "coreduo", "core2duo", "Penryn", "Nehalem",
            "Westmere", "SandyBridge", "IvyBridge", "Haswell", "Broadwell",
            "Skylake-Client", "SapphireRapids", "EPYC", "EPYC-Genoa", "qemu64", "max"
        )
        expected.forEach { cpu ->
            assertTrue("Expected CPU model $cpu to be supported", RedBoxCpuCatalog.isSupported(cpu))
        }

        assertEquals(512, RedBoxCpuCatalog.recommendedTcgCacheMb(cores = 6, requestedCacheMb = 256))
        assertEquals(512, RedBoxCpuCatalog.recommendedTcgCacheMb(cores = 8, requestedCacheMb = 128))
        assertEquals(1024, RedBoxCpuCatalog.recommendedTcgCacheMb(cores = 8, requestedCacheMb = 1024))
        assertEquals(256, RedBoxCpuCatalog.recommendedTcgCacheMb(cores = 4, requestedCacheMb = 256))
    }
}
