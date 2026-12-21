package com.rimvydop.redboxpcemulator

import android.view.MotionEvent
import com.rimvydop.redboxpcemulator.download.DownloadChunkPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for RedBox v2.0 Final Pack:
 * 1. Turbo Multi-Connection Download Manager chunk planning & formatting.
 * 2. OTG + Physical Mouse sub-pixel relative accumulation, DPI scaling,
 *    simultaneous multi-button bitmask tracking, and right/middle-click mapping.
 * 3. Live audio volume/mute gain & IPC message ID integrity.
 */
class RedBoxV200FinalUnitTest {

    @Test
    fun chunkPlannerCoversEveryByteWithoutGapsOrOverlaps() {
        val total = 10_000_003L // prime-ish size (~9.5 MB)
        val ranges = DownloadChunkPlanner.planByteRanges(
            totalBytes = total,
            desiredConnections = 4,
            supportsRanges = true
        )

        assertEquals(4, ranges.size)
        assertEquals(0L, ranges.first().first)
        assertEquals(total - 1L, ranges.last().last)

        var expectedStart = 0L
        var sumBytes = 0L
        for (r in ranges) {
            assertEquals(expectedStart, r.first)
            assertTrue(r.last >= r.first)
            sumBytes += (r.last - r.first + 1L)
            expectedStart = r.last + 1L
        }
        assertEquals(total, sumBytes)
    }

    @Test
    fun chunkPlannerFallsBackToSingleStreamWhenSmallOrRangesUnsupported() {
        val smallRanges = DownloadChunkPlanner.planByteRanges(
            totalBytes = 512 * 1024L,
            desiredConnections = 4,
            supportsRanges = true
        )
        assertEquals(1, smallRanges.size)
        assertEquals(0L..524287L, smallRanges[0])

        val noRangeSupport = DownloadChunkPlanner.planByteRanges(
            totalBytes = 100L * 1024L * 1024L,
            desiredConnections = 6,
            supportsRanges = false
        )
        assertEquals(1, noRangeSupport.size)
        assertEquals(0L..(100L * 1024L * 1024L - 1L), noRangeSupport[0])
    }

    @Test
    fun downloadFormattingAndSafeFilenameSanitizationWork() {
        assertEquals("14.5 MB/s", DownloadChunkPlanner.formatSpeed((14.5 * 1024 * 1024).toLong()))
        assertEquals("1m 05s", DownloadChunkPlanner.formatEta(65L))
        assertEquals("2.00 GB", DownloadChunkPlanner.formatSize(2L * 1024L * 1024L * 1024L))

        val safeName = DownloadChunkPlanner.deriveSafeFileNameFromUrl(
            "https://example.org/files/../../virtio-win-0.1.266.iso?token=secret"
        )
        assertEquals("virtio-win-0.1.266.iso", safeName)
        assertFalse(safeName.contains(".."))
        assertFalse(safeName.contains("/"))
    }

    @Test
    fun separateTouchAndPhysicalMouseSensitivityAndDpiScaling() {
        val lowDpi = RedBoxInputSettings(
            touchSensitivity = 2.0f,
            physicalMouseSensitivity = 1.0f,
            physicalMouseDpi = 400
        )
        val highDpi = RedBoxInputSettings(
            touchSensitivity = 0.5f,
            physicalMouseSensitivity = 1.5f,
            physicalMouseDpi = 1600
        )

        // 400 DPI / 800 baseline = 0.5x physical scale, completely unaffected by touchSensitivity=2.0
        assertEquals(0.5f, lowDpi.effectivePhysicalMouseScale, 0.001f)
        assertEquals(2.0f, lowDpi.touchSensitivity, 0.001f)

        // 1.5 * (1600 / 800) = 3.0x physical scale, independent of touchSensitivity=0.5
        assertEquals(3.0f, highDpi.effectivePhysicalMouseScale, 0.001f)
        assertEquals(0.5f, highDpi.touchSensitivity, 0.001f)
    }

    @Test
    fun subPixelDeltaAccumulatorPreservesSlowFpsMicroMovements() {
        val acc = SubPixelDeltaAccumulator()
        var totalX = 0
        var totalY = 0
        // 10 tiny movements of (0.4, -0.4) at 0.5x DPI scale = 0.2 px per tick -> total (2, -2)
        repeat(10) {
            val (dx, dy) = acc.accumulate(0.4f, -0.4f, 0.5f)
            totalX += dx
            totalY += dy
        }
        assertEquals(2, totalX)
        assertEquals(-2, totalY)
    }

