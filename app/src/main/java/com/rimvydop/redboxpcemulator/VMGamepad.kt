package com.rimvydop.redboxpcemulator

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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rimvydop.redboxpcemulator.ui.theme.*

// ============================================================================
// 1. ON-SCREEN GAMEPAD & GAMING KEYBOARD OVERLAY
// ============================================================================

@Composable
fun RedBoxOnScreenGamepad(
    modifier: Modifier = Modifier,
    onKey: (keyCode: Int, down: Boolean) -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(start = 16.dp, end = 16.dp, top = 60.dp, bottom = 20.dp)
    ) {
        // Top Quick Modifier Strip (Ctrl, Alt, Shift, F1, F5, F12)
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xD90D1017))
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            QuickKeyButton(label = "CTRL", keyCode = KeyEvent.KEYCODE_CTRL_LEFT, onKey = onKey)
            QuickKeyButton(label = "ALT", keyCode = KeyEvent.KEYCODE_ALT_LEFT, onKey = onKey)
            QuickKeyButton(label = "SHIFT", keyCode = KeyEvent.KEYCODE_SHIFT_LEFT, onKey = onKey)
            Spacer(Modifier.width(4.dp))
            QuickKeyButton(label = "F1", keyCode = KeyEvent.KEYCODE_F1, onKey = onKey, accent = RedBoxCyan)
            QuickKeyButton(label = "F5", keyCode = KeyEvent.KEYCODE_F5, onKey = onKey, accent = RedBoxStatusOnline)
            QuickKeyButton(label = "F12", keyCode = KeyEvent.KEYCODE_F12, onKey = onKey, accent = RedBoxAmber)
        }

        // Left Side: D-Pad
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .size(170.dp),
            contentAlignment = Alignment.Center
        ) {
            // Up
            GamepadDPadButton(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .size(54.dp),
                symbol = "▲",
                keyCode = KeyEvent.KEYCODE_DPAD_UP,
                onKey = onKey
            )
            // Down
            GamepadDPadButton(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .size(54.dp),
                symbol = "▼",
                keyCode = KeyEvent.KEYCODE_DPAD_DOWN,
                onKey = onKey
            )
            // Left
            GamepadDPadButton(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(54.dp),
                symbol = "◀",
                keyCode = KeyEvent.KEYCODE_DPAD_LEFT,
                onKey = onKey
            )
            // Right
            GamepadDPadButton(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(54.dp),
                symbol = "▶",
                keyCode = KeyEvent.KEYCODE_DPAD_RIGHT,
                onKey = onKey
            )
            // Center Anchor Dot
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color(0x66151922))
                    .border(1.dp, Color(0x33FFFFFF), CircleShape)
            )
        }

        // Right Side: Action Buttons (A, B, X, Y)
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(170.dp),
            contentAlignment = Alignment.Center
        ) {
            // Y (Tab)
            GamepadActionButton(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .size(54.dp),
                label = "Y",
                subLabel = "Tab",
                keyCode = KeyEvent.KEYCODE_TAB,
                accentColor = RedBoxAmber,
                onKey = onKey
            )
            // A (Enter)
            GamepadActionButton(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .size(54.dp),
                label = "A",
                subLabel = "Enter",
                keyCode = KeyEvent.KEYCODE_ENTER,
                accentColor = RedBoxStatusOnline,
                onKey = onKey
            )
            // X (Esc)
            GamepadActionButton(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(54.dp),
                label = "X",
                subLabel = "Esc",
                keyCode = KeyEvent.KEYCODE_ESCAPE,
                accentColor = RedBoxBlue,
                onKey = onKey
            )
            // B (Space)
            GamepadActionButton(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(54.dp),
                label = "B",
                subLabel = "Space",
                keyCode = KeyEvent.KEYCODE_SPACE,
                accentColor = RedBoxCrimson,
                onKey = onKey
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
// 2. REAL-TIME VM PERFORMANCE HUD OVERLAY (v1.4.0 Live RGE Guest FPS & Badges)
// ============================================================================

@Composable
fun RedBoxPerformanceHud(
    modifier: Modifier = Modifier,
    vm: VMModel,
    fps: Int,
    rgeLiveFps: Int = 0,
    guestWidth: Int = 0,
    guestHeight: Int = 0,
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
    val resolutionLabel = if (guestWidth > 0 && guestHeight > 0) "${guestWidth}×${guestHeight}" else vm.displayAdapter

    Surface(
        modifier = modifier
            .width(238.dp),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xF20B0E14),
        border = BorderStroke(1.dp, RedBoxGlassBorderGradient)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // Header Row: FPS + Close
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

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = Color(0x22FFFFFF))
            Spacer(Modifier.height(8.dp))

            // Telemetry Rows
            HudMetricRow(label = "MACHINE", value = vm.name)
            HudMetricRow(
                label = "CPU",
                value = "${vm.cpuCores.filter { it.isDigit() }}C • ${vm.cpuModel}"
            )
            HudMetricRow(label = "RAM", value = vm.ram)
            HudMetricRow(
                label = "TCG",
                value = "${vm.tcgCache} • MT:${if (vm.multiThreadedTcg) "ON" else "OFF"}"
            )
            HudMetricRow(label = "VIDEO", value = resolutionLabel)
            HudMetricRow(
                label = "ENGINE",
                value = if (vm.graphicsEngine == "RGE") "RGE v2 (Dirty-Rect)" else "SDL (Legacy)",
                valueColor = if (vm.graphicsEngine == "RGE") RedBoxStatusOnline else Color.White
            )
            val optBadges = buildList {
                if (vm.usbController == "XHCI") add("XHCI")
                if (vm.disableHpet) add("NO-HPET")
                if (vm.virtioIoThread && (vm.diskInterface == "VirtIO Block" || vm.diskInterface == "VirtIO SCSI")) add("IOThr")
                if (vm.bigCorePinning) add("BIG-CPU")
            }.joinToString(" · ").ifBlank { "Standard" }
            HudMetricRow(label = "TURBO", value = optBadges, valueColor = RedBoxCyan)
        }
    }
}

// ============================================================================
// 3. FLOATING SPECIAL PC KEYS BAR (Ctrl+Alt+Del, Win, Alt+Tab, F-Keys)
// ============================================================================

@Composable
fun RedBoxSpecialKeysBar(
    modifier: Modifier = Modifier,
    onKey: (keyCode: Int, down: Boolean) -> Unit,
    onKeyCombo: (List<Int>) -> Unit,
    onClose: () -> Unit
) {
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
                label = "Alt+Tab",
                accent = RedBoxAmber,
                onClick = { onKeyCombo(listOf(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_TAB)) }
            )
            SpecialComboButton(
                label = "Alt+F4",
                accent = Color(0xFFFF6B7E),
                onClick = { onKeyCombo(listOf(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_F4)) }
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
