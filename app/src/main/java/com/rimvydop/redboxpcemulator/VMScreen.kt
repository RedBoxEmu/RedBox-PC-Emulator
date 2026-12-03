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
import com.rimvydop.redboxpcemulator.ui.theme.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VMScreen(
    vm: VMModel,
    darkTheme: Boolean = true,
    themePack: RedBoxThemePack = RedBoxThemePack.DEFAULT,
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

    // RedBox v0.2.1 - increments whenever the user requests a display refresh.
    var displayRefreshRequest by remember {
        mutableStateOf(0)
    }

    var preferredDisplayFps by remember { mutableStateOf(0) }
    var showFpsMenu by remember { mutableStateOf(false) }
    var showShutdownConfirmation by remember { mutableStateOf(false) }

    // v1.2.0: On-screen Gamepad and Performance Telemetry HUD
    var showGamepad by remember { mutableStateOf(false) }
    var showHud by remember { mutableStateOf(false) }
    var currentFps by remember { mutableStateOf(60) }
    var frameCount by remember { mutableStateOf(0) }
    var lastFpsTime by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos {
                frameCount++
                val now = System.currentTimeMillis()
                val elapsed = now - lastFpsTime
                if (elapsed >= 1000) {
                    currentFps = (frameCount * 1000L / elapsed).toInt()
                    frameCount = 0
                    lastFpsTime = now
                }
            }
        }
    }

    /*
     * v0.2.0 Mouse Pointer v2
     *
     * The VM display now has an explicit mouse mode. When enabled, the
     * transparent Android input layer behaves like a laptop touchpad:
     * every finger-down starts a fresh relative movement sequence, so the
     * user can lift, reposition, and continue moving the guest pointer.
     */
    var mouseModeEnabled by remember {
        mutableStateOf(true)
    }

    /*
     * RedBox v0.2.1 - Mouse sensitivity.
     * Normal (1.0x) preserves the v0.2.0 mouse behavior.
     */
    var mouseSensitivity by remember {
        mutableStateOf(1.0f)
    }

    /*
     * Mouse v4 - Stage 2:
     * Keep relative-touch state across Compose recompositions.
     * The previous implementation used ordinary local variables inside the
     * display Box; those could reset while a swipe was still active.
     */
    var touchLastX by remember {
        mutableStateOf(0f)
    }
    var touchLastY by remember {
        mutableStateOf(0f)
    }
    var touchActive by remember {
        mutableStateOf(false)
    }
    var touchMoved by remember {
        mutableStateOf(false)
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
                        Spacer(modifier = Modifier.height(12.dp))

                        Text(
                            text = "Mouse sensitivity",
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "Low" to 0.6f,
                                "Normal" to 1.0f,
                                "High" to 1.6f
                            ).forEach { (label, value) ->
                                if (mouseSensitivity == value) {
                                    Button(
                                        onClick = { mouseSensitivity = value },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(label, fontSize = 11.sp)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { mouseSensitivity = value },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(label, fontSize = 11.sp)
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
                            text = "Changes are saved to your VM profile immediately. Restart the VM to boot or access the newly attached disc inside the guest.",
                            fontSize = 11.sp,
                            color = RedBoxTextSecondary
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
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .height(430.dp)
                            .padding(
                                start = 14.dp,
                                end = 14.dp,
                                top = 14.dp
                            )
                    }
            ) {
                VMDisplay(
                    refreshRequest = displayRefreshRequest,
                    preferredFrameRate = preferredDisplayFps,
                    isRge = vm.graphicsEngine == "RGE",
                    onSurfaceViewReady = { sv ->
                        activeSurfaceView = sv
                    },
                    modifier =
                        if (isFullscreen) {
                            Modifier
                                .fillMaxSize()
                                .align(Alignment.Center)
                        } else {
                            Modifier.fillMaxSize()
                        },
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

                /*
                 * Mouse v4 - Stage 2: relative touchpad input.
                 *
                 * RedBox runs QEMU/SDL in the isolated :qemu process, so the
                 * UI-process SDL touch callback cannot move the guest pointer.
                 * This layer therefore translates Android finger movement into
                 * relative deltas and sends those deltas through RedBox's
                 * existing IPC/native QEMU mouse path.
                 *
                 * Important stability change from the old implementation:
                 * touch state is Compose state remembered across recompositions,
                 * rather than local variables recreated whenever this Box
                 * recomposes (for example when the toolbar changes).
                 */
                if (mouseModeEnabled) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInteropFilter { event ->
                                when (event.actionMasked) {
                                    MotionEvent.ACTION_DOWN -> {
                                        view.parent?.requestDisallowInterceptTouchEvent(true)
                                        touchLastX = event.x
                                        touchLastY = event.y
                                        touchActive = true
                                        touchMoved = false
                                        true
                                    }

                                    MotionEvent.ACTION_MOVE -> {
                                        view.parent?.requestDisallowInterceptTouchEvent(true)

                                        if (!touchActive) {
                                            touchLastX = event.x
                                            touchLastY = event.y
                                            touchActive = true
                                            return@pointerInteropFilter true
                                        }

                                        for (historyIndex in 0 until event.historySize) {
                                            val historicalX =
                                                event.getHistoricalX(historyIndex)
                                            val historicalY =
                                                event.getHistoricalY(historyIndex)

                                            val dx = historicalX - touchLastX
                                            val dy = historicalY - touchLastY

                                            if (dx != 0f || dy != 0f) {
                                                touchMoved = true
                                                redBoxActivity?.moveRedBoxMouse(dx * mouseSensitivity, dy * mouseSensitivity)
                                            }

                                            touchLastX = historicalX
                                            touchLastY = historicalY
                                        }

                                        val dx = event.x - touchLastX
                                        val dy = event.y - touchLastY

                                        if (dx != 0f || dy != 0f) {
                                            touchMoved = true
                                            redBoxActivity?.moveRedBoxMouse(dx * mouseSensitivity, dy * mouseSensitivity)
                                        }

                                        touchLastX = event.x
                                        touchLastY = event.y
                                        true
                                    }

                                    MotionEvent.ACTION_UP -> {
                                        // A short tap acts as a left click; a swipe only moves the pointer.
                                        if (touchActive && !touchMoved) {
                                            redBoxActivity?.clickRedBoxMouse()
                                        }
                                        touchActive = false
                                        touchMoved = false
                                        view.parent?.requestDisallowInterceptTouchEvent(false)
                                        true
                                    }

                                    MotionEvent.ACTION_CANCEL -> {
                                        touchActive = false
                                        touchMoved = false
                                        view.parent?.requestDisallowInterceptTouchEvent(false)
                                        true
                                    }

                                    else -> true
                                }
                            }
                    )
                }

                if (isFullscreen) {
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

                                        VmToolbarAction.MOUSE -> RedBoxToolbarButton(
                                            icon = if (mouseModeEnabled) "●" else "○",
                                            label = if (mouseModeEnabled) "Mouse" else "Mouse Off",
                                            active = mouseModeEnabled,
                                            onClick = { mouseModeEnabled = !mouseModeEnabled }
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

                                        VmToolbarAction.CDROM -> RedBoxToolbarButton(
                                            icon = "💿",
                                            label = "CD-ROM",
                                            active = vm.isoImage.isNotBlank() || vm.driverIsoImage.isNotBlank(),
                                            onClick = { showCdRomDialog = true }
                                        )

                                        VmToolbarAction.SCREENSHOT -> RedBoxToolbarButton(
                                            icon = "📷",
                                            label = "Shot",
                                            onClick = { takeScreenshot() }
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
                                                        text = { Text(if (fps == 0) "Auto (system)" else "$fps FPS") },
                                                        leadingIcon = {
                                                            if (preferredDisplayFps == fps) {
                                                                Icon(Icons.Filled.Check, contentDescription = null)
                                                            }
                                                        },
                                                        onClick = {
                                                            preferredDisplayFps = fps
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

                if (showGamepad) {
                    RedBoxOnScreenGamepad(
                        onKey = { keyCode, down ->
                            redBoxActivity?.sendRedBoxKeyboardKey(keyCode, down)
                        }
                    )
                }

                if (showHud) {
                    RedBoxPerformanceHud(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = 12.dp, top = if (isFullscreen) 64.dp else 12.dp),
                        vm = vm,
                        fps = currentFps,
                        onClose = { showHud = false }
                    )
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
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = null,
                                    tint = RedBoxCrimson,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Shutdown Machine?",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 18.sp,
                                    color = RedBoxTextPrimary
                                )
                            }
                        },
                        text = {
                            Text(
                                text = "Request ACPI shutdown for '${vm.name}'? Make sure guest work has been saved.",
                                color = RedBoxTextSecondary,
                                fontSize = 13.sp
                            )
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    showShutdownConfirmation = false
                                    onStop()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = RedBoxCrimson),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("SHUTDOWN", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                        },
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
                            icon = "📜",
                            title = "Live Logs",
                            onClick = {
                                refreshLiveLogs()
                                showLogsDialog = true
                            }
                        )

                        VMControlCard(
                            modifier = Modifier.weight(1f),
                            icon = "✎",
                            title = "Edit Toolbar",
                            onClick = {
                                showCustomizeToolbarDialog = true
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
        "Mouse", "Mouse Off" -> Icons.Filled.Mouse
        "Pad" -> Icons.Filled.SportsEsports
        "HUD" -> Icons.Filled.Speed
        "CD-ROM" -> Icons.Filled.Album
        "Shot" -> Icons.Filled.CameraAlt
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
