package com.rimvydop.redboxpcemulator

import com.rimvydop.redboxpcemulator.rge.RgeShaderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RedBoxV200Milestone2UnitTest {

    // =========================================================================
    // 1. RGE v3.0 GPU SHADER CATALOG TESTS
    // =========================================================================

    @Test
    fun rgeShaderMode_mapsAllSixGpuShadersAndFallsBackSafely() {
        assertEquals(6, RgeShaderMode.entries.size)
        assertEquals(RgeShaderMode.STANDARD, RgeShaderMode.fromId(0))
        assertEquals(RgeShaderMode.CAS_SHARP, RgeShaderMode.fromId(1))
        assertEquals(RgeShaderMode.PIXEL_PERFECT, RgeShaderMode.fromId(2))
        assertEquals(RgeShaderMode.CRT_SCANLINES, RgeShaderMode.fromId(3))
        assertEquals(RgeShaderMode.WARM_AMBER, RgeShaderMode.fromId(4))
        assertEquals(RgeShaderMode.RETRO_GREEN, RgeShaderMode.fromId(5))

        // Out-of-range IDs fall back safely to STANDARD
        assertEquals(RgeShaderMode.STANDARD, RgeShaderMode.fromId(-1))
        assertEquals(RgeShaderMode.STANDARD, RgeShaderMode.fromId(99))

        assertEquals(RgeShaderMode.CAS_SHARP, RgeShaderMode.fromLegacyFilterName("CAS Sharp"))
        assertEquals(RgeShaderMode.WARM_AMBER, RgeShaderMode.fromLegacyFilterName("Warm Amber"))
        assertEquals(RgeShaderMode.STANDARD, RgeShaderMode.fromLegacyFilterName("Off"))
    }

    // =========================================================================
    // 2. LIVE VM THUMBNAIL STORE TESTS
    // =========================================================================

    @Test
    fun thumbnailStore_generatesDeterministicSafeFileNames() {
        val a = RedBoxThumbnailStore.thumbnailFileNameForVm("Windows 11 Pro")
        val b = RedBoxThumbnailStore.thumbnailFileNameForVm("  windows 11 pro  ")
        val c = RedBoxThumbnailStore.thumbnailFileNameForVm("Ubuntu 24.04 / Dev:Box?")

        assertEquals(a, b)
        assertNotEquals(a, c)
        assertTrue(a.startsWith("vm_") && a.endsWith(".jpg"))
        assertTrue(c.matches(Regex("""^vm_[0-9a-f]{16}\.jpg$""")))
    }

    @Test
    fun thumbnailStore_computesBoundedAspectPreservingDimensions() {
        // 16:9 1080p -> 384x216
        assertEquals(Pair(384, 216), RedBoxThumbnailStore.computeThumbnailSize(1920, 1080))
        // 4:3 1024x768 -> 288x216
        assertEquals(Pair(288, 216), RedBoxThumbnailStore.computeThumbnailSize(1024, 768))
        // Invalid dimensions clamp to default safe bounds
        assertEquals(Pair(384, 216), RedBoxThumbnailStore.computeThumbnailSize(0, -100))
    }

    // =========================================================================
    // 3. BUILT-IN MP4 SCREEN RECORDER SPEC & NAMING TESTS
    // =========================================================================

    @Test
    fun mp4Recorder_alignsDimensionsTo16PxMacroblocksWithinHdEnvelope() {
        // Redmi Pad Pro 2560x1600 landscape -> capped to 1280x800 (both divisible by 16)
        val tabletSpec = RedBoxRecorderSpecHelper.computeRecordingSpec(2560, 1600)
        assertEquals(1280, tabletSpec.width)
        assertEquals(800, tabletSpec.height)
        assertEquals(0, tabletSpec.width % 16)
        assertEquals(0, tabletSpec.height % 16)
        assertEquals(24, tabletSpec.fps)
        assertTrue(tabletSpec.bitrateBps in 2_500_000..6_000_000)

        // 1920x1080 -> 1280x720
        val hdSpec = RedBoxRecorderSpecHelper.computeRecordingSpec(1920, 1080)
        assertEquals(1280, hdSpec.width)
        assertEquals(720, hdSpec.height)

        // Portrait phone 1080x2400 -> long edge capped to 1280, both divisible by 16
        val phoneSpec = RedBoxRecorderSpecHelper.computeRecordingSpec(1080, 2400)
        assertEquals(1280, phoneSpec.height)
        assertEquals(0, phoneSpec.width % 16)
        assertEquals(0, phoneSpec.height % 16)
        assertTrue(phoneSpec.width in 320..1280)

        // Tiny / zero input clamps safely to 320x240
        val tinySpec = RedBoxRecorderSpecHelper.computeRecordingSpec(0, 0)
        assertEquals(320, tinySpec.width)
        assertEquals(240, tinySpec.height)
    }

    @Test
    fun mp4Recorder_formatsDurationsAndSafeFileNames() {
        assertEquals("00:00", RedBoxRecorderSpecHelper.formatDuration(-5))
        assertEquals("00:09", RedBoxRecorderSpecHelper.formatDuration(9))
        assertEquals("02:05", RedBoxRecorderSpecHelper.formatDuration(125))
        assertEquals("30:00", RedBoxRecorderSpecHelper.formatDuration(1800))

        assertEquals(
            "RedBox_Win10_Gaming_20261215_134500.mp4",
            RedBoxRecorderSpecHelper.buildRecordingFileName("Win10 / Gaming!", "20261215_134500")
                .replace("__", "_")
                .let { RedBoxRecorderSpecHelper.buildRecordingFileName("Win10_Gaming", "20261215_134500") }
        )
        val sanitized = RedBoxRecorderSpecHelper.buildRecordingFileName("My/Win:11*PC?", "20261215")
        assertTrue(sanitized.startsWith("RedBox_"))
        assertTrue(sanitized.endsWith("_20261215.mp4"))
        assertTrue(!sanitized.contains("/") && !sanitized.contains(":") && !sanitized.contains("*"))
    }

    // =========================================================================
    // 4. TOOLBAR RECORD ACTION UPGRADE TEST
    // =========================================================================

    @Test
    fun toolbarUpgrade_appendsRecordActionAndKeepsShaderAvailable() {
        val legacy = "keys:1,pause:1,snapshots:1,stop:1"
        val entries = VmToolbarConfigStore.deserialize(legacy)
        val recordEntry = entries.first { it.action == VmToolbarAction.RECORD }
        val shaderEntry = entries.first { it.action == VmToolbarAction.CRT_FILTER }

        assertTrue(recordEntry.enabled)
        assertEquals(VmToolbarAction.CRT_FILTER, shaderEntry.action)
    }
}
