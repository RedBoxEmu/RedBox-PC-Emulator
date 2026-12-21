package com.rimvydop.redboxpcemulator

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.libsdl.app.SDLActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import com.rimvydop.redboxpcemulator.rge.RgeShaderMode
import com.rimvydop.redboxpcemulator.ui.theme.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.delay
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Speed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class RedBoxTouchTracker {
    var touchLastX: Float = 0f
    var touchLastY: Float = 0f
    var touchActive: Boolean = false
    var touchMoved: Boolean = false
    var directTouchButtonHeld: Boolean = false
    var lastMoveSendMs: Long = 0L
    var virtualCursorX: Float = 16384f
    var virtualCursorY: Float = 16384f
    var physicalMouseLastX: Float = Float.NaN
    var physicalMouseLastY: Float = Float.NaN
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VMScreen(
    vm: VMModel,
    darkTheme: Boolean = true,
    themePack: RedBoxThemePack = RedBoxThemePack.DEFAULT,
    rgeLiveFps: Int = 0,
    rgeGuestWidth: Int = 0,
    rgeGuestHeight: Int = 0,
    rgeGpuActive: Boolean = false,
    rgeGpuName: String = "",
    rgeGpuSwapCount: Long = 0L,
    effectiveRamMb: Int = 0,
    effectiveTcgMb: Int = 0,
    below4gMb: Int = 0,
    above4gMb: Int = 0,
    ramClamped: Boolean = false,
    batteryTempTenths: Int = 0,
    thermalStatus: Int = 0,
    isInPipMode: Boolean = false,
    isExternalDisplayActive: Boolean = false,
    isAirViewActive: Boolean = false,
    isVmPaused: Boolean = false,
    isSandboxSession: Boolean = false,
    liveSnapshots: List<VmSnapshotEntry> = emptyList(),
    liveSnapshotsMessage: String = "",
    liveMonitorOutput: String = "",
    onThumbnailSaved: () -> Unit = {},
    onChangePrimaryIso: () -> Unit = {},
    onEjectPrimaryIso: () -> Unit = {},
    onChangeDriverIso: () -> Unit = {},
    onEjectDriverIso: () -> Unit = {},
    onStop: () -> Unit,
    onBack: () -> Unit
) {

    /*
     * STEP 13C:
     * Tell MainActivity when the VM screen is actually visible.
     * This does not intercept or modify any SDL touch events.
     */
    val redBoxContext = LocalContext.current
    val redBoxActivity = redBoxContext as? MainActivity
    val scope = rememberCoroutineScope()

    DisposableEffect(redBoxActivity) {
        redBoxActivity?.setRedBoxVmScreenVisible(true)

        onDispose {
            redBoxActivity?.setRedBoxVmScreenVisible(false)
        }
    }

    /*
     * v0.2.0 Stage 2D.1:
     * Running a VM opens directly into the immersive VM experience.
     */
    var isFullscreen by remember {
        mutableStateOf(true)
    }

    var showFullscreenToolbar by remember {
        mutableStateOf(true)
    }

    var showRuntimeSettings by remember {
        mutableStateOf(false)
    }

    // v1.3.0: Customizable toolbar + CD-ROM manager + live logs + screenshots
    var toolbarEntries by remember {
        mutableStateOf(VmToolbarConfigStore.load(redBoxContext))
    }
    var showCustomizeToolbarDialog by remember { mutableStateOf(false) }
    var showCdRomDialog by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var liveLogsText by remember { mutableStateOf("Loading live VM logs...") }
    var activeSurfaceView by remember { mutableStateOf<SurfaceView?>(null) }

    // v2.0.0 Milestone 1: Live Snapshots Manager & QEMU Monitor Console
    var showSnapshotsDialog by remember { mutableStateOf(false) }
    var newSnapshotName by remember { mutableStateOf("clean_state") }
    var showMonitorDialog by remember { mutableStateOf(false) }
    var monitorCommandInput by remember { mutableStateOf("") }

    // v2.0.0 Milestone 2: RGE v3.0 GPU Shaders, Live Thumbnails & Built-in MP4 Recorder
    var selectedShaderMode by remember { mutableStateOf(RgeShaderMode.STANDARD) }
    var rgeGpuToggleEnabled by remember { mutableStateOf(true) }
    val screenRecorder = remember(redBoxContext) { RedBoxScreenRecorder(redBoxContext) }
    var isRecordingVideo by remember { mutableStateOf(false) }
    var recordingElapsedSec by remember { mutableStateOf(0L) }

    fun applyShaderMode(mode: RgeShaderMode) {
        selectedShaderMode = mode
        if (vm.graphicsEngine == "RGE") {
            redBoxActivity?.setRgeShaderMode(mode.id)
        }
        Toast.makeText(redBoxContext, "Display shader: ${mode.label}", Toast.LENGTH_SHORT).show()
    }

    fun toggleVideoRecording() {
        if (isRecordingVideo) {
            screenRecorder.stop()
            Toast.makeText(redBoxContext, "Finalizing MP4 video...", Toast.LENGTH_SHORT).show()
        } else {
            val started = screenRecorder.start(
                surfaceView = activeSurfaceView,
                vmName = vm.name,
                onTickSeconds = { sec -> recordingElapsedSec = sec },
                onFinished = { ok, info ->
                    isRecordingVideo = false
                    recordingElapsedSec = 0L
                    Toast.makeText(
                        redBoxContext,
                        if (ok) "MP4 saved: $info" else "Recording error: $info",
                        Toast.LENGTH_LONG
                    ).show()
                }
            )
            if (started) {
                isRecordingVideo = true
                recordingElapsedSec = 0L
                Toast.makeText(redBoxContext, "Recording HD MP4 started", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // v2.0.0 Milestone 3: Portal & AirView Dialog + Physical Mouse Capture
    var showPortalDialog by remember { mutableStateOf(false) }
    var pointerCaptureEnabled by remember { mutableStateOf(false) }

    // Auto-capture a live desktop thumbnail shortly after VM screen opens & on screen exit
    LaunchedEffect(activeSurfaceView, vm.name) {
        val sv = activeSurfaceView ?: return@LaunchedEffect
        delay(5_000L)
        RedBoxThumbnailStore.captureFromSurfaceView(redBoxContext, sv, vm.name, onThumbnailSaved)
    }

    // RedBox v0.2.1 - increments whenever the user requests a display refresh.
    var displayRefreshRequest by remember {
        mutableStateOf(0)
    }

    // Reclaim local display surface when exiting External Monitor Desktop Mode
    var wasExternalDisplayActive by remember { mutableStateOf(false) }
    LaunchedEffect(isExternalDisplayActive) {
        if (wasExternalDisplayActive && !isExternalDisplayActive) {
            displayRefreshRequest++
        }
        wasExternalDisplayActive = isExternalDisplayActive
    }

    DisposableEffect(vm.name) {
        onDispose {
            redBoxActivity?.attachPortalSurfaceView(null)
            RedBoxThumbnailStore.captureFromSurfaceView(redBoxContext, activeSurfaceView, vm.name, onThumbnailSaved)
            if (screenRecorder.isRecording) {
                screenRecorder.stop()
            }
        }
    }

    fun refreshLiveLogs() {
        liveLogsText = "Refreshing logs..."
        scope.launch {
            val collected = withContext(Dispatchers.IO) { VmLiveLogCollector.collect() }
            liveLogsText = collected
        }
    }

    fun takeScreenshot() {
        VmScreenshotHelper.captureSurface(
            context = redBoxContext,
            surfaceView = activeSurfaceView,
            vmName = vm.name
        ) { success, info ->
            Toast.makeText(
                redBoxContext,
                if (success) "Screenshot saved: $info" else "Screenshot failed: $info",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun updateToolbarLayout(updated: List<VmToolbarEntry>) {
        toolbarEntries = updated
        VmToolbarConfigStore.save(redBoxContext, updated)
    }

    var preferredDisplayFps by remember { mutableStateOf(0) }
    var showFpsMenu by remember { mutableStateOf(false) }
    var showShutdownConfirmation by remember { mutableStateOf(false) }

    // v1.2.0 / v1.5.0: On-screen Gamepad, Performance Telemetry HUD & Retro Display Filter
    var showGamepad by remember { mutableStateOf(false) }
    var showHud by remember { mutableStateOf(false) }
    var currentFps by remember { mutableStateOf(30) }
    val sessionStartMs = remember { System.currentTimeMillis() }
    var uptimeSeconds by remember { mutableStateOf(0L) }
    var fpsHistory by remember { mutableStateOf(listOf<Int>()) }
    var crtFilterMode by remember { mutableStateOf("Off") }
    var showCrtMenu by remember { mutableStateOf(false) }

    // v1.4.2 / v2.0.0: Non-state trackers eliminate Compose recompositions during high-rate OTG mouse & touch input
    val touchTracker = remember { RedBoxTouchTracker() }
    val physicalMouseButtonTracker = remember { MouseButtonBitmaskTracker() }
    val physicalDeltaAccumulator = remember { SubPixelDeltaAccumulator() }
    val touchDeltaAccumulator = remember { SubPixelDeltaAccumulator() }

    // v2.0.0 Final: Persisted separate Touch vs Physical OTG Mouse sensitivity/DPI, button mapping & live audio controls
    var inputSettings by remember {
        mutableStateOf(RedBoxInputSettingsStore.load(redBoxContext))
    }
    var hasPhysicalMouseConnected by remember {
        mutableStateOf(PhysicalInputHelper.hasConnectedPhysicalMouse())
    }
    var hasPhysicalKeyboardConnected by remember {
        mutableStateOf(PhysicalInputHelper.hasConnectedPhysicalKeyboard())
    }

    fun updateInputSettings(updated: RedBoxInputSettings) {
        inputSettings = updated
        RedBoxInputSettingsStore.save(redBoxContext, updated)
        redBoxActivity?.volumeKeysAsMouseButtons = updated.volumeKeysAsMouseButtons
        redBoxActivity?.setRedBoxAudioVolume(updated.effectiveAudioGain)
    }

    fun dispatchMappedPhysicalButton(rawQemuButton: Int, down: Boolean) {
        val actions = MouseButtonBitmaskTracker.mapRawButtonAction(
            rawQemuButton = rawQemuButton,
            down = down,
            rightMapping = inputSettings.rightClickMapping,
            middleMapping = inputSettings.middleClickMapping
        )
        actions.forEach { action ->
            when (action) {
                is MappedMouseAction.Button ->
                    redBoxActivity?.sendRedBoxMouseButton(action.qemuButton, action.down)
                MappedMouseAction.DoubleLeftClick ->
                    redBoxActivity?.doubleClickRedBoxMouse()
                MappedMouseAction.ToggleCursorLock -> {
                    pointerCaptureEnabled = !pointerCaptureEnabled
                    Toast.makeText(
                        redBoxContext,
                        if (pointerCaptureEnabled) "Cursor Locked (1:1 Raw) · Press Ctrl+Alt to release"
                        else "Cursor Lock released",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    LaunchedEffect(inputSettings.volumeKeysAsMouseButtons, inputSettings.effectiveAudioGain) {
        redBoxActivity?.volumeKeysAsMouseButtons = inputSettings.volumeKeysAsMouseButtons
        redBoxActivity?.setRedBoxAudioVolume(inputSettings.effectiveAudioGain)
    }

    LaunchedEffect(pointerCaptureEnabled) {
        redBoxActivity?.pointerCaptureActive = pointerCaptureEnabled
    }

    LaunchedEffect(showRuntimeSettings) {
        if (showRuntimeSettings) {
            hasPhysicalMouseConnected = PhysicalInputHelper.hasConnectedPhysicalMouse()
            hasPhysicalKeyboardConnected = PhysicalInputHelper.hasConnectedPhysicalKeyboard()
        }
    }

    DisposableEffect(redBoxActivity) {
        redBoxActivity?.onRequestReleasePointerCapture = {
            pointerCaptureEnabled = false
            Toast.makeText(redBoxContext, "Cursor Lock released (Ctrl+Alt)", Toast.LENGTH_SHORT).show()
        }
        onDispose {
            redBoxActivity?.pointerCaptureActive = false
            redBoxActivity?.onRequestReleasePointerCapture = null
            physicalMouseButtonTracker.releaseAll().forEach { (btn, down) ->
                redBoxActivity?.sendRedBoxMouseButton(btn, down)
            }
        }
    }

    // v1.4.0: Direct Touch (usb-tablet), Special Keys Bar & Display Scaling
    var directTouchMode by remember(vm.pointerMode) { mutableStateOf(vm.pointerMode == "Tablet") }
    var showSpecialKeys by remember { mutableStateOf(false) }
    var displayScaling by remember { mutableStateOf("Fill") }
    var showScalingMenu by remember { mutableStateOf(false) }
    var touchAreaWidth by remember { mutableStateOf(1f) }
    var touchAreaHeight by remember { mutableStateOf(1f) }

    fun sendKeyCombo(keyCodes: List<Int>) {
        scope.launch {
            keyCodes.forEach { code ->
                redBoxActivity?.sendRedBoxKeyboardKey(code, true)
            }
            delay(55L)
            keyCodes.asReversed().forEach { code ->
                redBoxActivity?.sendRedBoxKeyboardKey(code, false)
            }
        }
    }

    // v1.4.2 / v1.5.0: Only measure UI FPS, sparkline history & uptime while HUD is visible,
    // so VMScreen NEVER recomposes at 60-120 Hz in the background!
    val latestRgeFps = androidx.compose.runtime.rememberUpdatedState(rgeLiveFps)
    LaunchedEffect(showHud) {
        if (!showHud) return@LaunchedEffect
        var frames = 0
        var windowStart = System.currentTimeMillis()
        while (true) {
            withFrameNanos {
                frames++
                val now = System.currentTimeMillis()
                val elapsed = now - windowStart
                if (elapsed >= 1000L) {
                    val measured = (frames * 1000L / elapsed).toInt()
                    currentFps = measured
                    uptimeSeconds = ((now - sessionStartMs) / 1000L).coerceAtLeast(0L)
                    val sample = if (vm.graphicsEngine == "RGE" && latestRgeFps.value > 0) latestRgeFps.value else measured
                    fpsHistory = (fpsHistory + sample).takeLast(20)
                    frames = 0
                    windowStart = now
                }
            }
        }
    }

    var mouseModeEnabled by remember {
        mutableStateOf(true)
    }

    /*
     * Mouse v4 - Stage 1
     *
     * Mouse mode now means the SDL ExSDLSurface owns Android touch input.
     * VMScreen no longer places a Compose gesture layer over the VM display.
     */
    val view = LocalView.current

    /*
     * STEP 13A.3
     *
     * IMPORTANT:
     * VMDisplay is composed ONCE at one stable location below.
     *
     * Fullscreen no longer moves, replaces, reparents, or recreates the
     * SDL ExSDLSurface. We only change the layout around the exact same
     * AndroidView.
     *
     * This is safer for SDL/QEMU because its native display connection
     * remains attached to one Surface for the whole VM session.
     */
    // Keep the screen awake while an interactive VM session is visible (especially for RGE mode
    // and long Windows/Linux installs) without relying on a special-use foreground service.
    DisposableEffect(view) {
        val activity = view.context as? Activity
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    DisposableEffect(isFullscreen, view) {
        val activity = view.context as? Activity
        val window = activity?.window

        if (window != null) {
            val controller =
                WindowCompat.getInsetsController(
                    window,
                    window.decorView
                )

            if (isFullscreen) {
                if (android.os.Build.VERSION.SDK_INT >=
                    android.os.Build.VERSION_CODES.P
                ) {
                    window.attributes =
                        window.attributes.apply {
                            layoutInDisplayCutoutMode =
                                WindowManager.LayoutParams
                                    .LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                }

                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

                controller.hide(
                    WindowInsetsCompat.Type.systemBars()
                )

                Log.d(
                    "RedBoxDisplay",
                    "Part 2M immersive fullscreen enabled; persistent SDL Surface preserved"
                )
            } else {
                controller.show(
                    WindowInsetsCompat.Type.systemBars()
                )
            }
        }

        onDispose {
            if (window != null && isFullscreen) {
                val controller =
                    WindowCompat.getInsetsController(
                        window,
                        window.decorView
                    )

                controller.show(
                    WindowInsetsCompat.Type.systemBars()
                )
            }
        }
    }

    BackHandler(enabled = isFullscreen) {
        onBack()
    }

    RedBoxMaterialTheme(darkTheme = darkTheme, themePack = themePack) {
        if (showRuntimeSettings) {
            AlertDialog(
                onDismissRequest = { showRuntimeSettings = false },
                title = { Text("Running VM Settings") },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(text = vm.name, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("RAM: ${vm.ram}")
                        Text("CPU cores: ${vm.cpuCores}")
                        Text("CPU model: ${vm.cpuModel}")
                        if (vm.cpuFlags.isNotBlank()) {
                            Text("CPU flags: ${vm.cpuFlags}")
                        }
                        Text("Display: ${vm.displayAdapter}")
                        Text(
                            if (vm.networkEnabled) {
                                "Network: ${vm.networkAdapter}"
                            } else {
                                "Network: Disabled"
                            }
                        )
                        Text("Sound: ${vm.soundCard}")
                        val usesVirgl3D = vm.threeDAcceleration &&
                            (vm.displayAdapter == "VirtIO VGA" || vm.displayAdapter == "VirtIO GPU (PCI)")
                        if (vm.graphicsEngine == "RGE" && !usesVirgl3D) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "RGE v3.0 GPU Engine (GLES 3.0)",
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    )
                                    Text(
                                        text = if (rgeGpuActive && rgeGpuName.isNotBlank()) "Active: $rgeGpuName"
                                        else if (rgeGpuToggleEnabled) "Hardware dirty-rect GPU & shaders"
                                        else "Using NEON CPU fallback",
                                        fontSize = 11.sp,
                                        color = RedBoxTextSecondary
                                    )
                                }
                                Switch(
                                    checked = rgeGpuToggleEnabled,
                                    onCheckedChange = { enabled ->
                                        rgeGpuToggleEnabled = enabled
                                        redBoxActivity?.setRgeGpuEnabled(enabled)
                                    }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        HorizontalDivider(color = RedBoxDivider)
                        Spacer(modifier = Modifier.height(10.dp))

                        // Live Audio Controls (v2.0 Low-Latency FastTrack Audio)
                        Text(
                            text = "Audio Output (48 kHz Low-Latency)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                            color = RedBoxCyan
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (inputSettings.audioMuted) "VM Audio Muted"
                                else "Volume: ${(inputSettings.audioVolume * 100).toInt()}%",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Mute", fontSize = 11.5.sp, color = RedBoxTextSecondary)
                                Spacer(Modifier.width(6.dp))
                                Switch(
                                    checked = inputSettings.audioMuted,
                                    onCheckedChange = { muted ->
                                        updateInputSettings(inputSettings.copy(audioMuted = muted))
                                    }
                                )
                            }
                        }
                        Slider(
                            value = inputSettings.audioVolume,
                            onValueChange = { vol ->
                                updateInputSettings(inputSettings.copy(audioVolume = vol, audioMuted = false))
                            },
                            valueRange = 0f..1f,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalDivider(color = RedBoxDivider)
                        Spacer(modifier = Modifier.height(10.dp))

                        // OTG + Physical Mouse & Keyboard Support (RedBox 2.0)
                        Text(
                            text = "OTG + Physical Mouse & Keyboard",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                            color = RedBoxCyan
                        )
                        Text(
                            text = "Mouse: ${if (hasPhysicalMouseConnected) "Connected" else "Not detected"} · Keyboard: ${if (hasPhysicalKeyboardConnected) "Connected" else "Not detected"}",
                            fontSize = 11.sp,
                            color = RedBoxTextSecondary
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        // Cursor Locking for Fullscreen Games
                        Button(
                            onClick = {
                                pointerCaptureEnabled = !pointerCaptureEnabled
                                if (pointerCaptureEnabled) {
                                    showRuntimeSettings = false
                                }
                                Toast.makeText(
                                    redBoxContext,
                                    if (pointerCaptureEnabled) "Cursor Locked (1:1 Raw) · Press Ctrl+Alt to release"
                                    else "Cursor Lock released",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (pointerCaptureEnabled) RedBoxCrimson else RedBoxCyan,
                                contentColor = if (pointerCaptureEnabled) Color.White else Color.Black
                            )
                        ) {
                            Text(
                                text = if (pointerCaptureEnabled) "Unlock Cursor (Locked · Ctrl+Alt)"
                                else "Lock Cursor for Fullscreen Games",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Relative mouse input", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                                Text(
                                    "Send raw delta motion (FPS games & 3D viewports)",
                                    fontSize = 10.5.sp,
                                    color = RedBoxTextSecondary
                                )
                            }
                            Switch(
                                checked = inputSettings.relativeMouseMode,
                                onCheckedChange = { rel ->
                                    updateInputSettings(inputSettings.copy(relativeMouseMode = rel))
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = String.format(
                                java.util.Locale.US,
                                "Physical Mouse Sensitivity: %.2f× (Effective %.2f×)",
                                inputSettings.physicalMouseSensitivity,
                                inputSettings.effectivePhysicalMouseScale
                            ),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        )
                        Slider(
                            value = inputSettings.physicalMouseSensitivity,
                            onValueChange = { value ->
                                updateInputSettings(inputSettings.copy(physicalMouseSensitivity = value))
                            },
                            valueRange = 0.25f..2.5f,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(
                            text = "Physical Mouse DPI Scaling (${inputSettings.physicalMouseDpi} DPI)",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            RedBoxInputSettings.DPI_PRESETS.forEach { dpi ->
                                val selected = inputSettings.physicalMouseDpi == dpi
                                if (selected) {
                                    Button(
                                        onClick = { updateInputSettings(inputSettings.copy(physicalMouseDpi = dpi)) },
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("$dpi", fontSize = 11.sp)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { updateInputSettings(inputSettings.copy(physicalMouseDpi = dpi)) },
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("$dpi", fontSize = 11.sp)
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Right-click mapping",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MouseRightClickMapping.entries.forEach { mode ->
                                val selected = inputSettings.rightClickMapping == mode
                                if (selected) {
                                    Button(
                                        onClick = { updateInputSettings(inputSettings.copy(rightClickMapping = mode)) },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            if (mode == MouseRightClickMapping.RIGHT_CLICK) "Right Click" else "Swap L/R",
                                            fontSize = 10.5.sp
                                        )
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { updateInputSettings(inputSettings.copy(rightClickMapping = mode)) },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            if (mode == MouseRightClickMapping.RIGHT_CLICK) "Right Click" else "Swap L/R",
                                            fontSize = 10.5.sp
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Middle-click mapping",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            listOf(
                                MouseMiddleClickMapping.MIDDLE_CLICK to "Middle",
                                MouseMiddleClickMapping.DOUBLE_LEFT_CLICK to "2× Left",
                                MouseMiddleClickMapping.RIGHT_CLICK to "Right",
                                MouseMiddleClickMapping.TOGGLE_CURSOR_LOCK to "Lock Cursor"
                            ).forEach { (mode, shortLabel) ->
                                val selected = inputSettings.middleClickMapping == mode
                                if (selected) {
                                    Button(
                                        onClick = { updateInputSettings(inputSettings.copy(middleClickMapping = mode)) },
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 9.dp, vertical = 4.dp)
                                    ) {
                                        Text(shortLabel, fontSize = 10.5.sp)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { updateInputSettings(inputSettings.copy(middleClickMapping = mode)) },
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 9.dp, vertical = 4.dp)
                                    ) {
                                        Text(shortLabel, fontSize = 10.5.sp)
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Invert scroll wheel", fontSize = 12.sp)
                            Switch(
                                checked = inputSettings.invertScrollWheel,
                                onCheckedChange = { inv ->
                                    updateInputSettings(inputSettings.copy(invertScrollWheel = inv))
                                }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Volume keys = Left/Right click", fontSize = 12.sp)
                                Text(
                                    "Turn off to use Volume buttons for audio",
                                    fontSize = 10.sp,
                                    color = RedBoxTextSecondary
                                )
                            }
                            Switch(
                                checked = inputSettings.volumeKeysAsMouseButtons,
                                onCheckedChange = { volMouse ->
                                    updateInputSettings(inputSettings.copy(volumeKeysAsMouseButtons = volMouse))
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalDivider(color = RedBoxDivider)
                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = String.format(
                                java.util.Locale.US,
                                "Touch / Trackpad Sensitivity: %.2f×",
                                inputSettings.touchSensitivity
                            ),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp
                        )
                        Slider(
                            value = inputSettings.touchSensitivity,
                            onValueChange = { value ->
                                updateInputSettings(inputSettings.copy(touchSensitivity = value))
                            },
                            valueRange = 0.4f..2.5f,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Touch input mode",
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("Direct Touch" to true, "Trackpad" to false).forEach { (label, isDirect) ->
                                if (directTouchMode == isDirect) {
                                    Button(
                                        onClick = { directTouchMode = isDirect },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(label, fontSize = 11.sp)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { directTouchMode = isDirect },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(label, fontSize = 11.sp)
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Display scaling",
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf("Fill", "Fit", "4:3", "16:9").forEach { mode ->
                                if (displayScaling == mode) {
                                    Button(
                                        onClick = { displayScaling = mode },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(mode, fontSize = 10.sp)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { displayScaling = mode },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(mode, fontSize = 10.sp)
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Retro display filter",
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf("Off" to "Off", "CRT Scanlines" to "CRT", "Warm Amber" to "Amber", "Retro Green" to "Green").forEach { (mode, shortLbl) ->
                                if (crtFilterMode == mode) {
                                    Button(
                                        onClick = { crtFilterMode = mode },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                                    ) {
                                        Text(shortLbl, fontSize = 10.sp, maxLines = 1)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { crtFilterMode = mode },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                                    ) {
                                        Text(shortLbl, fontSize = 10.sp, maxLines = 1)
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = {
                                showRuntimeSettings = false
                                showCustomizeToolbarDialog = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Customize VM Toolbar")
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Hardware settings are locked while the VM is running. Stop the VM, then use Edit VM to change them.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showRuntimeSettings = false }) {
                        Text("Close")
                    }
                }
            )
        }

        if (showCustomizeToolbarDialog) {
            val enabledCount = toolbarEntries.count { it.enabled }
            AlertDialog(
                onDismissRequest = { showCustomizeToolbarDialog = false },
                containerColor = RedBoxSurface,
                title = {
                    Column {
                        Text("Customize VM Toolbar", fontWeight = FontWeight.Bold, color = RedBoxTextPrimary)
                        Text(
                            text = "$enabledCount of ${toolbarEntries.size} actions visible • Toggle or reorder freely",
                            fontSize = 11.sp,
                            color = RedBoxTextSecondary
                        )
                    }
                },
                text = {
                    Column(
                        modifier = Modifier
                            .height(380.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        toolbarEntries.forEachIndexed { index, entry ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = RedBoxSurfaceElevated,
                                border = BorderStroke(1.dp, RedBoxCardBorder)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.action.defaultLabel,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            color = RedBoxTextPrimary
                                        )
                                        Text(
                                            text = entry.action.description,
                                            fontSize = 10.sp,
                                            color = RedBoxTextSecondary
                                        )
                                    }
                                    IconButton(
                                        onClick = { updateToolbarLayout(VmToolbarConfigStore.moveUp(toolbarEntries, index)) },
                                        enabled = index > 0,
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.KeyboardArrowUp,
                                            contentDescription = "Move Up",
                                            tint = if (index > 0) RedBoxTextPrimary else RedBoxTextMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { updateToolbarLayout(VmToolbarConfigStore.moveDown(toolbarEntries, index)) },
                                        enabled = index < toolbarEntries.lastIndex,
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.KeyboardArrowDown,
                                            contentDescription = "Move Down",
                                            tint = if (index < toolbarEntries.lastIndex) RedBoxTextPrimary else RedBoxTextMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Switch(
                                        checked = entry.enabled,
                                        onCheckedChange = { checked ->
                                            updateToolbarLayout(VmToolbarConfigStore.toggle(toolbarEntries, entry.action, checked))
                                        }
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { showCustomizeToolbarDialog = false },
                        colors = ButtonDefaults.buttonColors(containerColor = RedBoxCrimson)
                    ) {
                        Text("Done", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            updateToolbarLayout(VmToolbarConfigStore.defaultEntries())
                            Toast.makeText(redBoxContext, "Toolbar reset to defaults", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Text("Reset Defaults", color = RedBoxTextSecondary)
                    }
                }
            )
        }

        if (showCdRomDialog) {
            AlertDialog(
                onDismissRequest = { showCdRomDialog = false },
                containerColor = RedBoxSurface,
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Album, contentDescription = null, tint = RedBoxCrimson)
                        Spacer(Modifier.width(8.dp))
                        Text("CD-ROM Drives", fontWeight = FontWeight.Bold, color = RedBoxTextPrimary)
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = RedBoxSurfaceElevated,
                            border = BorderStroke(1.dp, RedBoxCardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text("CD-ROM 1 (Primary / Install ISO)", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = RedBoxTextPrimary)
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = vm.isoImageName.ifBlank { "No disc mounted" },
                                    fontSize = 12.sp,
                                    color = RedBoxTextSecondary
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = onChangePrimaryIso,
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = RedBoxCrimson)
                                    ) {
                                        Text(if (vm.isoImage.isBlank()) "Mount ISO" else "Change ISO", fontSize = 11.sp, color = Color.White)
                                    }
                                    OutlinedButton(
                                        onClick = onEjectPrimaryIso,
                                        enabled = vm.isoImage.isNotBlank(),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text("Eject", fontSize = 11.sp)
                                    }
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = RedBoxSurfaceElevated,
                            border = BorderStroke(1.dp, RedBoxCardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text("CD-ROM 2 (Driver / VirtIO ISO)", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = RedBoxTextPrimary)
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = vm.driverIsoImageName.ifBlank { "No driver disc mounted" },
                                    fontSize = 12.sp,
                                    color = RedBoxTextSecondary
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = onChangeDriverIso,
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = RedBoxCyan)
                                    ) {
                                        Text(if (vm.driverIsoImage.isBlank()) "Mount ISO" else "Change ISO", fontSize = 11.sp, color = Color.White)
                                    }
                                    OutlinedButton(
                                        onClick = onEjectDriverIso,
                                        enabled = vm.driverIsoImage.isNotBlank(),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text("Eject", fontSize = 11.sp)
                                    }
                                }
                            }
                        }

                        Text(
                            text = "v2.0 Live Hot-Swap: Primary CD-ROM (CD-ROM 1) swaps live via QMP without restarting the VM!",
                            fontSize = 11.sp,
                            color = RedBoxCyan
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showCdRomDialog = false }) {
                        Text("Close")
                    }
                }
            )
        }

        if (showLogsDialog) {
            AlertDialog(
                onDismissRequest = { showLogsDialog = false },
                containerColor = RedBoxSurface,
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Terminal, contentDescription = null, tint = RedBoxCyan)
                        Spacer(Modifier.width(8.dp))
                        Text("Live VM Logs", fontWeight = FontWeight.Bold, color = RedBoxTextPrimary)
                    }
                },
                text = {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = RedBoxTerminalBg,
                        border = BorderStroke(1.dp, RedBoxCardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(360.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp)
                        ) {
                            Text(
                                text = liveLogsText,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                lineHeight = 14.sp,
                                color = RedBoxTerminalText
                            )
                        }
                    }
                },
                confirmButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { refreshLiveLogs() }) {
                            Text("Refresh")
                        }
                        TextButton(
                            onClick = {
                                val clipboard = redBoxContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("RedBox VM Logs", liveLogsText))
                                Toast.makeText(redBoxContext, "VM logs copied", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Text("Copy")
                        }
                        TextButton(onClick = { showLogsDialog = false }) {
                            Text("Close")
                        }
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            RedBoxSupportLog.clear()
                            refreshLiveLogs()
                        }
                    ) {
                        Text("Clear", color = RedBoxCrimson)
                    }
                }
            )
        }

        if (showSnapshotsDialog) {
            AlertDialog(
                onDismissRequest = { showSnapshotsDialog = false },
                containerColor = RedBoxSurface,
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Bookmarks, contentDescription = null, tint = RedBoxCyan)
                        Spacer(Modifier.width(8.dp))
                        Text("VM Snapshots (QCOW2)", fontWeight = FontWeight.Bold, color = RedBoxTextPrimary)
                    }
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(380.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Save & instantly restore your booted VM state. Requires a QCOW2 (.qcow2) disk image.",
                            fontSize = 11.sp,
                            color = RedBoxTextSecondary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = newSnapshotName,
                                onValueChange = { newSnapshotName = it.take(32) },
                                label = { Text("Snapshot name", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    redBoxActivity?.saveVmSnapshot(newSnapshotName)
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = RedBoxCrimson)
                            ) {
                                Text("Save", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }

                        if (liveSnapshotsMessage.isNotBlank()) {
                            Text(
                                text = liveSnapshotsMessage,
                                fontSize = 11.sp,
                                color = RedBoxCyan,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        if (liveSnapshots.isEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = RedBoxSurfaceElevated,
                                border = BorderStroke(1.dp, RedBoxCardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "No saved snapshots found yet. Tap Save above to capture the current VM state.",
                                    fontSize = 12.sp,
                                    color = RedBoxTextSecondary,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        } else {
                            liveSnapshots.forEach { snap ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = RedBoxSurfaceElevated,
                                    border = BorderStroke(1.dp, RedBoxCardBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = snap.tag,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp,
                                                color = RedBoxTextPrimary
                                            )
                                            Text(
                                                text = "${snap.vmSize} • ${snap.date}",
                                                fontSize = 10.sp,
                                                color = RedBoxTextSecondary
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                redBoxActivity?.loadVmSnapshot(snap.tag)
                                                showSnapshotsDialog = false
                                            }
                                        ) {
                                            Text("Load", color = RedBoxCyan, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                        }
                                        IconButton(
                                            onClick = { redBoxActivity?.deleteVmSnapshot(snap.tag) },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(
                                                Icons.Filled.DeleteOutline,
                                                contentDescription = "Delete snapshot",
                                                tint = RedBoxCrimson,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSnapshotsDialog = false }) {
                        Text("Close")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { redBoxActivity?.requestVmSnapshots() }) {
                        Text("Refresh", color = RedBoxCyan)
                    }
                }
            )
        }

        if (showPortalDialog) {
            val guestUrl = redBoxActivity?.portalGuestUrl() ?: "http://10.0.2.2:8787"
            val airUrl = redBoxActivity?.portalAirViewUrl() ?: "http://127.0.0.1:8787/airview"
            AlertDialog(
                onDismissRequest = { showPortalDialog = false },
                containerColor = RedBoxSurface,
                shape = RoundedCornerShape(22.dp),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Hub, contentDescription = null, tint = RedBoxCyan)
                        Spacer(Modifier.width(8.dp))
                        Text("Portal, Clipboard & AirView", fontWeight = FontWeight.Bold, color = RedBoxTextPrimary)
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Open this URL in any browser inside Windows or Linux for instant drag-and-drop file sharing & two-way Android clipboard sync:",
                            fontSize = 11.sp,
                            color = RedBoxTextSecondary
                        )
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = RedBoxSurfaceElevated,
                            border = BorderStroke(1.dp, RedBoxCyan.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = guestUrl,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = RedBoxCyan
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            val cm = redBoxContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("RedBox Portal URL", guestUrl))
                                            Toast.makeText(redBoxContext, "Copied $guestUrl", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Copy URL", fontSize = 11.sp)
                                    }
                                    Button(
                                        onClick = {
                                            redBoxActivity?.typeRedBoxText(guestUrl)
                                            showPortalDialog = false
                                            Toast.makeText(redBoxContext, "Typed Portal URL into VM", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.buttonColors(containerColor = RedBoxCrimson)
                                    ) {
                                        Text("Type in VM", fontSize = 11.sp, color = Color.White)
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = RedBoxDivider)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("AirView Wi-Fi Live Stream", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = RedBoxTextPrimary)
                                Text(
                                    "Watch this VM live on any laptop, tablet, or TV browser on the same Wi-Fi.",
                                    fontSize = 11.sp,
                                    color = RedBoxTextSecondary
                                )
                            }
                            Switch(
                                checked = isAirViewActive,
                                onCheckedChange = { enabled ->
                                    redBoxActivity?.setAirViewStreaming(enabled)
                                }
                            )
                        }

                        if (isAirViewActive) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = RedBoxStatusOnline.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, RedBoxStatusOnline.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = airUrl,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = RedBoxStatusOnline,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = {
                                            val cm = redBoxContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("RedBox AirView URL", airUrl))
                                            Toast.makeText(redBoxContext, "Copied AirView URL", Toast.LENGTH_SHORT).show()
                                        }
                                    ) {
                                        Text("Copy", fontSize = 11.sp, color = RedBoxStatusOnline)
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showPortalDialog = false }) {
                        Text("Close")
                    }
                }
            )
        }

        if (showMonitorDialog) {
            AlertDialog(
                onDismissRequest = { showMonitorDialog = false },
                containerColor = RedBoxSurface,
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Code, contentDescription = null, tint = RedBoxCyan)
                        Spacer(Modifier.width(8.dp))
                        Text("QEMU Monitor (HMP)", fontWeight = FontWeight.Bold, color = RedBoxTextPrimary)
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("info status", "info snapshots", "info block", "info network", "info cpus").forEach { presetCmd ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = RedBoxSurfaceElevated,
                                    border = BorderStroke(1.dp, RedBoxCardBorder),
                                    modifier = Modifier.clickable {
                                        monitorCommandInput = presetCmd
                                        redBoxActivity?.runQemuMonitorCommand(presetCmd)
                                    }
                                ) {
                                    Text(
                                        text = presetCmd,
                                        fontSize = 10.sp,
                                        color = RedBoxCyan,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedTextField(
                                value = monitorCommandInput,
                                onValueChange = { monitorCommandInput = it.take(180) },
                                placeholder = { Text("Enter HMP command...", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    if (monitorCommandInput.isNotBlank()) {
                                        redBoxActivity?.runQemuMonitorCommand(monitorCommandInput)
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = RedBoxCrimson)
                            ) {
                                Text("Run", fontSize = 11.sp, color = Color.White)
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = RedBoxTerminalBg,
                            border = BorderStroke(1.dp, RedBoxCardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(250.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = liveMonitorOutput,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    lineHeight = 14.sp,
                                    color = RedBoxTerminalText
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showMonitorDialog = false }) {
                        Text("Close")
                    }
                }
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    if (isFullscreen) {
                        Color.Black
                    } else {
                        MaterialTheme.colorScheme.background
                    }
                )
        ) {
            /*
             * Normal top bar disappears in fullscreen.
             *
             * This sibling can appear/disappear safely because VMDisplay
             * itself stays at the same call site below.
             */
            if (!isFullscreen) {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = vm.name,
                                fontWeight = FontWeight.Bold,
                                color = RedBoxTextPrimary
                            )

                            Text(
                                text = "VM Screen",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Text(
                                text = "‹",
                                fontSize = 30.sp,
                                color = RedBoxTextPrimary
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { takeScreenshot() }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CameraAlt,
                                contentDescription = "Screenshot",
                                tint = RedBoxTextPrimary
                            )
                        }

                        IconButton(
                            onClick = {
                                showGamepad = !showGamepad
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SportsEsports,
                                contentDescription = "Gamepad",
                                tint = if (showGamepad) RedBoxCrimson else RedBoxTextPrimary
                            )
                        }

                        IconButton(
                            onClick = {
                                showHud = !showHud
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Speed,
                                contentDescription = "HUD",
                                tint = if (showHud) RedBoxCrimson else RedBoxTextPrimary
                            )
                        }

                        IconButton(
                            onClick = {
                                SDLActivity.showRedBoxKeyboard()
                            }
                        ) {
                            Text(
                                text = "⌨",
                                fontSize = 21.sp,
                                color = RedBoxTextPrimary
                            )
                        }

                        IconButton(
                            onClick = {
                                isFullscreen = true
                            }
                        ) {
                            Text(
                                text = "⛶",
                                fontSize = 22.sp,
                                color = RedBoxTextPrimary
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            }

            /*
             * THIS IS THE ONLY VMDisplay IN THIS FILE.
             *
             * In normal mode it is 430dp tall.
             * In fullscreen it expands to all remaining screen space.
             * The AndroidView / ExSDLSurface itself remains mounted.
             */
            Box(
                modifier =
                    if (isFullscreen) {
                        Modifier
                            .fillMaxSize()
                            .weight(1f)
                            .background(Color.Black)
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .height(430.dp)
                            .padding(
                                start = 14.dp,
                                end = 14.dp,
                                top = 14.dp
                            )
                            .background(Color.Black)
                    }
            ) {
                val displayModifier = remember(isFullscreen, displayScaling, rgeGuestWidth, rgeGuestHeight) {
                    val base = if (isFullscreen) Modifier.align(Alignment.Center) else Modifier.align(Alignment.Center)
                    when (displayScaling) {
                        "4:3" -> base.fillMaxHeight().aspectRatio(4f / 3f, matchHeightConstraintsFirst = true)
                        "16:9" -> base.fillMaxWidth().aspectRatio(16f / 9f)
                        "Fit" -> {
                            val ratio = if (rgeGuestWidth > 0 && rgeGuestHeight > 0) {
                                (rgeGuestWidth.toFloat() / rgeGuestHeight.toFloat()).coerceIn(0.5f, 3.0f)
                            } else {
                                4f / 3f
                            }
                            base.fillMaxHeight().aspectRatio(ratio, matchHeightConstraintsFirst = true)
                        }
                        else -> base.fillMaxSize()
                    }
                }

                Box(
                    modifier = displayModifier.onSizeChanged { sz ->
                        touchAreaWidth = sz.width.coerceAtLeast(1).toFloat()
                        touchAreaHeight = sz.height.coerceAtLeast(1).toFloat()
                    }
                ) {
                    val usesVirgl3D = vm.threeDAcceleration &&
                        (vm.displayAdapter == "VirtIO VGA" || vm.displayAdapter == "VirtIO GPU (PCI)")
                    VMDisplay(
                        refreshRequest = displayRefreshRequest,
                        preferredFrameRate = preferredDisplayFps,
                        isRge = vm.graphicsEngine == "RGE" && !usesVirgl3D,
                        pointerCaptureEnabled = pointerCaptureEnabled,
                        inputSettings = inputSettings,
                        onPointerCaptureChanged = { captured ->
                            pointerCaptureEnabled = captured
                        },
                        onTogglePointerCapture = {
                            pointerCaptureEnabled = !pointerCaptureEnabled
                            Toast.makeText(
                                redBoxContext,
                                if (pointerCaptureEnabled) "Cursor Locked (1:1 Raw) · Press Ctrl+Alt to release"
                                else "Cursor Lock released",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        onSurfaceViewReady = { sv ->
                            activeSurfaceView = sv
                            redBoxActivity?.attachPortalSurfaceView(sv)
                        },
                        modifier = Modifier.fillMaxSize(),
                        onSurfaceReady = {
                            Log.d(
                                "RedBoxDisplay",
                                "Persistent SDL VM Surface ready"
                            )
                        },
                        onSurfaceDestroyed = {
                            Log.d(
                                "RedBoxDisplay",
                                "Persistent SDL VM Surface destroyed"
                            )
                        }
                    )

                    // When RGE v3.0 GPU is active, shaders run directly in GLSL 300 es on Adreno/Mali!
                    // Keep the lightweight Compose overlay only for SDL2 or NEON CPU fallback.
                    val fallbackOverlayMode = if (vm.graphicsEngine == "RGE" && rgeGpuActive) {
                        "Off"
                    } else {
                        when (selectedShaderMode) {
                            RgeShaderMode.CRT_SCANLINES -> "CRT Scanlines"
                            RgeShaderMode.WARM_AMBER -> "Warm Amber"
                            RgeShaderMode.RETRO_GREEN -> "Retro Green"
                            else -> crtFilterMode
                        }
                    }
                    RedBoxRetroDisplayOverlay(
                        filterMode = fallbackOverlayMode,
                        modifier = Modifier.fillMaxSize()
                    )

                    /*
                     * v1.4.2 Zero-Recomposition Dual Input Layer:
                     * - Uses non-state RedBoxTouchTracker (0 Compose recompositions during input)
                     * - Rate-limits ACTION_MOVE IPC to ~60 Hz so 120-240 Hz tablets never flood Binder
                     * - Works cleanly with single lean usb-tablet (both Direct Touch & Trackpad modes!)
                     * - 2-finger tap triggers Right Click in both modes
                     */
                    val latestInputSettings = androidx.compose.runtime.rememberUpdatedState(inputSettings)
                    val latestTouchAreaWidth = androidx.compose.runtime.rememberUpdatedState(touchAreaWidth)
                    val latestTouchAreaHeight = androidx.compose.runtime.rememberUpdatedState(touchAreaHeight)
                    if (mouseModeEnabled) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(redBoxActivity) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val pe = awaitPointerEvent()
                                            val first = pe.changes.firstOrNull() ?: continue
                                            if (first.type != PointerType.Mouse) continue
                                            val curSettings = latestInputSettings.value
                                            when (pe.type) {
                                                PointerEventType.Enter -> {
                                                    touchTracker.physicalMouseLastX = first.position.x
                                                    touchTracker.physicalMouseLastY = first.position.y
                                                    physicalDeltaAccumulator.reset()
                                                }
                                                PointerEventType.Exit -> {
                                                    touchTracker.physicalMouseLastX = Float.NaN
                                                    touchTracker.physicalMouseLastY = Float.NaN
                                                    physicalDeltaAccumulator.reset()
                                                }
                                                PointerEventType.Move -> {
                                                    if (!first.pressed) {
                                                        val pos = first.position
                                                        if (curSettings.relativeMouseMode) {
                                                            if (!touchTracker.physicalMouseLastX.isNaN() && !touchTracker.physicalMouseLastY.isNaN()) {
                                                                val (dx, dy) = physicalDeltaAccumulator.accumulate(
                                                                    rawDx = pos.x - touchTracker.physicalMouseLastX,
                                                                    rawDy = pos.y - touchTracker.physicalMouseLastY,
                                                                    scale = curSettings.effectivePhysicalMouseScale
                                                                )
                                                                if (dx != 0 || dy != 0) {
                                                                    redBoxActivity?.moveRedBoxMouseRaw(dx, dy)
                                                                }
                                                            }
                                                            touchTracker.physicalMouseLastX = pos.x
                                                            touchTracker.physicalMouseLastY = pos.y
                                                        } else {
                                                            val w = latestTouchAreaWidth.value.coerceAtLeast(1f)
                                                            val h = latestTouchAreaHeight.value.coerceAtLeast(1f)
                                                            val normX = ((pos.x / w) * 32767f).toInt().coerceIn(0, 32767)
                                                            val normY = ((pos.y / h) * 32767f).toInt().coerceIn(0, 32767)
                                                            redBoxActivity?.moveRedBoxMouseAbsolute(normX, normY)
                                                        }
                                                    }
                                                }
                                                PointerEventType.Scroll -> {
                                                    // Compose scrollDelta.y is positive when scrolling down; invert to match Android AXIS_VSCROLL (+ = up)
                                                    val vTicks = MouseButtonBitmaskTracker.computeScrollTicks(
                                                        axisValue = -first.scrollDelta.y,
                                                        inverted = curSettings.invertScrollWheel
                                                    )
                                                    val hTicks = MouseButtonBitmaskTracker.computeScrollTicks(
                                                        axisValue = first.scrollDelta.x,
                                                        inverted = curSettings.invertScrollWheel
                                                    )
                                                    if (vTicks != 0 || hTicks != 0) {
                                                        redBoxActivity?.sendRedBoxMouseScroll(vTicks, hTicks)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                .pointerInteropFilter { event ->
                                    // ========================================================
                                    // RedBox v2.0 Dedicated Physical OTG / Bluetooth Mouse Path
                                    // Handles Left, Right, Middle, Side Back/Forward, Scroll,
                                    // Relative vs Absolute motion, and DPI scaling separately
                                    // from touchscreen fingers!
                                    // ========================================================
                                    if (PhysicalInputHelper.isPhysicalMouseEvent(event)) {
                                        when (event.actionMasked) {
                                            MotionEvent.ACTION_SCROLL -> {
                                                val vTicks = MouseButtonBitmaskTracker.computeScrollTicks(
                                                    axisValue = event.getAxisValue(MotionEvent.AXIS_VSCROLL),
                                                    inverted = inputSettings.invertScrollWheel
                                                )
                                                val hTicks = MouseButtonBitmaskTracker.computeScrollTicks(
                                                    axisValue = event.getAxisValue(MotionEvent.AXIS_HSCROLL),
                                                    inverted = inputSettings.invertScrollWheel
                                                )
                                                if (vTicks != 0 || hTicks != 0) {
                                                    redBoxActivity?.sendRedBoxMouseScroll(vTicks, hTicks)
                                                }
                                                return@pointerInteropFilter true
                                            }
                                            MotionEvent.ACTION_HOVER_ENTER -> {
                                                touchTracker.physicalMouseLastX = event.x
                                                touchTracker.physicalMouseLastY = event.y
                                                physicalDeltaAccumulator.reset()
                                                return@pointerInteropFilter true
                                            }
                                            MotionEvent.ACTION_HOVER_EXIT -> {
                                                touchTracker.physicalMouseLastX = Float.NaN
                                                touchTracker.physicalMouseLastY = Float.NaN
                                                physicalDeltaAccumulator.reset()
                                                return@pointerInteropFilter true
                                            }
                                            else -> {
                                                view.parent?.requestDisallowInterceptTouchEvent(true)
                                                if (pointerCaptureEnabled && activeSurfaceView?.hasPointerCapture() == false) {
                                                    try {
                                                        activeSurfaceView?.requestFocus()
                                                        activeSurfaceView?.requestPointerCapture()
                                                    } catch (_: Throwable) {
                                                    }
                                                }
                                                if (inputSettings.relativeMouseMode) {
                                                    if (!touchTracker.physicalMouseLastX.isNaN() && !touchTracker.physicalMouseLastY.isNaN()) {
                                                        val (dx, dy) = physicalDeltaAccumulator.accumulate(
                                                            rawDx = event.x - touchTracker.physicalMouseLastX,
                                                            rawDy = event.y - touchTracker.physicalMouseLastY,
                                                            scale = inputSettings.effectivePhysicalMouseScale
                                                        )
                                                        if (dx != 0 || dy != 0) {
                                                            redBoxActivity?.moveRedBoxMouseRaw(dx, dy)
                                                        }
                                                    }
                                                    touchTracker.physicalMouseLastX = event.x
                                                    touchTracker.physicalMouseLastY = event.y
                                                } else {
                                                    val normX = ((event.x / touchAreaWidth) * 32767f).toInt().coerceIn(0, 32767)
                                                    val normY = ((event.y / touchAreaHeight) * 32767f).toInt().coerceIn(0, 32767)
                                                    redBoxActivity?.moveRedBoxMouseAbsolute(normX, normY)
                                                }

                                                physicalMouseButtonTracker.update(
                                                    buttonState = event.buttonState,
                                                    actionMasked = event.actionMasked,
                                                    actionButton = event.actionButton
                                                ).forEach { (rawBtn, down) ->
                                                    dispatchMappedPhysicalButton(rawBtn, down)
                                                }
                                                return@pointerInteropFilter true
                                            }
                                        }
                                    }

                                    // ========================================================
                                    // Touchscreen Finger Path (separate Touch Sensitivity)
                                    // ========================================================
                                    if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && event.pointerCount == 2) {
                                        if (touchTracker.directTouchButtonHeld) {
                                            redBoxActivity?.sendRedBoxMouseButton(0, false)
                                            touchTracker.directTouchButtonHeld = false
                                        }
                                        redBoxActivity?.rightClickRedBoxMouse()
                                        touchTracker.touchActive = false
                                        return@pointerInteropFilter true
                                    }

                                    val nowMs = android.os.SystemClock.uptimeMillis()

                                    if (directTouchMode && !inputSettings.relativeMouseMode) {
                                        val normX = ((event.x / touchAreaWidth) * 32767f).toInt().coerceIn(0, 32767)
                                        val normY = ((event.y / touchAreaHeight) * 32767f).toInt().coerceIn(0, 32767)
                                        when (event.actionMasked) {
                                            MotionEvent.ACTION_DOWN -> {
                                                view.parent?.requestDisallowInterceptTouchEvent(true)
                                                touchTracker.virtualCursorX = normX.toFloat()
                                                touchTracker.virtualCursorY = normY.toFloat()
                                                touchTracker.lastMoveSendMs = nowMs
                                                redBoxActivity?.moveRedBoxMouseAbsolute(normX, normY)
                                                redBoxActivity?.sendRedBoxMouseButton(0, true)
                                                touchTracker.directTouchButtonHeld = true
                                                true
                                            }
                                            MotionEvent.ACTION_MOVE -> {
                                                view.parent?.requestDisallowInterceptTouchEvent(true)
                                                if (event.pointerCount == 1 && (nowMs - touchTracker.lastMoveSendMs >= 16L)) {
                                                    touchTracker.lastMoveSendMs = nowMs
                                                    touchTracker.virtualCursorX = normX.toFloat()
                                                    touchTracker.virtualCursorY = normY.toFloat()
                                                    redBoxActivity?.moveRedBoxMouseAbsolute(normX, normY)
                                                }
                                                true
                                            }
                                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                                if (touchTracker.directTouchButtonHeld) {
                                                    redBoxActivity?.moveRedBoxMouseAbsolute(normX, normY)
                                                    redBoxActivity?.sendRedBoxMouseButton(0, false)
                                                    touchTracker.directTouchButtonHeld = false
                                                }
                                                view.parent?.requestDisallowInterceptTouchEvent(false)
                                                true
                                            }
                                            else -> true
                                        }
                                    } else {
                                        when (event.actionMasked) {
                                            MotionEvent.ACTION_DOWN -> {
                                                view.parent?.requestDisallowInterceptTouchEvent(true)
                                                touchTracker.touchLastX = event.x
                                                touchTracker.touchLastY = event.y
                                                touchTracker.touchActive = true
                                                touchTracker.touchMoved = false
                                                touchDeltaAccumulator.reset()
                                                true
                                            }

                                            MotionEvent.ACTION_MOVE -> {
                                                view.parent?.requestDisallowInterceptTouchEvent(true)

                                                if (!touchTracker.touchActive) {
                                                    touchTracker.touchLastX = event.x
                                                    touchTracker.touchLastY = event.y
                                                    touchTracker.touchActive = true
                                                    return@pointerInteropFilter true
                                                }

                                                val totalDx = event.x - touchTracker.touchLastX
                                                val totalDy = event.y - touchTracker.touchLastY
                                                if (kotlin.math.abs(totalDx) > 0.5f || kotlin.math.abs(totalDy) > 0.5f) {
                                                    touchTracker.touchMoved = true
                                                    if (nowMs - touchTracker.lastMoveSendMs >= 16L) {
                                                        touchTracker.lastMoveSendMs = nowMs
                                                        touchTracker.touchLastX = event.x
                                                        touchTracker.touchLastY = event.y
                                                        val touchSens = inputSettings.touchSensitivity
                                                        if (vm.pointerMode == "Tablet" && !inputSettings.relativeMouseMode) {
                                                            // Smooth virtual trackpad over single lean usb-tablet
                                                            val scaleX = (32767f / touchAreaWidth) * touchSens * 1.4f
                                                            val scaleY = (32767f / touchAreaHeight) * touchSens * 1.4f
                                                            touchTracker.virtualCursorX = (touchTracker.virtualCursorX + totalDx * scaleX).coerceIn(0f, 32767f)
                                                            touchTracker.virtualCursorY = (touchTracker.virtualCursorY + totalDy * scaleY).coerceIn(0f, 32767f)
                                                            redBoxActivity?.moveRedBoxMouseAbsolute(
                                                                touchTracker.virtualCursorX.toInt(),
                                                                touchTracker.virtualCursorY.toInt()
                                                            )
                                                        } else {
                                                            val (dx, dy) = touchDeltaAccumulator.accumulate(
                                                                rawDx = totalDx,
                                                                rawDy = totalDy,
                                                                scale = touchSens * 1.5f
                                                            )
                                                            if (dx != 0 || dy != 0) {
                                                                redBoxActivity?.moveRedBoxMouseRaw(dx, dy)
                                                            }
                                                        }
                                                    }
                                                }
                                                true
                                            }

                                            MotionEvent.ACTION_UP -> {
                                                if (touchTracker.touchActive && !touchTracker.touchMoved) {
                                                    redBoxActivity?.clickRedBoxMouse()
                                                }
                                                touchTracker.touchActive = false
                                                touchTracker.touchMoved = false
                                                view.parent?.requestDisallowInterceptTouchEvent(false)
                                                true
                                            }

                                            MotionEvent.ACTION_CANCEL -> {
                                                touchTracker.touchActive = false
                                                touchTracker.touchMoved = false
                                                view.parent?.requestDisallowInterceptTouchEvent(false)
                                                true
                                            }

                                            else -> true
                                        }
                                    }
                                }
                        )
                    }
                }

                if (isFullscreen && !isInPipMode) {
                    RedBoxVmAnimatedToolbar(visible = showFullscreenToolbar) {
                        Card(
                            modifier = Modifier
                                .padding(top = 10.dp, start = 8.dp, end = 8.dp),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = Color(0xF20F131C)
                            ),
                            border = BorderStroke(1.dp, RedBoxGlassBorderGradient)
                        ) {
                            Row(
                                modifier = Modifier
                                    .horizontalScroll(rememberScrollState())
                                    .padding(
                                        horizontal = 6.dp,
                                        vertical = 4.dp
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                /*
                                 * Small RedBox identity mark.
                                 */
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 6.dp)
                                        .size(26.dp)
                                        .background(
                                            color = RedBoxCrimson,
                                            shape = RoundedCornerShape(8.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "R",
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }

                                toolbarEntries.filter { it.enabled }.forEach { entry ->
                                    when (entry.action) {
                                        VmToolbarAction.KEYS -> RedBoxToolbarButton(
                                            icon = "⌨",
                                            label = "Keys",
                                            onClick = { SDLActivity.showRedBoxKeyboard() }
                                        )

                                        VmToolbarAction.KEYS_BAR -> RedBoxToolbarButton(
                                            icon = "⌘",
                                            label = "PC Keys",
                                            active = showSpecialKeys,
                                            onClick = { showSpecialKeys = !showSpecialKeys }
                                        )

                                        VmToolbarAction.MOUSE -> RedBoxToolbarButton(
                                            icon = if (mouseModeEnabled) "●" else "○",
                                            label = if (mouseModeEnabled) "Mouse" else "Mouse Off",
                                            active = mouseModeEnabled,
                                            onClick = { mouseModeEnabled = !mouseModeEnabled }
                                        )

                                        VmToolbarAction.TOUCH_MODE -> RedBoxToolbarButton(
                                            icon = "👆",
                                            label = if (directTouchMode) "Touch" else "Trackpad",
                                            active = directTouchMode,
                                            onClick = {
                                                directTouchMode = !directTouchMode
                                                Toast.makeText(
                                                    redBoxContext,
                                                    if (directTouchMode) "Direct Touch (Tablet) active — 2-finger tap = Right Click"
                                                    else "Trackpad (Relative) active — 2-finger tap = Right Click",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        )

                                        VmToolbarAction.PAD -> RedBoxToolbarButton(
                                            icon = "🎮",
                                            label = "Pad",
                                            active = showGamepad,
                                            onClick = { showGamepad = !showGamepad }
                                        )

                                        VmToolbarAction.HUD -> RedBoxToolbarButton(
                                            icon = "📊",
                                            label = "HUD",
                                            active = showHud,
                                            onClick = { showHud = !showHud }
                                        )

                                        VmToolbarAction.SCALING -> Box {
                                            RedBoxToolbarButton(
                                                icon = "⛶",
                                                label = displayScaling,
                                                active = displayScaling != "Fill" || crtFilterMode != "Off",
                                                onClick = { showScalingMenu = true }
                                            )
                                            DropdownMenu(
                                                expanded = showScalingMenu,
                                                onDismissRequest = { showScalingMenu = false }
                                            ) {
                                                listOf("Fill", "Fit", "4:3", "16:9").forEach { mode ->
                                                    DropdownMenuItem(
                                                        text = { Text("Aspect: $mode") },
                                                        leadingIcon = {
                                                            if (displayScaling == mode) {
                                                                Icon(Icons.Filled.Check, contentDescription = null)
                                                            }
                                                        },
                                                        onClick = {
                                                            displayScaling = mode
                                                            showScalingMenu = false
                                                        }
                                                    )
                                                }
                                                HorizontalDivider()
                                                RgeShaderMode.entries.forEach { shader ->
                                                    DropdownMenuItem(
                                                        text = { Text("Shader: ${shader.label}") },
                                                        leadingIcon = {
                                                            if (selectedShaderMode == shader) {
                                                                Icon(Icons.Filled.Check, contentDescription = null)
                                                            }
                                                        },
                                                        onClick = {
                                                            applyShaderMode(shader)
                                                            crtFilterMode = if (shader.id >= 3) shader.shortLabel else "Off"
                                                            showScalingMenu = false
                                                        }
                                                    )
                                                }
                                            }
                                        }

                                        VmToolbarAction.CRT_FILTER -> Box {
                                            RedBoxToolbarButton(
                                                icon = "📺",
                                                label = if (selectedShaderMode == RgeShaderMode.STANDARD) "Shader" else selectedShaderMode.shortLabel,
                                                active = selectedShaderMode != RgeShaderMode.STANDARD,
                                                onClick = { showCrtMenu = true }
                                            )
                                            DropdownMenu(
                                                expanded = showCrtMenu,
                                                onDismissRequest = { showCrtMenu = false }
                                            ) {
                                                RgeShaderMode.entries.forEach { shader ->
                                                    DropdownMenuItem(
                                                        text = {
                                                            Column {
                                                                Text(shader.label, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                                                Text(shader.description, fontSize = 10.sp, color = RedBoxTextSecondary)
                                                            }
                                                        },
                                                        leadingIcon = {
                                                            if (selectedShaderMode == shader) {
                                                                Icon(Icons.Filled.Check, contentDescription = null, tint = RedBoxCyan)
                                                            }
                                                        },
                                                        onClick = {
                                                            applyShaderMode(shader)
                                                            crtFilterMode = if (shader.id >= 3) shader.shortLabel else "Off"
                                                            showCrtMenu = false
                                                        }
                                                    )
                                                }
                                            }
                                        }

                                        VmToolbarAction.PAUSE -> RedBoxToolbarButton(
                                            icon = if (isVmPaused) "▶" else "⏸",
                                            label = if (isVmPaused) "Resume" else "Pause",
                                            active = isVmPaused,
                                            onClick = { redBoxActivity?.togglePauseRedBoxVm() }
                                        )

                                        VmToolbarAction.SNAPSHOTS -> RedBoxToolbarButton(
                                            icon = "🔖",
                                            label = "Snaps",
                                            active = liveSnapshots.isNotEmpty(),
                                            onClick = {
                                                redBoxActivity?.requestVmSnapshots()
                                                showSnapshotsDialog = true
                                            }
                                        )

                                        VmToolbarAction.CDROM -> RedBoxToolbarButton(
                                            icon = "💿",
                                            label = "CD-ROM",
                                            active = vm.isoImage.isNotBlank() || vm.driverIsoImage.isNotBlank(),
                                            onClick = { showCdRomDialog = true }
                                        )

                                        VmToolbarAction.MONITOR -> RedBoxToolbarButton(
                                            icon = ">_",
                                            label = "Monitor",
                                            onClick = { showMonitorDialog = true }
                                        )

                                        VmToolbarAction.SCREENSHOT -> RedBoxToolbarButton(
                                            icon = "📷",
                                            label = "Shot",
                                            onClick = { takeScreenshot() }
                                        )

                                        VmToolbarAction.RECORD -> RedBoxToolbarButton(
                                            icon = "⏺",
                                            label = if (isRecordingVideo) "Stop Rec" else "Rec",
                                            active = isRecordingVideo,
                                            danger = isRecordingVideo,
                                            onClick = { toggleVideoRecording() }
                                        )

                                        VmToolbarAction.PORTAL -> RedBoxToolbarButton(
                                            icon = "🌐",
                                            label = "Portal",
                                            active = isAirViewActive,
                                            onClick = {
                                                redBoxActivity?.ensurePortalRunning()
                                                showPortalDialog = true
                                            }
                                        )

                                        VmToolbarAction.PIP -> RedBoxToolbarButton(
                                            icon = "⧉",
                                            label = "PiP",
                                            onClick = {
                                                redBoxActivity?.enterVmPictureInPicture()
                                            }
                                        )

                                        VmToolbarAction.EXT_DISPLAY -> RedBoxToolbarButton(
                                            icon = "🖥",
                                            label = "Ext Disp",
                                            active = isExternalDisplayActive,
                                            onClick = {
                                                val msg = redBoxActivity?.toggleExternalMonitorMode() ?: "Unavailable"
                                                Toast.makeText(redBoxContext, msg, Toast.LENGTH_LONG).show()
                                            }
                                        )

                                        VmToolbarAction.POINTER_CAPTURE -> RedBoxToolbarButton(
                                            icon = "🖱",
                                            label = if (pointerCaptureEnabled) "Unlock" else "Lock Mouse",
                                            active = pointerCaptureEnabled,
                                            onClick = {
                                                pointerCaptureEnabled = !pointerCaptureEnabled
                                                Toast.makeText(
                                                    redBoxContext,
                                                    if (pointerCaptureEnabled) "Cursor Locked (1:1 Raw) · Press Ctrl+Alt to release"
                                                    else "Cursor Lock released",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        )

                                        VmToolbarAction.LOGS -> RedBoxToolbarButton(
                                            icon = "📜",
                                            label = "Logs",
                                            onClick = {
                                                refreshLiveLogs()
                                                showLogsDialog = true
                                            }
                                        )

                                        VmToolbarAction.FPS -> Box {
                                            RedBoxToolbarButton(
                                                icon = "FPS",
                                                label = if (preferredDisplayFps == 0) "FPS Auto" else "${preferredDisplayFps} FPS",
                                                onClick = { showFpsMenu = true }
                                            )
                                            DropdownMenu(
                                                expanded = showFpsMenu,
                                                onDismissRequest = { showFpsMenu = false }
                                            ) {
                                                listOf(0, 30, 60, 90, 120).forEach { fps ->
                                                    DropdownMenuItem(
                                                        text = { Text(if (fps == 0) "Auto (60 Hz)" else "$fps FPS (RGE Cap)") },
                                                        leadingIcon = {
                                                            if (preferredDisplayFps == fps) {
                                                                Icon(Icons.Filled.Check, contentDescription = null)
                                                            }
                                                        },
                                                        onClick = {
                                                            preferredDisplayFps = fps
                                                            redBoxActivity?.setRgeRefreshRate(fps)
                                                            showFpsMenu = false
                                                        }
                                                    )
                                                }
                                            }
                                        }

                                        VmToolbarAction.REFRESH -> RedBoxToolbarButton(
                                            icon = "↻",
                                            label = "Refresh",
                                            onClick = {
                                                displayRefreshRequest++
                                                Log.d("RedBoxDisplay", "Manual display refresh requested")
                                            }
                                        )

                                        VmToolbarAction.SETTINGS -> RedBoxToolbarButton(
                                            icon = "⚙",
                                            label = "Settings",
                                            onClick = { showRuntimeSettings = true }
                                        )

                                        VmToolbarAction.STOP -> RedBoxToolbarButton(
                                            icon = "⏹",
                                            label = "Stop",
                                            danger = true,
                                            onClick = { showShutdownConfirmation = true }
                                        )

                                        VmToolbarAction.BACK -> RedBoxToolbarButton(
                                            icon = "‹",
                                            label = "RedBox",
                                            onClick = onBack
                                        )

                                        VmToolbarAction.HIDE -> RedBoxToolbarButton(
                                            icon = "⌃",
                                            label = "Hide",
                                            onClick = { showFullscreenToolbar = false }
                                        )
                                    }
                                }

                                // Always keep a Customize button accessible on the toolbar
                                RedBoxToolbarButton(
                                    icon = "✎",
                                    label = "Edit Bar",
                                    onClick = { showCustomizeToolbarDialog = true }
                                )
                            }
                        }
                    }
                    if (!showFullscreenToolbar) {
                        Card(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 8.dp)
                                .clickable {
                                    showFullscreenToolbar = true
                                },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = Color(0xF00F131C)
                            ),
                            border = BorderStroke(1.dp, RedBoxGlassBorderGradient)
                        ) {
                            Row(
                                modifier = Modifier.padding(
                                    horizontal = 12.dp,
                                    vertical = 6.dp
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(RedBoxStatusOnline)
                                )

                                Text(
                                    text = "${vm.name} • RUNNING",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    letterSpacing = 0.5.sp
                                )

                                Text(
                                    text = "▾",
                                    color = RedBoxTextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }

                if (isExternalDisplayActive && !isInPipMode) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        shape = RoundedCornerShape(24.dp),
                        color = Color(0xCC0D1422),
                        border = BorderStroke(1.2.dp, RedBoxLiquidGlassRimBrush)
                    ) {
                        Column(
                            modifier = Modifier.padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.DesktopWindows, null, tint = RedBoxCyan, modifier = Modifier.size(34.dp))
                            Text(
                                text = "External Monitor Desktop Active",
                                color = Color.White,
                                fontWeight = FontWeight.Black,
                                fontSize = 15.sp
                            )
                            Text(
                                text = "This screen is now a full-size trackpad.\nSlide to move · Tap = Click · 2-Finger Tap = Right Click",
                                color = Color(0xFFB7C4DA),
                                fontSize = 11.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = {
                                    val msg = redBoxActivity?.toggleExternalMonitorMode() ?: ""
                                    if (msg.isNotBlank()) Toast.makeText(redBoxContext, msg, Toast.LENGTH_SHORT).show()
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = RedBoxCrimson)
                            ) {
                                Text("Return Display to This Screen", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                if (showGamepad && !isInPipMode) {
                    RedBoxOnScreenGamepad(
                        onKey = { keyCode, down ->
                            redBoxActivity?.sendRedBoxKeyboardKey(keyCode, down)
                        }
                    )
                }

                if (showHud && !isInPipMode) {
                    RedBoxPerformanceHud(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = 12.dp, top = if (isFullscreen) 64.dp else 12.dp),
                        vm = vm,
                        fps = currentFps,
                        rgeLiveFps = rgeLiveFps,
                        guestWidth = rgeGuestWidth,
                        guestHeight = rgeGuestHeight,
                        rgeGpuActive = rgeGpuActive,
                        rgeGpuName = rgeGpuName,
                        rgeGpuSwapCount = rgeGpuSwapCount,
                        effectiveRamMb = effectiveRamMb,
                        effectiveTcgMb = effectiveTcgMb,
                        below4gMb = below4gMb,
                        above4gMb = above4gMb,
                        ramClamped = ramClamped,
                        fpsHistory = fpsHistory,
                        batteryTempTenths = batteryTempTenths,
                        thermalStatus = thermalStatus,
                        uptimeSeconds = uptimeSeconds,
                        onClose = { showHud = false }
                    )
                }

                if (showSpecialKeys && !isInPipMode) {
                    RedBoxSpecialKeysBar(
                        modifier = Modifier.align(Alignment.BottomCenter),
                        onKey = { keyCode, down ->
                            redBoxActivity?.sendRedBoxKeyboardKey(keyCode, down)
                        },
                        onKeyCombo = { combo -> sendKeyCombo(combo) },
                        onTypeText = { text -> redBoxActivity?.typeRedBoxText(text) },
                        onClose = { showSpecialKeys = false }
                    )
                }

                if (isRecordingVideo && !isInPipMode) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(end = 12.dp, top = if (isFullscreen) 64.dp else 12.dp)
                            .clickable { toggleVideoRecording() },
                        shape = RoundedCornerShape(50),
                        color = Color(0xE6C62828),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                            )
                            Text(
                                text = "REC ${RedBoxRecorderSpecHelper.formatDuration(recordingElapsedSec)} · Tap to Stop",
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }

                if ((isVmPaused || isSandboxSession || isAirViewActive) && !isInPipMode) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 12.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isVmPaused) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color(0xCCFF9800),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)),
                                modifier = Modifier.clickable { redBoxActivity?.togglePauseRedBoxVm() }
                            ) {
                                Text(
                                    text = "⏸ PAUSED — Tap to Resume",
                                    color = Color.Black,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                        if (isSandboxSession) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color(0xCC00BCD4),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f))
                            ) {
                                Text(
                                    text = "🛡 SANDBOX (No Disk Writes)",
                                    color = Color.Black,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                        if (isAirViewActive) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color(0xCC0E7D46),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                                modifier = Modifier.clickable { showPortalDialog = true }
                            ) {
                                Text(
                                    text = "📡 AIRVIEW LIVE",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                if (showShutdownConfirmation) {
                    AlertDialog(
                        onDismissRequest = { showShutdownConfirmation = false },
                        shape = RoundedCornerShape(22.dp),
                        containerColor = RedBoxSurface,
                        tonalElevation = 16.dp,
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.PowerSettingsNew,
                                    contentDescription = null,
                                    tint = RedBoxCrimson,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "VM Power Controls",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 18.sp,
                                    color = RedBoxTextPrimary
                                )
                            }
                        },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Choose a power action for '${vm.name}':",
                                    color = RedBoxTextSecondary,
                                    fontSize = 13.sp
                                )
                                Button(
                                    onClick = {
                                        showShutdownConfirmation = false
                                        redBoxActivity?.sendAcpiPowerdownRedBoxVm()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = RedBoxCyan)
                                ) {
                                    Text("ACPI Graceful Shutdown (Safe OS Exit)", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color.Black)
                                }
                                OutlinedButton(
                                    onClick = {
                                        showShutdownConfirmation = false
                                        redBoxActivity?.togglePauseRedBoxVm()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(if (isVmPaused) "Resume VM" else "Pause VM (Freeze CPU)", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        showShutdownConfirmation = false
                                        redBoxActivity?.hardResetRedBoxVm()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Hard Reboot (Reset PC)", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                }
                                Button(
                                    onClick = {
                                        showShutdownConfirmation = false
                                        onStop()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = RedBoxCrimson)
                                ) {
                                    Text("Force Power Off", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color.White)
                                }
                            }
                        },
                        confirmButton = {},
                        dismissButton = {
                            TextButton(onClick = { showShutdownConfirmation = false }) {
                                Text("CANCEL", color = RedBoxTextSecondary, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                        }
                    )
                }
            }

            /*
             * Normal controls disappear in fullscreen, but the SDL display
             * above is untouched.
             */
            if (!isFullscreen) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp)
                ) {
                    Text(
                        text = "VM Controls",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = RedBoxTextPrimary
                    )

                    Spacer(
                        modifier = Modifier.height(9.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement =
                            Arrangement.spacedBy(9.dp)
                    ) {
                        VMControlCard(
                            modifier = Modifier.weight(1f),
                            icon = "⌨",
                            title = "Keyboard",
                            onClick = {
                                SDLActivity.showRedBoxKeyboard()
                            }
                        )

                        VMControlCard(
                            modifier = Modifier.weight(1f),
                            icon = if (mouseModeEnabled) "●" else "○",
                            title = if (mouseModeEnabled) "Mouse On" else "Mouse Off",
                            onClick = {
                                mouseModeEnabled = !mouseModeEnabled
                            }
                        )

                        VMControlCard(
                            modifier = Modifier.weight(1f),
                            icon = "⛶",
                            title = "Fullscreen",
                            onClick = {
                                isFullscreen = true
                            }
                        )

                        VMControlCard(
                            modifier = Modifier.weight(1f),
                            icon = "⚙",
                            title = "Settings",
                            onClick = {
                                showRuntimeSettings = true
                            }
                        )
                    }

                    Spacer(
                        modifier = Modifier.height(9.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        VMControlCard(
                            modifier = Modifier.weight(1f),
                            icon = "🎮",
                            title = if (showGamepad) "Gamepad: ON" else "Gamepad",
                            onClick = {
                                showGamepad = !showGamepad
                            }
                        )

                        VMControlCard(
                            modifier = Modifier.weight(1f),
                            icon = "📊",
                            title = if (showHud) "HUD: ON" else "Perf HUD",
                            onClick = {
                                showHud = !showHud
                            }
                        )

                        VMControlCard(
                            modifier = Modifier.weight(1f),
                            icon = "💿",
                            title = "CD-ROM",
                            onClick = {
                                showCdRomDialog = true
                            }
                        )
                    }

                    Spacer(
                        modifier = Modifier.height(9.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        VMControlCard(
                            modifier = Modifier.weight(1f),
                            icon = "📷",
                            title = "Screenshot",
                            onClick = {
                                takeScreenshot()
                            }
                        )

                        VMControlCard(
                            modifier = Modifier.weight(1f),
                            icon = if (isRecordingVideo) "⏹" else "⏺",
                            title = if (isRecordingVideo) "Stop REC" else "Record MP4",
                            onClick = {
                                toggleVideoRecording()
                            }
                        )

                        VMControlCard(
                            modifier = Modifier.weight(1f),
                            icon = "📜",
                            title = "Live Logs",
                            onClick = {
                                refreshLiveLogs()
                                showLogsDialog = true
                            }
                        )
                    }

                    Spacer(
                        modifier = Modifier.height(14.dp)
                    )

                    Button(
                        onClick = { showShutdownConfirmation = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RedBoxCrimson
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = Color.White
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "SHUTDOWN VIRTUAL MACHINE",
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp,
                            letterSpacing = 1.sp,
                            color = Color.White
                        )
                    }

                    Spacer(
                        modifier = Modifier.height(9.dp)
                    )

                    OutlinedButton(
                        onClick = onBack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape =
                            androidx.compose.foundation.shape.RoundedCornerShape(
                                18.dp
                            )
                    ) {
                        Text("Back")
                    }
                }
            }
        }
    }
}

@Composable
private fun RedBoxToolbarButton(
    icon: String,
    label: String,
    active: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val vector = when (label) {
        "Keys" -> Icons.Filled.Keyboard
        "PC Keys" -> Icons.Filled.KeyboardCommandKey
        "Mouse", "Mouse Off" -> Icons.Filled.Mouse
        "Touch", "Trackpad" -> Icons.Filled.TouchApp
        "Pad" -> Icons.Filled.SportsEsports
        "HUD" -> Icons.Filled.Speed
        "Fill", "Fit", "4:3", "16:9" -> Icons.Filled.AspectRatio
        "CRT", "CRT On", "Shader", "GPU", "Sharp", "Pixel", "Amber", "Green" -> Icons.Filled.AutoFixHigh
        "Pause" -> Icons.Filled.Pause
        "Resume" -> Icons.Filled.PlayArrow
        "Snaps" -> Icons.Filled.Bookmarks
        "Monitor" -> Icons.Filled.Code
        "CD-ROM" -> Icons.Filled.Album
        "Shot" -> Icons.Filled.CameraAlt
        "Rec", "Stop Rec" -> Icons.Filled.Videocam
        "Portal" -> Icons.Filled.Hub
        "PiP" -> Icons.Filled.PictureInPictureAlt
        "Ext Disp" -> Icons.Filled.DesktopWindows
        "Lock Mouse", "Unlock" -> Icons.Filled.AdsClick
        "Logs" -> Icons.Filled.Terminal
        "Edit Bar" -> Icons.Filled.Edit
        "Settings" -> Icons.Filled.Settings
        "Refresh" -> Icons.Filled.Refresh
        "FPS Auto", "30 FPS", "60 FPS", "90 FPS", "120 FPS" -> Icons.Filled.Tune
        "RedBox" -> Icons.Filled.ArrowBack
        "Hide" -> Icons.Filled.KeyboardArrowUp
        "Stop" -> Icons.Filled.Close
        else -> Icons.Filled.Tune
    }
    val buttonBg = when {
        danger -> Color(0xFF4A0E17)
        active -> Color(0xFF6E2332)
        else -> Color(0xFF1E2330)
    }
    val iconTint = when {
        danger -> Color(0xFFFF5268)
        active -> Color(0xFFFF9EAB)
        else -> Color.White
    }
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            color = buttonBg,
            border = BorderStroke(1.dp, if (danger) Color(0x66FF2A42) else Color(0x18FFFFFF))
        ) {
            Box(Modifier.padding(8.dp), contentAlignment = Alignment.Center) {
                Icon(
                    vector,
                    contentDescription = label,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            color = if (danger) Color(0xFFFF8A99) else Color(0xFFC5CEE0),
            fontSize = 9.sp,
            fontWeight = if (active || danger) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun VMControlCard(
    modifier: Modifier,
    icon: String,
    title: String,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier
            .clickable(onClick = onClick),
        shape =
            androidx.compose.foundation.shape.RoundedCornerShape(
                16.dp
            ),
        colors = CardDefaults.cardColors(
            containerColor = RedBoxSurface
        ),
        border = BorderStroke(1.dp, RedBoxCardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 13.dp),
            horizontalAlignment =
                Alignment.CenterHorizontally
        ) {
            Text(
                text = icon,
                fontSize = 20.sp,
                color =
                    MaterialTheme.colorScheme.primary
            )

            Spacer(
                modifier = Modifier.height(6.dp)
            )

            Text(
                text = title,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = RedBoxTextPrimary
            )
        }
    }
}

// Kept outside ColumnScope so Compose selects the correct AnimatedVisibility overload.
@Composable
private fun RedBoxVmAnimatedToolbar(
    visible: Boolean,
    content: @Composable () -> Unit
) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = tween(230)) + scaleIn(initialScale = 0.92f),
            exit = fadeOut(animationSpec = tween(170)) + scaleOut(targetScale = 0.92f)
        ) {
            content()
        }
    }
}
