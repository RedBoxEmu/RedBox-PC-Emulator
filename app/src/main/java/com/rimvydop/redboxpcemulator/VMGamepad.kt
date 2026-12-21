package com.rimvydop.redboxpcemulator

import android.content.Context
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.rimvydop.redboxpcemulator.ui.theme.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

// ============================================================================
// 1. ON-SCREEN GAMEPAD + VISUAL LAYOUT & KEYBINDING EDITOR (v2.0.0)
// ============================================================================

data class RedBoxGamepadKeyBinding(
    val keyCode: Int,
    val label: String
)

data class RedBoxGamepadProfile(
    val presetName: String = "Classic PC",
    val dpadUsesWasd: Boolean = false,
    val keyA: Int = KeyEvent.KEYCODE_ENTER,
    val keyB: Int = KeyEvent.KEYCODE_SPACE,
    val keyX: Int = KeyEvent.KEYCODE_ESCAPE,
    val keyY: Int = KeyEvent.KEYCODE_TAB,
    val keyL1: Int = KeyEvent.KEYCODE_CTRL_LEFT,
    val keyR1: Int = KeyEvent.KEYCODE_SHIFT_LEFT,
    val scale: Float = 1.0f,
    val opacity: Float = 0.90f,
    val dpadOffsetX: Int = 0,
    val dpadOffsetY: Int = 0,
    val buttonsOffsetX: Int = 0,
    val buttonsOffsetY: Int = 0
)

object RedBoxGamepadConfigStore {
    private const val PREFS_NAME = "redbox_gamepad_editor_v2"
    private const val KEY_PROFILE = "profile_v2"

    val remappableKeys: List<RedBoxGamepadKeyBinding> = listOf(
        RedBoxGamepadKeyBinding(KeyEvent.KEYCODE_ENTER, "Enter"),
        RedBoxGamepadKeyBinding(KeyEvent.KEYCODE_SPACE, "Space"),
        RedBoxGamepadKeyBinding(KeyEvent.KEYCODE_ESCAPE, "Esc"),
        RedBoxGamepadKeyBinding(KeyEvent.KEYCODE_TAB, "Tab"),
        RedBoxGamepadKeyBinding(KeyEvent.KEYCODE_CTRL_LEFT, "Ctrl"),
        RedBoxGamepadKeyBinding(KeyEvent.KEYCODE_SHIFT_LEFT, "Shift"),
        RedBoxGamepadKeyBinding(KeyEvent.KEYCODE_ALT_LEFT, "Alt"),
        RedBoxGamepadKeyBinding(KeyEvent.KEYCODE_E, "E"),
        RedBoxGamepadKeyBinding(KeyEvent.KEYCODE_F, "F"),
        RedBoxGamepadKeyBinding(KeyEvent.KEYCODE_R, "R"),
        RedBoxGamepadKeyBinding(KeyEvent.KEYCODE_Q, "Q"),
        RedBoxGamepadKeyBinding(KeyEvent.KEYCODE_1, "1"),
        RedBoxGamepadKeyBinding(KeyEvent.KEYCODE_2, "2"),
        RedBoxGamepadKeyBinding(KeyEvent.KEYCODE_3, "3")
    )

    fun labelForKeyCode(keyCode: Int): String =
        remappableKeys.firstOrNull { it.keyCode == keyCode }?.label ?: "Key"

    fun nextRemappedKey(currentKeyCode: Int): Int {
        val idx = remappableKeys.indexOfFirst { it.keyCode == currentKeyCode }
        return remappableKeys[(idx + 1) % remappableKeys.size].keyCode
    }

    fun presetClassicPc(): RedBoxGamepadProfile = RedBoxGamepadProfile(
        presetName = "Classic PC",
        dpadUsesWasd = false,
        keyA = KeyEvent.KEYCODE_ENTER,
        keyB = KeyEvent.KEYCODE_SPACE,
        keyX = KeyEvent.KEYCODE_ESCAPE,
        keyY = KeyEvent.KEYCODE_TAB,
        keyL1 = KeyEvent.KEYCODE_CTRL_LEFT,
        keyR1 = KeyEvent.KEYCODE_SHIFT_LEFT
    )

    fun presetFpsWasd(): RedBoxGamepadProfile = RedBoxGamepadProfile(
        presetName = "FPS / WASD",
        dpadUsesWasd = true,
        keyA = KeyEvent.KEYCODE_SPACE,
        keyB = KeyEvent.KEYCODE_CTRL_LEFT,
        keyX = KeyEvent.KEYCODE_E,
        keyY = KeyEvent.KEYCODE_R,
        keyL1 = KeyEvent.KEYCODE_SHIFT_LEFT,
        keyR1 = KeyEvent.KEYCODE_TAB
    )

