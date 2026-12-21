package com.rimvydop.redboxpcemulator

import android.content.Context
import android.view.InputDevice
import android.view.MotionEvent
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * QEMU InputButton enum values (matches qapi/ui.json & redbox_qemu_executor.cpp).
 */
object QemuMouseButton {
    const val LEFT = 0
    const val MIDDLE = 1
    const val RIGHT = 2
    const val WHEEL_UP = 3
    const val WHEEL_DOWN = 4
    const val SIDE_BACK = 5
    const val EXTRA_FORWARD = 6
    const val WHEEL_LEFT = 7
    const val WHEEL_RIGHT = 8
}

enum class MouseRightClickMapping(val label: String, val description: String) {
    RIGHT_CLICK("Standard Right Click", "Normal PC right-click (menus & game ADS)"),
    SWAP_LEFT_RIGHT("Swap Left / Right", "Left-handed physical mouse layout")
}

enum class MouseMiddleClickMapping(val label: String, val description: String) {
    MIDDLE_CLICK("Standard Middle Click", "Normal PC scroll-wheel click (tabs & 3D orbit)"),
    DOUBLE_LEFT_CLICK("Double Left Click", "Middle click sends a quick double left-click"),
    RIGHT_CLICK("Secondary Right Click", "Middle click acts as an extra right-click"),
    TOGGLE_CURSOR_LOCK("Toggle Cursor Lock", "Middle click locks/unlocks fullscreen game mouse")
}

/**
 * Persisted RedBox v2.0 input & audio settings with completely separate
 * touchscreen/trackpad sensitivity vs physical OTG/Bluetooth mouse sensitivity & DPI scaling.
 */
data class RedBoxInputSettings(
    val touchSensitivity: Float = 1.0f,
    val physicalMouseSensitivity: Float = 1.0f,
    val physicalMouseDpi: Int = 800,
    val relativeMouseMode: Boolean = false,
    val rightClickMapping: MouseRightClickMapping = MouseRightClickMapping.RIGHT_CLICK,
    val middleClickMapping: MouseMiddleClickMapping = MouseMiddleClickMapping.MIDDLE_CLICK,
    val invertScrollWheel: Boolean = false,
    val volumeKeysAsMouseButtons: Boolean = true,
    val audioVolume: Float = 1.0f,
    val audioMuted: Boolean = false
) {
    /**
     * Effective physical OTG mouse multiplier combining user sensitivity slider and DPI scaling
     * normalized around 800 DPI = 1.0x.
     */
    val effectivePhysicalMouseScale: Float
        get() = (physicalMouseSensitivity * (physicalMouseDpi.toFloat() / 800f)).coerceIn(0.10f, 8.0f)

    val effectiveAudioGain: Float
        get() = if (audioMuted) 0f else audioVolume.coerceIn(0f, 1f)

    companion object {
        val DPI_PRESETS = listOf(400, 800, 1200, 1600, 2400, 3200)
    }
}

object RedBoxInputSettingsStore {
    private const val PREFS_NAME = "redbox_input_settings_v2"
    private const val KEY_TOUCH_SENS = "touch_sensitivity"
    private const val KEY_MOUSE_SENS = "physical_mouse_sensitivity"
    private const val KEY_MOUSE_DPI = "physical_mouse_dpi"
    private const val KEY_RELATIVE_MODE = "relative_mouse_mode"
    private const val KEY_RIGHT_MAP = "right_click_mapping"
    private const val KEY_MIDDLE_MAP = "middle_click_mapping"
    private const val KEY_INVERT_SCROLL = "invert_scroll_wheel"
    private const val KEY_VOL_AS_MOUSE = "volume_keys_as_mouse"
    private const val KEY_AUDIO_VOLUME = "audio_volume"
    private const val KEY_AUDIO_MUTED = "audio_muted"

