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
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rimvydop.redboxpcemulator.ui.theme.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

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
            HudMetricRow(label = "VIDEO", value = "$resolutionLabel • ${vm.vramMb}MB")
            HudMetricRow(
                label = "ENGINE",
                value = if (vm.graphicsEngine == "RGE") "RGE v2.2 (Adaptive)" else "SDL (Legacy)",
                valueColor = if (vm.graphicsEngine == "RGE") RedBoxStatusOnline else Color.White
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