    fun presetRetroDos(): RedBoxGamepadProfile = RedBoxGamepadProfile(
        presetName = "Retro DOS",
        dpadUsesWasd = false,
        keyA = KeyEvent.KEYCODE_CTRL_LEFT,
        keyB = KeyEvent.KEYCODE_ALT_LEFT,
        keyX = KeyEvent.KEYCODE_SPACE,
        keyY = KeyEvent.KEYCODE_ESCAPE,
        keyL1 = KeyEvent.KEYCODE_ENTER,
        keyR1 = KeyEvent.KEYCODE_SHIFT_LEFT
    )

    fun serialize(p: RedBoxGamepadProfile): String = listOf(
        p.presetName.replace("|", "_"),
        if (p.dpadUsesWasd) "1" else "0",
        p.keyA.toString(),
        p.keyB.toString(),
        p.keyX.toString(),
        p.keyY.toString(),
        p.keyL1.toString(),
        p.keyR1.toString(),
        String.format(Locale.US, "%.2f", p.scale.coerceIn(0.75f, 1.35f)),
        String.format(Locale.US, "%.2f", p.opacity.coerceIn(0.35f, 1.0f)),
        p.dpadOffsetX.toString(),
        p.dpadOffsetY.toString(),
        p.buttonsOffsetX.toString(),
        p.buttonsOffsetY.toString()
    ).joinToString("|")

    fun deserialize(raw: String?): RedBoxGamepadProfile {
        if (raw.isNullOrBlank()) return presetClassicPc()
        val parts = raw.split("|")
        if (parts.size < 14) return presetClassicPc()
        return RedBoxGamepadProfile(
            presetName = parts[0].ifBlank { "Custom" },
            dpadUsesWasd = parts[1] == "1",
            keyA = parts[2].toIntOrNull() ?: KeyEvent.KEYCODE_ENTER,
            keyB = parts[3].toIntOrNull() ?: KeyEvent.KEYCODE_SPACE,
            keyX = parts[4].toIntOrNull() ?: KeyEvent.KEYCODE_ESCAPE,
            keyY = parts[5].toIntOrNull() ?: KeyEvent.KEYCODE_TAB,
            keyL1 = parts[6].toIntOrNull() ?: KeyEvent.KEYCODE_CTRL_LEFT,
            keyR1 = parts[7].toIntOrNull() ?: KeyEvent.KEYCODE_SHIFT_LEFT,
            scale = (parts[8].toFloatOrNull() ?: 1.0f).coerceIn(0.75f, 1.35f),
            opacity = (parts[9].toFloatOrNull() ?: 0.90f).coerceIn(0.35f, 1.0f),
            dpadOffsetX = (parts[10].toIntOrNull() ?: 0).coerceIn(-300, 300),
            dpadOffsetY = (parts[11].toIntOrNull() ?: 0).coerceIn(-300, 300),
            buttonsOffsetX = (parts[12].toIntOrNull() ?: 0).coerceIn(-300, 300),
            buttonsOffsetY = (parts[13].toIntOrNull() ?: 0).coerceIn(-300, 300)
        )
    }

    fun load(context: Context): RedBoxGamepadProfile {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PROFILE, null)
        return deserialize(raw)
    }

    fun save(context: Context, profile: RedBoxGamepadProfile) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PROFILE, serialize(profile))
            .apply()
    }
}