    fun load(context: Context): RedBoxInputSettings {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rightMap = runCatching {
            MouseRightClickMapping.valueOf(
                prefs.getString(KEY_RIGHT_MAP, MouseRightClickMapping.RIGHT_CLICK.name)
                    ?: MouseRightClickMapping.RIGHT_CLICK.name
            )
        }.getOrDefault(MouseRightClickMapping.RIGHT_CLICK)

        val middleMap = runCatching {
            MouseMiddleClickMapping.valueOf(
                prefs.getString(KEY_MIDDLE_MAP, MouseMiddleClickMapping.MIDDLE_CLICK.name)
                    ?: MouseMiddleClickMapping.MIDDLE_CLICK.name
            )
        }.getOrDefault(MouseMiddleClickMapping.MIDDLE_CLICK)

        return RedBoxInputSettings(
            touchSensitivity = prefs.getFloat(KEY_TOUCH_SENS, 1.0f).coerceIn(0.4f, 2.5f),
            physicalMouseSensitivity = prefs.getFloat(KEY_MOUSE_SENS, 1.0f).coerceIn(0.25f, 2.5f),
            physicalMouseDpi = prefs.getInt(KEY_MOUSE_DPI, 800).coerceIn(200, 6400),
            relativeMouseMode = prefs.getBoolean(KEY_RELATIVE_MODE, false),
            rightClickMapping = rightMap,
            middleClickMapping = middleMap,
            invertScrollWheel = prefs.getBoolean(KEY_INVERT_SCROLL, false),
            volumeKeysAsMouseButtons = prefs.getBoolean(KEY_VOL_AS_MOUSE, true),
            audioVolume = prefs.getFloat(KEY_AUDIO_VOLUME, 1.0f).coerceIn(0f, 1f),
            audioMuted = prefs.getBoolean(KEY_AUDIO_MUTED, false)
        )
    }

    fun save(context: Context, settings: RedBoxInputSettings) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_TOUCH_SENS, settings.touchSensitivity.coerceIn(0.4f, 2.5f))
            .putFloat(KEY_MOUSE_SENS, settings.physicalMouseSensitivity.coerceIn(0.25f, 2.5f))
            .putInt(KEY_MOUSE_DPI, settings.physicalMouseDpi.coerceIn(200, 6400))
            .putBoolean(KEY_RELATIVE_MODE, settings.relativeMouseMode)
            .putString(KEY_RIGHT_MAP, settings.rightClickMapping.name)
            .putString(KEY_MIDDLE_MAP, settings.middleClickMapping.name)
            .putBoolean(KEY_INVERT_SCROLL, settings.invertScrollWheel)
            .putBoolean(KEY_VOL_AS_MOUSE, settings.volumeKeysAsMouseButtons)
            .putFloat(KEY_AUDIO_VOLUME, settings.audioVolume.coerceIn(0f, 1f))
            .putBoolean(KEY_AUDIO_MUTED, settings.audioMuted)
            .apply()
    }
}

/**
 * Fractional sub-pixel mouse delta accumulator.
 *
 * Prevents slow physical mouse movements and low DPI scaling (e.g. 400 DPI / 0.5x)
 * from being truncated to 0 every frame, giving crisp 1:1 FPS aiming and micro-precision.
 */
class SubPixelDeltaAccumulator {
    private var remX: Float = 0f
    private var remY: Float = 0f

    fun accumulate(rawDx: Float, rawDy: Float, scale: Float): Pair<Int, Int> {
        val safeScale = scale.coerceIn(0.05f, 10.0f)
        remX += rawDx * safeScale
        remY += rawDy * safeScale

        val outX = remX.toInt().coerceIn(-512, 512)
        val outY = remY.toInt().coerceIn(-512, 512)

        remX -= outX
        remY -= outY

        return outX to outY
    }

    fun reset() {
        remX = 0f
        remY = 0f
    }
}