    @Test
    fun mouseBitmaskTrackerHandlesSimultaneousRightLeftMiddleAndSideButtons() {
        val tracker = MouseButtonBitmaskTracker()

        // Press Right-Click (ADS)
        val adsDown = tracker.update(
            buttonState = MouseButtonBitmaskTracker.BIT_SECONDARY,
            actionMasked = MotionEvent.ACTION_BUTTON_PRESS,
            actionButton = MouseButtonBitmaskTracker.BIT_SECONDARY
        )
        assertEquals(listOf(QemuMouseButton.RIGHT to true), adsDown)

        // While still holding Right-Click, press Left-Click (Fire!)
        val fireDown = tracker.update(
            buttonState = MouseButtonBitmaskTracker.BIT_SECONDARY or MouseButtonBitmaskTracker.BIT_PRIMARY,
            actionMasked = MotionEvent.ACTION_BUTTON_PRESS,
            actionButton = MouseButtonBitmaskTracker.BIT_PRIMARY
        )
        assertEquals(listOf(QemuMouseButton.LEFT to true), fireDown)

        // Press Middle-Click simultaneously
        val midDown = tracker.update(
            buttonState = MouseButtonBitmaskTracker.BIT_SECONDARY or
                MouseButtonBitmaskTracker.BIT_PRIMARY or
                MouseButtonBitmaskTracker.BIT_TERTIARY,
            actionMasked = MotionEvent.ACTION_BUTTON_PRESS,
            actionButton = MouseButtonBitmaskTracker.BIT_TERTIARY
        )
        assertEquals(listOf(QemuMouseButton.MIDDLE to true), midDown)

        // Release all cleanly on capture loss -> all 3 released with zero stuck buttons
        val released = tracker.releaseAll()
        assertEquals(3, released.size)
        assertTrue(released.contains(QemuMouseButton.LEFT to false))
        assertTrue(released.contains(QemuMouseButton.RIGHT to false))
        assertTrue(released.contains(QemuMouseButton.MIDDLE to false))
        assertEquals(0, tracker.currentMask())
    }

    @Test
    fun rightClickAndMiddleClickMappingsResolveAccurately() {
        // Swapped left/right
        assertEquals(
            listOf(MappedMouseAction.Button(QemuMouseButton.LEFT, true)),
            MouseButtonBitmaskTracker.mapRawButtonAction(
                rawQemuButton = QemuMouseButton.RIGHT,
                down = true,
                rightMapping = MouseRightClickMapping.SWAP_LEFT_RIGHT,
                middleMapping = MouseMiddleClickMapping.MIDDLE_CLICK
            )
        )

        // Middle click mapped to Toggle Cursor Lock
        assertEquals(
            listOf(MappedMouseAction.ToggleCursorLock),
            MouseButtonBitmaskTracker.mapRawButtonAction(
                rawQemuButton = QemuMouseButton.MIDDLE,
                down = true,
                rightMapping = MouseRightClickMapping.RIGHT_CLICK,
                middleMapping = MouseMiddleClickMapping.TOGGLE_CURSOR_LOCK
            )
        )

        // Middle click release in Toggle Cursor Lock emits nothing
        assertTrue(
            MouseButtonBitmaskTracker.mapRawButtonAction(
                rawQemuButton = QemuMouseButton.MIDDLE,
                down = false,
                rightMapping = MouseRightClickMapping.RIGHT_CLICK,
                middleMapping = MouseMiddleClickMapping.TOGGLE_CURSOR_LOCK
            ).isEmpty()
        )

        // Scroll ticks with and without inversion
        assertEquals(2, MouseButtonBitmaskTracker.computeScrollTicks(2.0f, inverted = false))
        assertEquals(-2, MouseButtonBitmaskTracker.computeScrollTicks(2.0f, inverted = true))
        assertEquals(0, MouseButtonBitmaskTracker.computeScrollTicks(0f, inverted = false))
    }

    @Test
    fun audioGainAndIpcMessageIdsAreCleanAndUnique() {
        val muted = RedBoxInputSettings(audioVolume = 0.8f, audioMuted = true)
        val active = RedBoxInputSettings(audioVolume = 0.75f, audioMuted = false)
        assertEquals(0f, muted.effectiveAudioGain, 0.0001f)
        assertEquals(0.75f, active.effectiveAudioGain, 0.0001f)

        val ids = setOf(
            QemuIpc.MSG_START_VM,
            QemuIpc.MSG_STOP_VM,
            QemuIpc.MSG_SET_SURFACE,
            QemuIpc.MSG_CLEAR_SURFACE,
            QemuIpc.MSG_MOUSE_MOVE,
            QemuIpc.MSG_MOUSE_BUTTON,
            QemuIpc.MSG_KEYBOARD_KEY,
            QemuIpc.MSG_MOUSE_ABS,
            QemuIpc.MSG_SET_RGE_FPS,
            QemuIpc.MSG_SET_RGE_SHADER,
            QemuIpc.MSG_SET_RGE_GPU_MODE,
            QemuIpc.MSG_SET_AUDIO_VOLUME
        )
        assertEquals(12, ids.size)
    }
}