@Composable
fun RedBoxOnScreenGamepad(
    modifier: Modifier = Modifier,
    onKey: (keyCode: Int, down: Boolean) -> Unit
) {
    val context = LocalContext.current
    var profile by remember { mutableStateOf(RedBoxGamepadConfigStore.load(context)) }
    var editMode by remember { mutableStateOf(false) }

    fun updateProfile(updated: RedBoxGamepadProfile) {
        profile = updated
        RedBoxGamepadConfigStore.save(context, updated)
    }

    val clusterSize = (170f * profile.scale).dp
    val btnSize = (54f * profile.scale).dp

    val upKey = if (profile.dpadUsesWasd) KeyEvent.KEYCODE_W else KeyEvent.KEYCODE_DPAD_UP
    val downKey = if (profile.dpadUsesWasd) KeyEvent.KEYCODE_S else KeyEvent.KEYCODE_DPAD_DOWN
    val leftKey = if (profile.dpadUsesWasd) KeyEvent.KEYCODE_A else KeyEvent.KEYCODE_DPAD_LEFT
    val rightKey = if (profile.dpadUsesWasd) KeyEvent.KEYCODE_D else KeyEvent.KEYCODE_DPAD_RIGHT

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(start = 16.dp, end = 16.dp, top = 60.dp, bottom = 20.dp)
    ) {
        // Top Quick Modifier Strip + Visual Editor Toggle
        Column(
            modifier = Modifier.align(Alignment.TopCenter),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xD90D1017))
                    .border(1.dp, if (editMode) RedBoxCyan else Color(0x33FFFFFF), RoundedCornerShape(18.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                QuickKeyButton(
                    label = "L1:${RedBoxGamepadConfigStore.labelForKeyCode(profile.keyL1)}",
                    keyCode = profile.keyL1,
                    onKey = { k, d ->
                        if (editMode) {
                            if (d) updateProfile(profile.copy(keyL1 = RedBoxGamepadConfigStore.nextRemappedKey(profile.keyL1), presetName = "Custom"))
                        } else onKey(k, d)
                    }
                )
                QuickKeyButton(
                    label = "R1:${RedBoxGamepadConfigStore.labelForKeyCode(profile.keyR1)}",
                    keyCode = profile.keyR1,
                    onKey = { k, d ->
                        if (editMode) {
                            if (d) updateProfile(profile.copy(keyR1 = RedBoxGamepadConfigStore.nextRemappedKey(profile.keyR1), presetName = "Custom"))
                        } else onKey(k, d)
                    }
                )
                QuickKeyButton(label = "F1", keyCode = KeyEvent.KEYCODE_F1, onKey = onKey, accent = RedBoxCyan)
                QuickKeyButton(label = "F5", keyCode = KeyEvent.KEYCODE_F5, onKey = onKey, accent = RedBoxStatusOnline)
                QuickKeyButton(label = "F12", keyCode = KeyEvent.KEYCODE_F12, onKey = onKey, accent = RedBoxAmber)
                Surface(
                    modifier = Modifier.clickable { editMode = !editMode },
                    shape = RoundedCornerShape(10.dp),
                    color = if (editMode) RedBoxCyan else Color(0xFF1F2737),
                    border = BorderStroke(1.dp, if (editMode) RedBoxCyan else Color(0x33FFFFFF))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "Edit Gamepad",
                            tint = if (editMode) Color.Black else Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (editMode) "Done" else "Edit",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            color = if (editMode) Color.Black else Color.White
                        )
                    }
                }
            }

            if (editMode) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xEE101622),
                    border = BorderStroke(1.dp, RedBoxCyan.copy(alpha = 0.6f))
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 360.dp)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Visual Gamepad Editor · Drag pads · Tap A/B/X/Y/L1/R1 to remap",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = RedBoxCyan
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            listOf(
                                "Classic PC" to RedBoxGamepadConfigStore.presetClassicPc(),
                                "FPS / WASD" to RedBoxGamepadConfigStore.presetFpsWasd(),
                                "Retro DOS" to RedBoxGamepadConfigStore.presetRetroDos()
                            ).forEach { (title, preset) ->
                                val active = profile.presetName == title
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable {
                                            updateProfile(
                                                preset.copy(
                                                    scale = profile.scale,
                                                    opacity = profile.opacity
                                                )
                                            )
                                        },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (active) RedBoxCrimson else Color(0xFF1C2332),
                                    border = BorderStroke(1.dp, if (active) RedBoxCrimson else Color(0x28FFFFFF))
                                ) {
                                    Box(Modifier.padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                                        Text(title, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                    }
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Size ${(profile.scale * 100).roundToInt()}%", fontSize = 10.sp, color = Color.White, modifier = Modifier.width(62.dp))
                            Slider(
                                value = profile.scale,
                                onValueChange = { updateProfile(profile.copy(scale = it)) },
                                valueRange = 0.75f..1.30f,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Alpha ${(profile.opacity * 100).roundToInt()}%", fontSize = 10.sp, color = Color.White, modifier = Modifier.width(62.dp))
                            Slider(
                                value = profile.opacity,
                                onValueChange = { updateProfile(profile.copy(opacity = it)) },
                                valueRange = 0.35f..1.0f,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { updateProfile(RedBoxGamepadConfigStore.presetClassicPc()) }) {
                                Text("Reset", fontSize = 10.sp, color = RedBoxAmber)
                            }
                        }
                    }
                }
            }
        }

        // Left Side: D-Pad / WASD Cluster (draggable in Edit Mode)
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset { IntOffset(profile.dpadOffsetX, profile.dpadOffsetY) }
                .size(clusterSize)
                .alpha(profile.opacity)
                .then(
                    if (editMode) {
                        Modifier
                            .border(1.5.dp, RedBoxCyan, RoundedCornerShape(22.dp))
                            .pointerInput(Unit) {
                                detectDragGestures { change, drag ->
                                    change.consume()
                                    updateProfile(
                                        profile.copy(
                                            dpadOffsetX = (profile.dpadOffsetX + drag.x.roundToInt()).coerceIn(-250, 250),
                                            dpadOffsetY = (profile.dpadOffsetY + drag.y.roundToInt()).coerceIn(-250, 250)
                                        )
                                    )
                                }
                            }
                    } else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            GamepadDPadButton(
                modifier = Modifier.align(Alignment.TopCenter).size(btnSize),
                symbol = if (profile.dpadUsesWasd) "W" else "▲",
                keyCode = upKey,
                onKey = { k, d -> if (!editMode) onKey(k, d) }
            )
            GamepadDPadButton(
                modifier = Modifier.align(Alignment.BottomCenter).size(btnSize),
                symbol = if (profile.dpadUsesWasd) "S" else "▼",
                keyCode = downKey,
                onKey = { k, d -> if (!editMode) onKey(k, d) }
            )
            GamepadDPadButton(
                modifier = Modifier.align(Alignment.CenterStart).size(btnSize),
                symbol = if (profile.dpadUsesWasd) "A" else "◀",
                keyCode = leftKey,
                onKey = { k, d -> if (!editMode) onKey(k, d) }
            )
            GamepadDPadButton(
                modifier = Modifier.align(Alignment.CenterEnd).size(btnSize),
                symbol = if (profile.dpadUsesWasd) "D" else "▶",
                keyCode = rightKey,
                onKey = { k, d -> if (!editMode) onKey(k, d) }
            )
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color(0x66151922))
                    .border(1.dp, Color(0x33FFFFFF), CircleShape)
            )
        }

        // Right Side: Action Buttons A/B/X/Y (draggable & tap-to-remap in Edit Mode)
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset { IntOffset(profile.buttonsOffsetX, profile.buttonsOffsetY) }
                .size(clusterSize)
                .alpha(profile.opacity)
                .then(
                    if (editMode) {
                        Modifier
                            .border(1.5.dp, RedBoxCyan, RoundedCornerShape(22.dp))
                            .pointerInput(Unit) {
                                detectDragGestures { change, drag ->
                                    change.consume()
                                    updateProfile(
                                        profile.copy(
                                            buttonsOffsetX = (profile.buttonsOffsetX + drag.x.roundToInt()).coerceIn(-250, 250),
                                            buttonsOffsetY = (profile.buttonsOffsetY + drag.y.roundToInt()).coerceIn(-250, 250)
                                        )
                                    )
                                }
                            }
                    } else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            GamepadActionButton(
                modifier = Modifier.align(Alignment.TopCenter).size(btnSize),
                label = "Y",
                subLabel = RedBoxGamepadConfigStore.labelForKeyCode(profile.keyY),
                keyCode = profile.keyY,
                accentColor = RedBoxAmber,
                onKey = { k, d ->
                    if (editMode) {
                        if (d) updateProfile(profile.copy(keyY = RedBoxGamepadConfigStore.nextRemappedKey(profile.keyY), presetName = "Custom"))
                    } else onKey(k, d)
                }
            )
            GamepadActionButton(
                modifier = Modifier.align(Alignment.BottomCenter).size(btnSize),
                label = "A",
                subLabel = RedBoxGamepadConfigStore.labelForKeyCode(profile.keyA),
                keyCode = profile.keyA,
                accentColor = RedBoxStatusOnline,
                onKey = { k, d ->
                    if (editMode) {
                        if (d) updateProfile(profile.copy(keyA = RedBoxGamepadConfigStore.nextRemappedKey(profile.keyA), presetName = "Custom"))
                    } else onKey(k, d)
                }
            )
            GamepadActionButton(
                modifier = Modifier.align(Alignment.CenterStart).size(btnSize),
                label = "X",
                subLabel = RedBoxGamepadConfigStore.labelForKeyCode(profile.keyX),
                keyCode = profile.keyX,
                accentColor = RedBoxBlue,
                onKey = { k, d ->
                    if (editMode) {
                        if (d) updateProfile(profile.copy(keyX = RedBoxGamepadConfigStore.nextRemappedKey(profile.keyX), presetName = "Custom"))
                    } else onKey(k, d)
                }
            )
            GamepadActionButton(
                modifier = Modifier.align(Alignment.CenterEnd).size(btnSize),
                label = "B",
                subLabel = RedBoxGamepadConfigStore.labelForKeyCode(profile.keyB),
                keyCode = profile.keyB,
                accentColor = RedBoxCrimson,
                onKey = { k, d ->
                    if (editMode) {
                        if (d) updateProfile(profile.copy(keyB = RedBoxGamepadConfigStore.nextRemappedKey(profile.keyB), presetName = "Custom"))
                    } else onKey(k, d)
                }
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun GamepadDPadButton(
    modifier: Modifier = Modifier,
    symbol: String,
    keyCode: Int,
    onKey: (Int, Boolean) -> Unit
) {
    var isPressed by remember { mutableStateOf(false) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isPressed) RedBoxCrimson.copy(alpha = 0.85f)
                else Color(0xB310141D)
            )
            .border(
                1.dp,
                if (isPressed) RedBoxCrimson else Color(0x33FFFFFF),
                RoundedCornerShape(14.dp)
            )
            .pointerInteropFilter { motionEvent ->
                when (motionEvent.action) {
                    MotionEvent.ACTION_DOWN -> {
                        isPressed = true
                        onKey(keyCode, true)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        isPressed = false
                        onKey(keyCode, false)
                        true
                    }
                    else -> false
                }
            }
    ) {
        Text(
            text = symbol,
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun GamepadActionButton(
    modifier: Modifier = Modifier,
    label: String,
    subLabel: String,
    keyCode: Int,
    accentColor: Color,
    onKey: (Int, Boolean) -> Unit
) {
    var isPressed by remember { mutableStateOf(false) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(CircleShape)
            .background(
                if (isPressed) accentColor.copy(alpha = 0.9f)
                else Color(0xB310141D)
            )
            .border(
                1.5.dp,
                if (isPressed) accentColor else accentColor.copy(alpha = 0.4f),
                CircleShape
            )
            .pointerInteropFilter { motionEvent ->
                when (motionEvent.action) {
                    MotionEvent.ACTION_DOWN -> {
                        isPressed = true
                        onKey(keyCode, true)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        isPressed = false
                        onKey(keyCode, false)
                        true
                    }
                    else -> false
                }
            }
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = label,
                color = if (isPressed) Color.White else accentColor,
                fontSize = 17.sp,
                fontWeight = FontWeight.Black
            )
            Text(
                text = subLabel,
                color = if (isPressed) Color.White.copy(alpha = 0.8f) else RedBoxTextSecondary,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun QuickKeyButton(
    label: String,
    keyCode: Int,
    accent: Color = RedBoxTextPrimary,
    onKey: (Int, Boolean) -> Unit
) {
    var isPressed by remember { mutableStateOf(false) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (isPressed) RedBoxCrimson.copy(alpha = 0.85f)
                else Color(0xFF1E2330)
            )
            .border(
                1.dp,
                if (isPressed) RedBoxCrimson else Color(0x22FFFFFF),
                RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 10.dp)
            .pointerInteropFilter { motionEvent ->
                when (motionEvent.action) {
                    MotionEvent.ACTION_DOWN -> {
                        isPressed = true
                        onKey(keyCode, true)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        isPressed = false
                        onKey(keyCode, false)
                        true
                    }
                    else -> false
                }
            }
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (isPressed) Color.White else accent
        )
    }
}

// ============================================================================
// 2. REAL-TIME VM PERFORMANCE HUD OVERLAY (v1.5.0 FPS Sparkline + Temp + Uptime)
// ============================================================================

@Composable
fun RedBoxPerformanceHud(
    modifier: Modifier = Modifier,
    vm: VMModel,
    fps: Int,
    rgeLiveFps: Int = 0,
    guestWidth: Int = 0,
    guestHeight: Int = 0,
    rgeGpuActive: Boolean = false,
    rgeGpuName: String = "",
    rgeGpuSwapCount: Long = 0L,
    effectiveRamMb: Int = 0,
    effectiveTcgMb: Int = 0,
    below4gMb: Int = 0,
    above4gMb: Int = 0,
    ramClamped: Boolean = false,
    fpsHistory: List<Int> = emptyList(),
    batteryTempTenths: Int = 0,
    thermalStatus: Int = 0,
    uptimeSeconds: Long = 0L,
    onClose: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "hudPulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.5f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "hudPulseAlpha"
    )

    val displayedFps = if (vm.graphicsEngine == "RGE" && rgeLiveFps > 0) rgeLiveFps else fps
    val fpsLabel = if (vm.graphicsEngine == "RGE" && rgeLiveFps > 0) "$displayedFps GUEST FPS" else "$displayedFps FPS"
    val resolutionLabel = if (guestWidth > 0 && guestHeight > 0) "${guestWidth}×${guestHeight}" else "${vm.displayAdapter} (${vm.displayResolution})"

    val tempCelsius = if (batteryTempTenths > 0) batteryTempTenths / 10f else 0f
    val thermalLabel = when {
        thermalStatus >= 4 -> "CRITICAL"
        thermalStatus == 3 -> "WARM-PACED"
        thermalStatus == 2 -> "MOD-PACED"
        thermalStatus == 1 -> "LIGHT"
        tempCelsius >= 43f -> "WARM"
        else -> "COOL"
    }
    val thermalColor = when {
        thermalStatus >= 4 || tempCelsius >= 45f -> Color(0xFFFF5268)
        thermalStatus >= 2 || tempCelsius >= 41f -> RedBoxAmber
        else -> RedBoxStatusOnline
    }
    val uptimeLabel = String.format(Locale.US, "%02d:%02d", uptimeSeconds / 60L, uptimeSeconds % 60L)

    Surface(
        modifier = modifier
            .width(250.dp),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xF20B0E14),
        border = BorderStroke(1.dp, RedBoxGlassBorderGradient)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // Header Row: FPS + Uptime + Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(RedBoxStatusOnline.copy(alpha = pulseAlpha))
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = fpsLabel,
                        color = RedBoxStatusOnline,
                        fontWeight = FontWeight.Black,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = uptimeLabel,
                        color = RedBoxTextSecondary,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(20.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close HUD",
                        tint = RedBoxTextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            // v1.5.0 Live FPS Sparkline Graph (last 20 samples)
            if (fpsHistory.size >= 2) {
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x331B2433))
                        .padding(horizontal = 4.dp, vertical = 3.dp)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val samples = fpsHistory.takeLast(20)
                        val maxVal = (samples.maxOrNull() ?: 60).coerceAtLeast(30).toFloat()
                        val stepX = if (samples.size > 1) size.width / (samples.size - 1) else size.width
                        val path = Path()
                        samples.forEachIndexed { i, value ->
                            val x = i * stepX
                            val y = size.height - ((value.coerceAtLeast(0) / maxVal).coerceIn(0f, 1f) * size.height)
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(
                            path = path,
                            color = Color(0xFF00E5FF),
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = Color(0x22FFFFFF))
            Spacer(Modifier.height(8.dp))

            // Telemetry Rows — ALWAYS display ACTUAL live QEMU memory, TCG JIT, Host EGL GPU & Guest PCI GPU
            HudMetricRow(label = "MACHINE", value = vm.name)
            HudMetricRow(
                label = "CPU",
                value = "${vm.cpuCores.filter { it.isDigit() }}C • ${vm.cpuModel}"
            )
            val actualRamLabel = if (effectiveRamMb > 0) {
                val splitInfo = if (above4gMb > 0) " (${below4gMb}M<4G+${above4gMb}M>4G)" else ""
                val clampTag = if (ramClamped) " [clamped]" else ""
                "${effectiveRamMb} MB$splitInfo$clampTag"
            } else {
                vm.ram
            }
            HudMetricRow(
                label = "RAM",
                value = actualRamLabel,
                valueColor = if (ramClamped) RedBoxStatusWarning else Color.White
            )
            val actualTcgLabel = if (effectiveTcgMb > 0) {
                "${effectiveTcgMb} MB • MT:${if (vm.multiThreadedTcg) "ON" else "OFF"}"
            } else {
                "${vm.tcgCache} • MT:${if (vm.multiThreadedTcg) "ON" else "OFF"}"
            }
            HudMetricRow(label = "TCG JIT", value = actualTcgLabel)
            HudMetricRow(label = "VIDEO", value = "$resolutionLabel • ${vm.vramMb}MB")
            val usesVirgl3D = vm.threeDAcceleration &&
                (vm.displayAdapter == "VirtIO VGA" || vm.displayAdapter == "VirtIO GPU (PCI)")
            val guestGpuLabel = when {
                usesVirgl3D -> "${vm.displayAdapter} (VirGL 3D)"
                vm.displayAdapter == "VirtIO VGA" || vm.displayAdapter == "VirtIO GPU (PCI)" -> "${vm.displayAdapter} (2D DOD)"
                else -> "${vm.displayAdapter} (2D)"
            }
            HudMetricRow(
                label = "GUEST GPU",
                value = guestGpuLabel,
                valueColor = if (usesVirgl3D) RedBoxCyan else Color.White
            )
            val hostGpuLabel = when {
                usesVirgl3D -> "SDL EGL (VirGL 3D)"
                vm.graphicsEngine == "RGE" && rgeGpuActive && rgeGpuSwapCount > 0L ->
                    "${rgeGpuName.ifBlank { "OpenGL ES GPU" }.take(24)} (${rgeGpuSwapCount}f)"
                vm.graphicsEngine == "RGE" ->
                    rgeGpuName.ifBlank { "RGE NEON CPU Fallback" }.take(28)
                else -> "SDL2 Software"
            }
            HudMetricRow(
                label = "HOST GPU",
                value = hostGpuLabel,
                valueColor = if ((rgeGpuActive && rgeGpuSwapCount > 0L) || usesVirgl3D) RedBoxStatusOnline else RedBoxStatusWarning
            )
            if (tempCelsius > 0f || thermalStatus > 0) {
                val tempText = if (tempCelsius > 0f) {
                    String.format(Locale.US, "%.1f°C • %s", tempCelsius, thermalLabel)
                } else {
                    thermalLabel
                }
                HudMetricRow(label = "THERMAL", value = tempText, valueColor = thermalColor)
            }
            val optBadges = buildList {
                if (vm.enableKvm) add("KVM")
                if (vm.usbController == "XHCI") add("XHCI")
                if (vm.diskCacheMode.contains("Turbo", ignoreCase = true)) add("TURBO-IO")
                if (vm.disableHpet) add("NO-HPET")
                if (vm.virtioBalloon) add("BALLOON")
                if (vm.bigCorePinning) add("ADPF")
            }.joinToString(" · ").ifBlank { "Standard" }
            HudMetricRow(label = "TURBO", value = optBadges, valueColor = RedBoxCyan)
        }
    }
}

// ============================================================================
// 2B. RETRO DISPLAY FILTER OVERLAY (v1.5.0 CRT Scanlines / Amber / Green)
// ============================================================================

@Composable
fun RedBoxRetroDisplayOverlay(
    filterMode: String,
    modifier: Modifier = Modifier
) {
    if (filterMode == "Off" || filterMode.isBlank()) return

    Canvas(modifier = modifier) {
        when (filterMode) {
            "Warm Amber" -> {
                drawRect(color = Color(0x28FFB300))
            }
            "Retro Green" -> {
                drawRect(color = Color(0x2600E676))
            }
        }

        // Crisp lightweight horizontal CRT scanlines
        val lineStep = 4.dp.toPx().coerceAtLeast(3f)
        val scanColor = Color(0x2C000000)
        var y = 0f
        while (y < size.height) {
            drawLine(
                color = scanColor,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.dp.toPx().coerceAtLeast(1f)
            )
            y += lineStep
        }
    }
}

// ============================================================================
// 3. FLOATING SPECIAL PC KEYS BAR + QUICK & CUSTOM MACROS (v1.5.0)
// ============================================================================

data class RedBoxMacroEntry(
    val label: String,
    val text: String
)

object RedBoxMacroStore {
    private const val PREFS_NAME = "redbox_custom_macros_v1"
    private const val KEY_MACROS = "macros_encoded"
    private const val RECORD_SEP = "\u001E"
    private const val FIELD_SEP = "\u001F"

    fun load(context: Context): List<RedBoxMacroEntry> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_MACROS, null) ?: return emptyList()
        return decode(raw)
    }

    fun save(context: Context, macros: List<RedBoxMacroEntry>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MACROS, encode(macros))
            .apply()
    }

    fun encode(macros: List<RedBoxMacroEntry>): String {
        return macros.joinToString(RECORD_SEP) { m ->
            val safeLabel = m.label.replace(RECORD_SEP, "").replace(FIELD_SEP, "")
            val safeText = m.text.replace(RECORD_SEP, "").replace(FIELD_SEP, "")
            "$safeLabel$FIELD_SEP$safeText"
        }
    }

    fun decode(raw: String): List<RedBoxMacroEntry> {
        if (raw.isBlank()) return emptyList()
        return raw.split(RECORD_SEP).mapNotNull { rec ->
            val parts = rec.split(FIELD_SEP, limit = 2)
            val lbl = parts.getOrNull(0)?.trim().orEmpty()
            val txt = parts.getOrNull(1).orEmpty()
            if (lbl.isNotBlank() && txt.isNotEmpty()) RedBoxMacroEntry(lbl, txt) else null
        }
    }
}