sealed class MappedMouseAction {
    data class Button(val qemuButton: Int, val down: Boolean) : MappedMouseAction()
    data object DoubleLeftClick : MappedMouseAction()
    data object ToggleCursorLock : MappedMouseAction()
}

/**
 * Stateful Android physical mouse button bitmask tracker.
 *
 * Properly tracks simultaneous multi-button holds (e.g. Right-click ADS + Left-click fire
 * in fullscreen FPS games, Middle-click drag in 3D apps, and Side Back/Forward buttons)
 * across all Android 8-16 OEMs regardless of whether events arrive via `buttonState` or
 * `actionButton`.
 */
class MouseButtonBitmaskTracker {
    companion object {
        const val BIT_PRIMARY = MotionEvent.BUTTON_PRIMARY           // 1
        const val BIT_SECONDARY = MotionEvent.BUTTON_SECONDARY       // 2
        const val BIT_TERTIARY = MotionEvent.BUTTON_TERTIARY         // 4
        const val BIT_BACK = MotionEvent.BUTTON_BACK                 // 8
        const val BIT_FORWARD = MotionEvent.BUTTON_FORWARD           // 16
        const val BIT_STYLUS_PRIMARY = MotionEvent.BUTTON_STYLUS_PRIMARY     // 32
        const val BIT_STYLUS_SECONDARY = MotionEvent.BUTTON_STYLUS_SECONDARY // 64

        const val SUPPORTED_MASK =
            BIT_PRIMARY or BIT_SECONDARY or BIT_TERTIARY or BIT_BACK or BIT_FORWARD or
                BIT_STYLUS_PRIMARY or BIT_STYLUS_SECONDARY

        fun androidBitToRawQemuButton(bit: Int): Int? = when (bit) {
            BIT_PRIMARY -> QemuMouseButton.LEFT
            BIT_SECONDARY, BIT_STYLUS_PRIMARY -> QemuMouseButton.RIGHT
            BIT_TERTIARY, BIT_STYLUS_SECONDARY -> QemuMouseButton.MIDDLE
            BIT_BACK -> QemuMouseButton.SIDE_BACK
            BIT_FORWARD -> QemuMouseButton.EXTRA_FORWARD
            else -> null
        }

        fun mapRawButtonAction(
            rawQemuButton: Int,
            down: Boolean,
            rightMapping: MouseRightClickMapping,
            middleMapping: MouseMiddleClickMapping
        ): List<MappedMouseAction> {
            return when (rawQemuButton) {
                QemuMouseButton.LEFT -> {
                    val target = if (rightMapping == MouseRightClickMapping.SWAP_LEFT_RIGHT) {
                        QemuMouseButton.RIGHT
                    } else {
                        QemuMouseButton.LEFT
                    }
                    listOf(MappedMouseAction.Button(target, down))
                }
                QemuMouseButton.RIGHT -> {
                    val target = if (rightMapping == MouseRightClickMapping.SWAP_LEFT_RIGHT) {
                        QemuMouseButton.LEFT
                    } else {
                        QemuMouseButton.RIGHT
                    }
                    listOf(MappedMouseAction.Button(target, down))
                }
                QemuMouseButton.MIDDLE -> when (middleMapping) {
                    MouseMiddleClickMapping.MIDDLE_CLICK ->
                        listOf(MappedMouseAction.Button(QemuMouseButton.MIDDLE, down))
                    MouseMiddleClickMapping.RIGHT_CLICK ->
                        listOf(MappedMouseAction.Button(QemuMouseButton.RIGHT, down))
                    MouseMiddleClickMapping.DOUBLE_LEFT_CLICK ->
                        if (down) listOf(MappedMouseAction.DoubleLeftClick) else emptyList()
                    MouseMiddleClickMapping.TOGGLE_CURSOR_LOCK ->
                        if (down) listOf(MappedMouseAction.ToggleCursorLock) else emptyList()
                }
                else -> listOf(MappedMouseAction.Button(rawQemuButton, down))
            }
        }

        fun computeScrollTicks(axisValue: Float, inverted: Boolean): Int {
            if (axisValue == 0f) return 0
            val signed = if (inverted) -axisValue else axisValue
            val mag = abs(signed).roundToInt().coerceIn(1, 5)
            return if (signed > 0f) mag else -mag
        }
    }

