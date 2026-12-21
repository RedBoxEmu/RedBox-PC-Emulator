package com.rimvydop.redboxpcemulator

import com.rimvydop.redboxpcemulator.ui.theme.RedBoxThemePack
import com.rimvydop.redboxpcemulator.ui.theme.redBoxPaletteFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RedBoxV200Milestone3And4UnitTest {

    // =========================================================================
    // 1. PORTAL DROPZONE, CLIPBOARD & AIRVIEW HTTP HELPERS
    // =========================================================================

    @Test
    fun portalHttpHelper_sanitizesPathTraversalAndEscapesHtml() {
        assertEquals("passwd", RedBoxPortalHttpHelper.sanitizeFileName("../../etc/passwd"))
        assertEquals("setup_exe", RedBoxPortalHttpHelper.sanitizeFileName("C:\\temp\\setup:exe"))
        assertTrue(RedBoxPortalHttpHelper.sanitizeFileName("   ").startsWith("redbox_upload_"))

        val parsed = RedBoxPortalHttpHelper.parseHttpRequestLine("POST /upload?name=win%20tools.zip HTTP/1.1")
        assertNotNull(parsed)
        assertEquals("POST", parsed!!.first)
        assertEquals("/upload", parsed.second)
        assertEquals("win tools.zip", RedBoxPortalHttpHelper.parseQueryParam(parsed.third, "name"))

        assertEquals(
            "&lt;script&gt;&amp;&quot;&#39;",
            RedBoxPortalHttpHelper.escapeHtml("<script>&\"'")
        )
    }

    // =========================================================================
    // 2. VISUAL GAMEPAD EDITOR PROFILES & SERIALIZATION
    // =========================================================================

    @Test
    fun gamepadConfigStore_roundTripsCustomLayoutAndPresets() {
        val fps = RedBoxGamepadConfigStore.presetFpsWasd()
        assertTrue(fps.dpadUsesWasd)

        val custom = fps.copy(
            presetName = "My FPS",
            scale = 1.2f,
            opacity = 0.65f,
            dpadOffsetX = 40,
            dpadOffsetY = -25,
            buttonsOffsetX = -30,
            buttonsOffsetY = 15
        )
        val encoded = RedBoxGamepadConfigStore.serialize(custom)
        val decoded = RedBoxGamepadConfigStore.deserialize(encoded)

        assertEquals("My FPS", decoded.presetName)
        assertTrue(decoded.dpadUsesWasd)
        assertEquals(custom.keyA, decoded.keyA)
        assertEquals(custom.keyB, decoded.keyB)
        assertEquals(1.2f, decoded.scale, 0.01f)
        assertEquals(0.65f, decoded.opacity, 0.01f)
        assertEquals(40, decoded.dpadOffsetX)
        assertEquals(-25, decoded.dpadOffsetY)
        assertEquals(-30, decoded.buttonsOffsetX)
        assertEquals(15, decoded.buttonsOffsetY)

        // Remap cycling wraps around safely
        val firstKey = RedBoxGamepadConfigStore.remappableKeys.first().keyCode
        val lastKey = RedBoxGamepadConfigStore.remappableKeys.last().keyCode
        assertEquals(firstKey, RedBoxGamepadConfigStore.nextRemappedKey(lastKey))
    }

    // =========================================================================
    // 3. LIQUID GLASS THEME PACK & TABLET TWO-PANE BREAKPOINT
    // =========================================================================

    @Test
    fun liquidGlassThemeAndTabletLayout_resolveCorrectly() {
        assertEquals(RedBoxThemePack.LIQUID_GLASS, RedBoxThemePack.fromId("liquid_glass"))
        val darkGlass = redBoxPaletteFor(RedBoxThemePack.LIQUID_GLASS, darkTheme = true)
        val lightGlass = redBoxPaletteFor(RedBoxThemePack.LIQUID_GLASS, darkTheme = false)
        assertTrue(darkGlass.isDark)
        assertFalse(lightGlass.isDark)

        assertFalse(RedBoxLayoutSpec.isTabletTwoPaneWidth(360))
        assertFalse(RedBoxLayoutSpec.isTabletTwoPaneWidth(600))
        assertTrue(RedBoxLayoutSpec.isTabletTwoPaneWidth(840))
        assertTrue(RedBoxLayoutSpec.isTabletTwoPaneWidth(1280))
    }

    // =========================================================================
    // 4. REDBOX AI v3 ZERO-SETUP CLOUD DEFAULTS & V2.0.0 KNOWLEDGE
    // =========================================================================

    @Test
    fun redBoxAiV3_defaultsToZeroSetupCloudAndKnowsV200Features() {
        val defaultSettings = RedBoxAiSettings()
        assertEquals(RedBoxAiProvider.REDBOX_CLOUD, defaultSettings.provider)
        assertEquals(RedBoxCloudModel.GEMINI_FLASH.id, defaultSettings.cloudModel)
        assertEquals(RedBoxAiProvider.REDBOX_CLOUD, RedBoxAiProvider.fromId(null))
        assertEquals(RedBoxCloudModel.LLAMA_3, RedBoxCloudModel.fromId("llama"))
        assertEquals(RedBoxCloudModel.GEMINI_FLASH, RedBoxCloudModel.fromId("unknown_model"))

        val ctx = RedBoxAiEngine.buildSystemContext(emptyList(), null, "Redmi Pad Pro")
        assertTrue(ctx.contains("v2.0.0"))
        assertTrue(ctx.contains("RGE v3.0"))
        assertTrue(ctx.contains("10.0.2.2:8787"))

        val infoReply = RedBoxAiEngine.generateOfflineReply(
            prompt = "RedBox info",
            savedVMs = emptyList(),
            focusedVM = null,
            deviceSummary = "Redmi Pad Pro"
        )
        assertTrue(infoReply.contains("v2.0.0"))
        assertTrue(infoReply.contains("Liquid Glass"))
        assertTrue(infoReply.contains("AirView"))
    }

    // =========================================================================
    // 5. TOOLBAR MILESTONE 3 UPGRADE COMPATIBILITY
    // =========================================================================

    @Test
    fun toolbarUpgrade_appendsPortalPipExtDisplayAndPointerCapture() {
        val legacy = "keys:1,pause:1,snapshots:1,record:1,stop:1"
        val entries = VmToolbarConfigStore.deserialize(legacy)
        val actions = entries.map { it.action }

        assertTrue(VmToolbarAction.PORTAL in actions)
        assertTrue(VmToolbarAction.PIP in actions)
        assertTrue(VmToolbarAction.EXT_DISPLAY in actions)
        assertTrue(VmToolbarAction.POINTER_CAPTURE in actions)
        assertTrue(entries.first { it.action == VmToolbarAction.HUD }.enabled)
        assertTrue(entries.first { it.action == VmToolbarAction.HIDE }.enabled)
    }
}