@Composable
fun RedBoxSpecialKeysBar(
    modifier: Modifier = Modifier,
    onKey: (keyCode: Int, down: Boolean) -> Unit,
    onKeyCombo: (List<Int>) -> Unit,
    onTypeText: (String) -> Unit = {},
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var customMacros by remember { mutableStateOf(RedBoxMacroStore.load(context)) }
    var showMacroDialog by remember { mutableStateOf(false) }
    var draftLabel by remember { mutableStateOf("") }
    var draftText by remember { mutableStateOf("") }

    if (showMacroDialog) {
        AlertDialog(
            onDismissRequest = { showMacroDialog = false },
            containerColor = RedBoxSurface,
            title = { Text("Custom Text Macros", fontWeight = FontWeight.Bold, color = RedBoxTextPrimary) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Save commands or text snippets to type into your VM in 1 tap (e.g. 'ipconfig', 'sudo apt update', or a login username).",
                        fontSize = 11.sp,
                        color = RedBoxTextSecondary
                    )
                    OutlinedTextField(
                        value = draftLabel,
                        onValueChange = { draftLabel = it.take(18) },
                        label = { Text("Button Label") },
                        placeholder = { Text("e.g. IP Info") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = { draftText = it.take(120) },
                        label = { Text("Text to Type") },
                        placeholder = { Text("e.g. ipconfig") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            val lbl = draftLabel.trim()
                            val txt = draftText
                            if (lbl.isNotBlank() && txt.isNotEmpty()) {
                                val updated = customMacros + RedBoxMacroEntry(lbl, txt)
                                customMacros = updated
                                RedBoxMacroStore.save(context, updated)
                                draftLabel = ""
                                draftText = ""
                            }
                        },
                        enabled = draftLabel.isNotBlank() && draftText.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = RedBoxCyan),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Add, null, tint = Color.Black, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Macro", color = Color.Black, fontWeight = FontWeight.Bold)
                    }

                    if (customMacros.isNotEmpty()) {
                        HorizontalDivider(color = RedBoxCardBorder)
                        Text("Saved Macros", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = RedBoxTextSecondary)
                        customMacros.forEachIndexed { idx, macro ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = RedBoxSurfaceElevated,
                                border = BorderStroke(1.dp, RedBoxCardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(macro.label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RedBoxTextPrimary)
                                        Text(macro.text, fontSize = 10.sp, color = RedBoxTextSecondary, maxLines = 1)
                                    }
                                    IconButton(
                                        onClick = {
                                            val updated = customMacros.toMutableList().apply { removeAt(idx) }
                                            customMacros = updated
                                            RedBoxMacroStore.save(context, updated)
                                        }
                                    ) {
                                        Icon(Icons.Default.DeleteOutline, "Delete macro", tint = RedBoxCrimson, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMacroDialog = false }) {
                    Text("Done", color = RedBoxCyan, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    Surface(
        modifier = modifier
            .padding(horizontal = 10.dp, vertical = 10.dp),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xEC0D1017),
        border = BorderStroke(1.dp, RedBoxGlassBorderGradient)
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SpecialComboButton(
                label = "Ctrl+Alt+Del",
                accent = RedBoxCrimson,
                onClick = {
                    onKeyCombo(
                        listOf(
                            KeyEvent.KEYCODE_CTRL_LEFT,
                            KeyEvent.KEYCODE_ALT_LEFT,
                            KeyEvent.KEYCODE_FORWARD_DEL
                        )
                    )
                }
            )
            SpecialComboButton(
                label = "Win",
                accent = RedBoxCyan,
                onClick = { onKeyCombo(listOf(KeyEvent.KEYCODE_META_LEFT)) }
            )
            SpecialComboButton(
                label = "Win+R",
                accent = RedBoxCyan,
                onClick = { onKeyCombo(listOf(KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_R)) }
            )
            SpecialComboButton(
                label = "Win+E",
                accent = RedBoxCyan,
                onClick = { onKeyCombo(listOf(KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_E)) }
            )
            SpecialComboButton(
                label = "TaskMgr",
                accent = RedBoxAmber,
                onClick = {
                    onKeyCombo(
                        listOf(
                            KeyEvent.KEYCODE_CTRL_LEFT,
                            KeyEvent.KEYCODE_SHIFT_LEFT,
                            KeyEvent.KEYCODE_ESCAPE
                        )
                    )
                }
            )
            SpecialComboButton(
                label = "Alt+Tab",
                accent = RedBoxAmber,
                onClick = { onKeyCombo(listOf(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_TAB)) }
            )
            SpecialComboButton(
                label = "Alt+F4",
                accent = Color(0xFFFF6B7E),
                onClick = { onKeyCombo(listOf(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_F4)) }
            )
            SpecialComboButton(
                label = "Copy",
                accent = RedBoxStatusOnline,
                onClick = { onKeyCombo(listOf(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_C)) }
            )
            SpecialComboButton(
                label = "Paste",
                accent = RedBoxStatusOnline,
                onClick = { onKeyCombo(listOf(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_V)) }
            )

            // User-saved custom typing macros
            customMacros.forEach { macro ->
                SpecialComboButton(
                    label = macro.label,
                    accent = Color(0xFF8B5CF6),
                    onClick = { onTypeText(macro.text) }
                )
            }
            SpecialComboButton(
                label = "+ Macro",
                accent = Color(0xFF8B5CF6),
                onClick = { showMacroDialog = true }
            )

            QuickKeyButton(label = "ESC", keyCode = KeyEvent.KEYCODE_ESCAPE, onKey = onKey)
            QuickKeyButton(label = "TAB", keyCode = KeyEvent.KEYCODE_TAB, onKey = onKey)
            QuickKeyButton(label = "CTRL", keyCode = KeyEvent.KEYCODE_CTRL_LEFT, onKey = onKey)
            QuickKeyButton(label = "ALT", keyCode = KeyEvent.KEYCODE_ALT_LEFT, onKey = onKey)
            QuickKeyButton(label = "SHIFT", keyCode = KeyEvent.KEYCODE_SHIFT_LEFT, onKey = onKey)
            QuickKeyButton(label = "DEL", keyCode = KeyEvent.KEYCODE_FORWARD_DEL, onKey = onKey)
            QuickKeyButton(label = "F1", keyCode = KeyEvent.KEYCODE_F1, accent = RedBoxCyan, onKey = onKey)
            QuickKeyButton(label = "F2", keyCode = KeyEvent.KEYCODE_F2, accent = RedBoxCyan, onKey = onKey)
            QuickKeyButton(label = "F8", keyCode = KeyEvent.KEYCODE_F8, accent = RedBoxCyan, onKey = onKey)
            QuickKeyButton(label = "F10", keyCode = KeyEvent.KEYCODE_F10, accent = RedBoxAmber, onKey = onKey)
            QuickKeyButton(label = "F12", keyCode = KeyEvent.KEYCODE_F12, accent = RedBoxAmber, onKey = onKey)
            QuickKeyButton(label = "PrtSc", keyCode = KeyEvent.KEYCODE_SYSRQ, accent = RedBoxStatusOnline, onKey = onKey)

            IconButton(
                onClick = onClose,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close keys bar",
                    tint = Color(0xFFAAB4C8),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun SpecialComboButton(
    label: String,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .height(34.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = 0.2f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f))
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White
            )
        }
    }
}

@Composable
private fun HudMetricRow(
    label: String,
    value: String,
    valueColor: Color = Color.White
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = RedBoxTextSecondary,
            letterSpacing = 0.5.sp
        )
        Text(
            text = value,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1
        )
    }
}