    private var activeMask: Int = 0

    fun currentMask(): Int = activeMask

    /**
     * Reconciles Android's latest [buttonState] (and optional [actionButton] / [actionMasked])
     * into exact per-button `(rawQemuButton, down)` transitions with zero missed or duplicate events.
     */
    fun update(
        buttonState: Int,
        actionMasked: Int,
        actionButton: Int = 0
    ): List<Pair<Int, Boolean>> {
        var effectiveMask = buttonState and SUPPORTED_MASK

        // Some OEMs / captured pointer paths fire ACTION_BUTTON_PRESS / RELEASE with actionButton
        // before or without updating buttonState consistently; merge actionButton cleanly.
        if (actionButton != 0) {
            val btnBit = actionButton and SUPPORTED_MASK
            when (actionMasked) {
                MotionEvent.ACTION_BUTTON_PRESS -> effectiveMask = effectiveMask or btnBit
                MotionEvent.ACTION_BUTTON_RELEASE -> effectiveMask = effectiveMask and btnBit.inv()
            }
        }

        // Legacy single-button fallback when ACTION_DOWN arrives with buttonState == 0
        if (actionMasked == MotionEvent.ACTION_DOWN && effectiveMask == 0) {
            effectiveMask = BIT_PRIMARY
        } else if ((actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_CANCEL) &&
            buttonState == 0 && actionButton == 0
        ) {
            effectiveMask = 0
        }

        val changed = activeMask xor effectiveMask
        if (changed == 0) return emptyList()

        val transitions = ArrayList<Pair<Int, Boolean>>(4)
        val orderedBits = intArrayOf(
            BIT_PRIMARY,
            BIT_SECONDARY,
            BIT_TERTIARY,
            BIT_BACK,
            BIT_FORWARD,
            BIT_STYLUS_PRIMARY,
            BIT_STYLUS_SECONDARY
        )
        for (bit in orderedBits) {
            if ((changed and bit) != 0) {
                val isDown = (effectiveMask and bit) != 0
                androidBitToRawQemuButton(bit)?.let { qemuBtn ->
                    transitions.add(qemuBtn to isDown)
                }
            }
        }
        activeMask = effectiveMask
        return transitions
    }

    /**
     * Releases all currently pressed buttons (called when pointer capture is lost or VM stops).
     */
    fun releaseAll(): List<Pair<Int, Boolean>> {
        if (activeMask == 0) return emptyList()
        return update(
            buttonState = 0,
            actionMasked = MotionEvent.ACTION_CANCEL,
            actionButton = 0
        )
    }
}

object PhysicalInputHelper {
    fun isPhysicalMouseEvent(event: MotionEvent): Boolean {
        if (event.isFromSource(InputDevice.SOURCE_MOUSE) ||
            event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE)
        ) {
            return true
        }
        return event.pointerCount > 0 && event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE
    }

    fun hasConnectedPhysicalMouse(): Boolean {
        return try {
            InputDevice.getDeviceIds().any { id ->
                val dev = InputDevice.getDevice(id) ?: return@any false
                !dev.isVirtual && (
                    (dev.sources and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE ||
                        (dev.sources and InputDevice.SOURCE_MOUSE_RELATIVE) == InputDevice.SOURCE_MOUSE_RELATIVE
                    )
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun hasConnectedPhysicalKeyboard(): Boolean {
        return try {
            InputDevice.getDeviceIds().any { id ->
                val dev = InputDevice.getDevice(id) ?: return@any false
                !dev.isVirtual && dev.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
            }
        } catch (_: Throwable) {
            false
        }
    }
}
