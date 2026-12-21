package com.rimvydop.redboxpcemulator

import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.util.Log
import android.view.Surface
import android.graphics.PixelFormat
import com.rimvydop.redboxpcemulator.rge.RedBoxGfx
import org.libsdl.app.SDL
import org.libsdl.app.SDLActivity
import org.libsdl.app.SDLAudioManager
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class QemuService : Service() {

    companion object {
        private const val TAG = "RedBoxQemuService"
        private const val VM_NOTIFICATION_CHANNEL_ID = "redbox_vm_session"
        private const val VM_NOTIFICATION_ID = 2001
        const val ACTION_NOTIF_PAUSE_RESUME = "com.rimvydop.redboxpcemulator.ACTION_NOTIF_PAUSE_RESUME"
        const val ACTION_NOTIF_STOP = "com.rimvydop.redboxpcemulator.ACTION_NOTIF_STOP"
    }

    @Volatile
    private var nativeLoadState: RedBoxNativeLoadState = RedBoxNativeLoadState()

    private val qmpExecutor =
        Executors.newSingleThreadExecutor()

    @Volatile
    private var qmpClient: RedBoxQmpClient? = null

    @Volatile
    private var currentVmName: String = "Virtual Machine"

    @Volatile
    private var currentSandboxMode: Boolean = false

    @Volatile
    private var isVmPaused: Boolean = false

    @Volatile
    private var activeReplyMessenger: Messenger? = null

    @Volatile
    private var notificationReceiverRegistered: Boolean = false

    private val vmNotificationActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_NOTIF_PAUSE_RESUME -> handleNotificationPauseResume()
                ACTION_NOTIF_STOP -> handleNotificationStop()
            }
        }
    }

    private val limboFileDescriptors =
        mutableMapOf<Int, ParcelFileDescriptor>()

    private val qemuExecutor =
        Executors.newSingleThreadExecutor()

    private val qemuProcessActive =
        AtomicBoolean(false)

    @Volatile
    private var currentGraphicsEngine: String = "RGE"

    @Volatile
    private var userRequestedRgeFps: Int = 0

    // Last Surface received from the UI process (main-thread only).
    private var lastSurface: Surface? = null

    // Surface currently owned by the RGE native renderer (main-thread only).
    private var rgeSurface: Surface? = null

    /*
     * Native QEMU bridge.
     *
     * The C++ wrappers forward these calls to the existing
     * RedBox QEMU implementation.
     */
    private external fun nativeQemuStart(
        ramMb: Int,
        cpuCores: Int,
        diskUri: String,
        diskImageName: String,
        isoUri: String,
        driverIsoUri: String,
        sharedDiskUri: String,
        sharedDiskImageName: String,
        sharedFolderEnabled: Boolean,
        cpuModel: String,
        cpuFlags: String,
        tcgCacheMb: Int,
        multiThreadedTcg: Boolean,
        machineType: String,
        diskInterface: String,
        displayAdapter: String,
        threeDAcceleration: Boolean,
        networkEnabled: Boolean,
        networkAdapter: String,
        networkMode: String,
        qemuParams: String,
        biosDate: String,
        soundCard: String,
        bootPriority: String,
        firmwareMode: String
    ): String

    private external fun nativeQemuStop(): Boolean

    private external fun nativeConfigureNetwork(
        resolvConfPath: String
    )

    private external fun nativeConfigureV14Performance(
        usbController: String,
        pointerMode: String,
        disableHpet: Boolean,
        virtioIoThread: Boolean,
        bigCorePinning: Boolean,
        portForwards: String
    )

    private external fun nativeConfigureV15Hardware(
        displayResolution: String,
        vramMb: Int,
        diskCacheMode: String,
        bootMenu: Boolean,
        virtioBalloon: Boolean,
        usbDriveUri: String,
        usbDriveName: String
    )

    private external fun nativeConfigureV20Engine(
        qmpSocketPath: String,
        sandboxMode: Boolean,
        floppyUri: String,
        floppyName: String,
        sharedFolderMode: String,
        enableKvm: Boolean,
        uefiVarsPath: String,
        architecture: String
    )

    private external fun nativeQemuPowerdown(): Boolean

    private external fun nativeQemuReset(): Boolean

    // Part 2M.3: mouse input must execute inside the isolated :qemu process.
    private external fun nativeQemuMouseMove(
        deltaX: Int,
        deltaY: Int
    ): Boolean

    private external fun nativeQemuMouseAbs(
        xNorm: Int,
        yNorm: Int
    ): Boolean

    private external fun nativeQemuMouseButton(
        button: Int,
        down: Boolean
    ): Boolean

    private external fun nativeQemuKeyboardKey(
        androidKeyCode: Int,
        down: Boolean
    ): Boolean

    /*
     * Display Surface bridge for the isolated :qemu process.
     *
     * The Surface originates in MainActivity/VMDisplay and is sent through
     * Messenger. QEMU/SDL must receive it in this process because the native
     * QEMU library is loaded here.
     */
    private external fun nativeSetDisplaySurface(
        surface: Surface?
    )

    /*
     * Messenger messages arrive here.
     *
     * IMPORTANT:
     * QEMU itself runs on qemuExecutor, not Android's main thread.
     */
    private val incomingHandler =
        object : Handler(Looper.getMainLooper()) {

            override fun handleMessage(message: Message) {
                when (message.what) {

                    QemuIpc.MSG_START_VM -> {
                        Log.d(
                            TAG,
                            "MSG_START_VM received in :qemu process. PID=${android.os.Process.myPid()}"
                        )

                        if (!qemuProcessActive.compareAndSet(false, true)) {
                            sendStatus(
                                message.replyTo,
                                QemuIpc.MSG_VM_ERROR,
                                "QEMU VM is already running"
                            )
                            return
                        }

                        val loadState = RedBoxNativeLoader.ensureServiceLibrariesLoaded()
                        nativeLoadState = loadState
                        if (!loadState.isCoreReady || !loadState.isQemuReady) {
                            qemuProcessActive.set(false)
                            val failureMsg = "Native library initialization failed (${loadState.failedLibrary ?: "unknown"}): ${loadState.userFacingReason()}"
                            Log.e(TAG, loadState.diagnosticSummary())
                            sendStatus(
                                message.replyTo,
                                QemuIpc.MSG_VM_ERROR,
                                failureMsg
                            )
                            return
                        }

                        val data =
                            Bundle(message.data)

                        val requestedEngine =
                            data.getString("graphics_engine", "RGE") ?: "RGE"
                        val requestedAdapter =
                            data.getString(QemuIpc.KEY_DISPLAY_ADAPTER, "Standard VGA") ?: "Standard VGA"
                        val requested3D =
                            data.getBoolean("three_d_acceleration", false) &&
                                (requestedAdapter == "VirtIO VGA" || requestedAdapter == "VirtIO GPU (PCI)")
                        // VirGL 3D requires SDL OpenGL ES + libvirglrenderer; all 2D/VGA/SVGA/VirtIO-2D run RGE v3.0 GPU
                        currentGraphicsEngine = if (requested3D) "SDL" else requestedEngine

                        // A Surface may have arrived before MSG_START_VM; give it
                        // to the backend selected for this VM.
                        lastSurface?.let { pending ->
                            if (pending.isValid) {
                                try {
                                    if (currentGraphicsEngine == "RGE") {
                                        rgeSurface = pending
                                    } else {
                                        SDLActivity.setRedBoxRemoteSurface(pending)
                                    }
                                    nativeSetDisplaySurface(pending)
                                } catch (error: Throwable) {
                                    Log.w(TAG, "Could not re-register pending Surface", error)
                                }
                            }
                        }

                        Log.i(TAG, "Graphics engine for this VM: $currentGraphicsEngine")

                        val replyTo =
                            message.replyTo

                        sendStatus(
                            replyTo,
                            QemuIpc.MSG_VM_STARTING,
                            "Starting QEMU in isolated process"
                        )

                        qemuExecutor.execute {
                            try {
                                val ramMb =
                                    data.getInt(
                                        QemuIpc.KEY_RAM_MB,
                                        512
                                    )

                                val cpuCores =
                                    data.getInt(
                                        QemuIpc.KEY_CPU_CORES,
                                        1
                                    )

                                val diskUri =
                                    data.getString(
                                        "disk_uri",
                                        ""
                                    )

                                val diskImageName =
                                    data.getString(
                                        QemuIpc.KEY_DISK_IMAGE_NAME,
                                        ""
                                    )

                                val isoUri =
                                    data.getString(
                                        "iso_uri",
                                        ""
                                    )

                                val driverIsoUri =
                                    data.getString(
                                        "driver_iso_uri",
                                        ""
                                    )

                                val sharedDiskUri =
                                    data.getString(
                                        "shared_disk_uri",
                                        ""
                                    )

                                val sharedDiskImageName =
                                    data.getString(
                                        QemuIpc.KEY_SHARED_DISK_IMAGE_NAME,
                                        ""
                                    )

                                val sharedFolderEnabled =
                                    data.getBoolean(
                                        QemuIpc.KEY_SHARED_FOLDER_ENABLED,
                                        false
                                    )

                                val cpuModel =
                                    data.getString(
                                        QemuIpc.KEY_CPU_MODEL,
                                        "Default"
                                    )

                                val cpuFlags =
                                    data.getString(
                                        QemuIpc.KEY_CPU_FLAGS,
                                        ""
                                    )

                                val tcgCacheMb =
                                    data.getInt(
                                        QemuIpc.KEY_TCG_CACHE_MB,
                                        256
                                    )

                                val multiThreadedTcg =
                                    data.getBoolean(
                                        QemuIpc.KEY_MULTI_THREADED_TCG,
                                        true
                                    )

                                val machineType =
                                    data.getString(
                                        QemuIpc.KEY_MACHINE_TYPE,
                                        "pc"
                                    )

                                val diskInterface =
                                    data.getString(
                                        QemuIpc.KEY_DISK_INTERFACE,
                                        "AHCI"
                                    )

                                val displayAdapter =
                                    data.getString(
                                        QemuIpc.KEY_DISPLAY_ADAPTER,
                                        "Standard VGA"
                                    )

                                val networkEnabled =
                                    data.getBoolean(
                                        QemuIpc.KEY_NETWORK_ENABLED,
                                        true
                                    )

                                val networkAdapter =
                                    data.getString(
                                        QemuIpc.KEY_NETWORK_ADAPTER,
                                        "Realtek RTL8139"
                                    )

                                val networkMode =
                                    data.getString(
                                        QemuIpc.KEY_NETWORK_MODE,
                                        "User (NAT)"
                                    )

                                val qemuParams =
                                    data.getString(
                                        QemuIpc.KEY_QEMU_PARAMS,
                                        ""
                                    ) ?: ""

                                val graphicsEngine = currentGraphicsEngine

                                val effectiveQemuParams =
                                    if (graphicsEngine == "RGE" && !qemuParams.contains("-display")) {
                                        if (qemuParams.isBlank()) "-display rge" else "$qemuParams -display rge"
                                    } else {
                                        qemuParams
                                    }

                                val biosDate =
                                    data.getString(
                                        QemuIpc.KEY_BIOS_DATE,
                                        "Default"
                                    )

                                val soundCard =
                                    data.getString(
                                        QemuIpc.KEY_SOUND_CARD,
                                        "Intel HDA"
                                    )

                                val bootPriority =
                                    data.getString(
                                        "boot_priority",
                                        "Hard Disk First"
                                    )

                                val firmwareMode =
                                    data.getString(
                                        "firmware_mode",
                                        "Legacy BIOS"
                                    )

                                val threeDAcceleration =
                                    data.getBoolean(
                                        "three_d_acceleration",
                                        false
                                    ) && (displayAdapter == "VirtIO VGA" || displayAdapter == "VirtIO GPU (PCI)")

                                val highPriority =
                                    data.getBoolean(
                                        "high_priority",
                                        true
                                    )

                                val usbController =
                                    data.getString(QemuIpc.KEY_USB_CONTROLLER, "XHCI") ?: "XHCI"
                                val pointerMode =
                                    data.getString(QemuIpc.KEY_POINTER_MODE, "Tablet") ?: "Tablet"
                                val disableHpet =
                                    data.getBoolean(QemuIpc.KEY_DISABLE_HPET, false)
                                val virtioIoThread =
                                    data.getBoolean(QemuIpc.KEY_VIRTIO_IOTHREAD, false)
                                val bigCorePinning =
                                    data.getBoolean(QemuIpc.KEY_BIG_CORE_PINNING, true)
                                val portForwards =
                                    data.getString(QemuIpc.KEY_PORT_FORWARDS, "") ?: ""

                                val displayResolution =
                                    data.getString(QemuIpc.KEY_DISPLAY_RESOLUTION, "Auto") ?: "Auto"
                                val vramMb =
                                    data.getInt(QemuIpc.KEY_VRAM_MB, 32)
                                val diskCacheMode =
                                    data.getString(QemuIpc.KEY_DISK_CACHE_MODE, "Writeback") ?: "Writeback"
                                val bootMenu =
                                    data.getBoolean(QemuIpc.KEY_BOOT_MENU, false)
                                val virtioBalloon =
                                    data.getBoolean(QemuIpc.KEY_VIRTIO_BALLOON, false)
                                val usbDriveUri =
                                    data.getString(QemuIpc.KEY_USB_DRIVE_URI, "") ?: ""
                                val usbDriveName =
                                    data.getString(QemuIpc.KEY_USB_DRIVE_NAME, "") ?: ""

                                // v2.0.0 Core Engine 2.0 options
                                val architecture =
                                    data.getString(QemuIpc.KEY_ARCHITECTURE, "x86_64") ?: "x86_64"
                                val vmName =
                                    data.getString(QemuIpc.KEY_VM_NAME, "Virtual Machine") ?: "Virtual Machine"
                                val sandboxMode =
                                    data.getBoolean(QemuIpc.KEY_SANDBOX_MODE, false)
                                val floppyUri =
                                    data.getString(QemuIpc.KEY_FLOPPY_URI, "") ?: ""
                                val floppyName =
                                    data.getString(QemuIpc.KEY_FLOPPY_NAME, "") ?: ""
                                val sharedFolderMode =
                                    data.getString(QemuIpc.KEY_SHARED_FOLDER_MODE, "VVFAT") ?: "VVFAT"
                                val enableKvm =
                                    data.getBoolean(QemuIpc.KEY_ENABLE_KVM, false)
                                val qmpSocketPath = File(filesDir, "redbox_qmp.sock").absolutePath

                                currentVmName = vmName
                                currentSandboxMode = sandboxMode
                                isVmPaused = false
                                activeReplyMessenger = replyTo
                                qmpClient?.close()
                                qmpClient = RedBoxQmpClient(qmpSocketPath)

                                postVmStatusNotification(vmName, paused = false, sandbox = sandboxMode)

                                // v1.4.2 Host Memory Safety Guard: prevents ZRAM swap lag and Android lmkd SIGKILL
                                val memInfo = ActivityManager.MemoryInfo()
                                val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                                activityManager?.getMemoryInfo(memInfo)
                                val hostTotalMb = (memInfo.totalMem / (1024L * 1024L)).toInt()
                                val hostAvailMb = (memInfo.availMem / (1024L * 1024L)).toInt()
                                val budget = RedBoxMemoryGuard.computeSafeBudget(
                                    requestedRamMb = ramMb,
                                    requestedTcgCacheMb = tcgCacheMb,
                                    hostTotalRamMb = hostTotalMb,
                                    hostAvailRamMb = hostAvailMb
                                )
                                val effectiveMachineForLayout = when {
                                    diskInterface == "NVMe" -> "q35"
                                    diskInterface == "IDE" && machineType == "q35" -> "pc"
                                    else -> machineType
                                }
                                val legacyPolicy = RedBoxLegacyX86Policy.resolveLaunchConfig(
                                    architecture = architecture,
                                    requestedRamMb = budget.effectiveRamMb,
                                    cpuModel = cpuModel,
                                    machineType = effectiveMachineForLayout,
                                    usbController = usbController,
                                    displayAdapter = displayAdapter,
                                    vramMb = vramMb
                                )
                                val effectiveRamMb = legacyPolicy.effectiveRamMb
                                val effectiveCpuModel = legacyPolicy.effectiveCpuModel
                                val effectiveUsbController = legacyPolicy.effectiveUsbController
                                val effectiveVramMb = legacyPolicy.effectiveVramMb
                                val effectiveTcgCacheMb = budget.effectiveTcgCacheMb
                                val memLayout = if (legacyPolicy.architecture == "x86") {
                                    GuestMemoryLayout(
                                        totalRamMb = effectiveRamMb,
                                        below4gMb = effectiveRamMb.coerceAtMost(legacyPolicy.pcMaxRamBelow4gMb),
                                        above4gMb = (effectiveRamMb - legacyPolicy.pcMaxRamBelow4gMb).coerceAtLeast(0),
                                        maxRamBelow4gMb = legacyPolicy.pcMaxRamBelow4gMb
                                    )
                                } else {
                                    RedBoxMemoryGuard.computeGuestMemoryLayout(
                                        guestRamMb = effectiveRamMb,
                                        machineType = effectiveMachineForLayout
                                    )
                                }
                                if (legacyPolicy.adjustments.isNotEmpty()) {
                                    Log.i(TAG, "v2.0.0 Legacy x86 compatibility adjustments: ${legacyPolicy.adjustments.joinToString("; ")}")
                                }
                                val launchDiagNote =
                                    "QEMU launch: arch=${legacyPolicy.architecture}, RAM=${effectiveRamMb}MB (req=${ramMb}MB, below4G=${memLayout.below4gMb}MB, above4G=${memLayout.above4gMb}MB), " +
                                        "TCG=${effectiveTcgCacheMb}MB (req=${tcgCacheMb}MB, MT=$multiThreadedTcg), " +
                                        "cpu=$effectiveCpuModel, usb=$effectiveUsbController, machine=$effectiveMachineForLayout, disk=$diskInterface, fw=$firmwareMode, display=$displayAdapter (${effectiveVramMb}MB, 3D=$threeDAcceleration), " +
                                        "host=${hostTotalMb}MB total / ${hostAvailMb}MB avail"
                                if (budget.wasClamped) {
                                    Log.w(TAG, "v2.0.0 MemoryGuard clamped: $launchDiagNote")
                                } else {
                                    Log.i(TAG, "v2.0.0 MemoryGuard OK: $launchDiagNote")
                                }

                                // Push real allocated RAM & TCG budget to UI immediately (before first frame!)
                                try {
                                    replyTo?.send(
                                        Message.obtain(null, QemuIpc.MSG_RGE_TELEMETRY).apply {
                                            this.data = Bundle().apply {
                                                putInt(QemuIpc.KEY_EFFECTIVE_RAM_MB, effectiveRamMb)
                                                putInt(QemuIpc.KEY_REQUESTED_RAM_MB, ramMb)
                                                putBoolean(QemuIpc.KEY_RAM_CLAMPED, budget.wasClamped)
                                                putInt(QemuIpc.KEY_EFFECTIVE_TCG_MB, effectiveTcgCacheMb)
                                                putInt(QemuIpc.KEY_REQUESTED_TCG_MB, tcgCacheMb)
                                                putInt(QemuIpc.KEY_BELOW_4G_MB, memLayout.below4gMb)
                                                putInt(QemuIpc.KEY_ABOVE_4G_MB, memLayout.above4gMb)
                                                putString(QemuIpc.KEY_DIAGNOSTIC_NOTE, launchDiagNote)
                                            }
                                        }
                                    )
                                } catch (_: Throwable) {}

                                // Prepare per-VM persistent UEFI NVRAM so Windows Boot Manager survives restarts!
                                val uefiVarsPath = if (firmwareMode == "UEFI (EDK2)") {
                                    preparePersistentUefiVars(vmName)
                                } else {
                                    ""
                                }

                                try {
                                    nativeConfigureV14Performance(
                                        effectiveUsbController,
                                        pointerMode,
                                        disableHpet,
                                        virtioIoThread,
                                        bigCorePinning,
                                        portForwards
                                    )
                                } catch (t: Throwable) {
                                    Log.w(TAG, "v1.4.2 native performance config failed", t)
                                }

                                try {
                                    nativeConfigureV15Hardware(
                                        displayResolution,
                                        effectiveVramMb,
                                        diskCacheMode,
                                        bootMenu,
                                        virtioBalloon,
                                        usbDriveUri,
                                        usbDriveName
                                    )
                                } catch (t: Throwable) {
                                    Log.w(TAG, "v1.5.0 native hardware config failed", t)
                                }

                                try {
                                    nativeConfigureV20Engine(
                                        qmpSocketPath,
                                        sandboxMode,
                                        floppyUri,
                                        floppyName,
                                        sharedFolderMode,
                                        enableKvm,
                                        uefiVarsPath,
                                        legacyPolicy.architecture
                                    )
                                } catch (t: Throwable) {
                                    Log.w(TAG, "v2.0.0 native engine config failed", t)
                                }

                                // Live RGE v3.0 GPU Telemetry + Thermal-Aware Auto-Pacing + Auto Desktop Thumbnail thread
                                val telemetryActive = AtomicBoolean(true)
                                val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
                                val telemetryThread = Thread {
                                    var lastSentFps = -1
                                    var lastSentW = -1
                                    var lastSentH = -1
                                    var lastSentTemp = -1
                                    var lastSentThermal = -1
                                    var lastSentGpuActive: Boolean? = null
                                    var lastSentGpuName = ""
                                    var lastSentGpuSwaps = -1L
                                    var lastAutoThermalHz = 30
                                    var lastThumbGen = 0L
                                    var tickCount = 0
                                    while (telemetryActive.get() && qemuProcessActive.get()) {
                                        try {
                                            Thread.sleep(1000L)
                                            if (!telemetryActive.get() || !qemuProcessActive.get()) break
                                            tickCount++
                                            val fps = RedBoxGfx.safeGetFps()
                                            val gw = RedBoxGfx.safeGetWidth()
                                            val gh = RedBoxGfx.safeGetHeight()
                                            val gpuActive = RedBoxGfx.safeIsGpuActive()
                                            val gpuName = RedBoxGfx.safeGetRendererName()
                                            val gpuSwaps = RedBoxGfx.safeGetGpuSwapCount()
                                            val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                try { powerManager?.currentThermalStatus ?: 0 } catch (_: Throwable) { 0 }
                                            } else 0
                                            val batteryTempTenths = try {
                                                registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                                                    ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
                                            } catch (_: Throwable) { 0 }

                                            // Periodic live desktop thumbnail capture (every ~12s when frame changed)
                                            if (currentGraphicsEngine == "RGE" && gw > 0 && gh > 0 && tickCount % 12 == 4) {
                                                val curGen = RedBoxGfx.safeGetGeneration()
                                                if (curGen > 0L && curGen != lastThumbGen) {
                                                    if (RedBoxThumbnailStore.captureFromRge(applicationContext, vmName)) {
                                                        lastThumbGen = curGen
                                                    }
                                                }
                                            }

                                            // Thermal-aware auto-pacing when user is on Auto FPS (0)
                                            if (userRequestedRgeFps <= 0) {
                                                val desiredHz = when {
                                                    thermalStatus >= 3 -> 20
                                                    thermalStatus == 2 -> 24
                                                    else -> 30
                                                }
                                                if (desiredHz != lastAutoThermalHz) {
                                                    lastAutoThermalHz = desiredHz
                                                    try {
                                                        RedBoxGfx.safeSetRefreshRate(desiredHz)
                                                        Log.i(TAG, "v2.0.0 Thermal-aware RGE pacing -> ${desiredHz}Hz (thermal=$thermalStatus)")
                                                    } catch (_: Throwable) {}
                                                }
                                            }

                                            if (replyTo != null &&
                                                (fps != lastSentFps || gw != lastSentW || gh != lastSentH ||
                                                    batteryTempTenths != lastSentTemp || thermalStatus != lastSentThermal ||
                                                    gpuActive != lastSentGpuActive || gpuName != lastSentGpuName ||
                                                    gpuSwaps != lastSentGpuSwaps) &&
                                                (fps > 0 || gw > 0 || batteryTempTenths > 0 || gpuActive || gpuSwaps > 0L)
                                            ) {
                                                lastSentFps = fps
                                                lastSentW = gw
                                                lastSentH = gh
                                                lastSentTemp = batteryTempTenths
                                                lastSentThermal = thermalStatus
                                                val gpuJustActivated = gpuActive && lastSentGpuActive != true
                                                lastSentGpuActive = gpuActive
                                                lastSentGpuName = gpuName
                                                lastSentGpuSwaps = gpuSwaps
                                                val msg = Message.obtain(null, QemuIpc.MSG_RGE_TELEMETRY).apply {
                                                    this.data = Bundle().apply {
                                                        putInt(QemuIpc.KEY_RGE_LIVE_FPS, fps)
                                                        putInt(QemuIpc.KEY_RGE_GUEST_WIDTH, gw)
                                                        putInt(QemuIpc.KEY_RGE_GUEST_HEIGHT, gh)
                                                        putBoolean(QemuIpc.KEY_RGE_GPU_ACTIVE, gpuActive)
                                                        putString(QemuIpc.KEY_RGE_GPU_NAME, gpuName)
                                                        putLong(QemuIpc.KEY_RGE_GPU_SWAP_COUNT, gpuSwaps)
                                                        putInt(QemuIpc.KEY_BATTERY_TEMP_TENTHS, batteryTempTenths)
                                                        putInt(QemuIpc.KEY_THERMAL_STATUS, thermalStatus)
                                                        putInt(QemuIpc.KEY_EFFECTIVE_RAM_MB, effectiveRamMb)
                                                        putInt(QemuIpc.KEY_REQUESTED_RAM_MB, ramMb)
                                                        putBoolean(QemuIpc.KEY_RAM_CLAMPED, budget.wasClamped)
                                                        putInt(QemuIpc.KEY_EFFECTIVE_TCG_MB, effectiveTcgCacheMb)
                                                        putInt(QemuIpc.KEY_REQUESTED_TCG_MB, tcgCacheMb)
                                                        putInt(QemuIpc.KEY_BELOW_4G_MB, memLayout.below4gMb)
                                                        putInt(QemuIpc.KEY_ABOVE_4G_MB, memLayout.above4gMb)
                                                        if (gpuJustActivated) {
                                                            putString(
                                                                QemuIpc.KEY_DIAGNOSTIC_NOTE,
                                                                "RGE v3.0 Host EGL GPU VERIFIED ACTIVE: $gpuName (swaps=$gpuSwaps, guest=${gw}x${gh})"
                                                            )
                                                        }
                                                    }
                                                }
                                                replyTo.send(msg)
                                            }
                                        } catch (_: InterruptedException) {
                                            break
                                        } catch (_: Throwable) {
                                        }
                                    }
                                }.apply {
                                    isDaemon = true
                                    start()
                                }

                                // v1.4.2: Use gentle MORE_FAVORABLE (-1) instead of URGENT_DISPLAY (-8)
                                // so QEMU vCPUs never starve Android SurfaceFlinger or trigger OEM watchdogs.
                                try {
                                    android.os.Process.setThreadPriority(
                                        if (highPriority)
                                            android.os.Process.THREAD_PRIORITY_MORE_FAVORABLE
                                        else
                                            android.os.Process.THREAD_PRIORITY_DEFAULT
                                    )
                                    Log.i(
                                        TAG,
                                        "QEMU worker priority: ${if (highPriority) "FAVORABLE" else "DEFAULT"}; nice=${android.os.Process.getThreadPriority(android.os.Process.myTid())}"
                                    )
                                } catch (error: Throwable) {
                                    Log.w(
                                        TAG,
                                        "Could not change QEMU worker thread priority; continuing normally",
                                        error
                                    )
                                }

                                Log.i(
                                    TAG,
                                    "Launch config: arch=${legacyPolicy.architecture}, RAM=${effectiveRamMb}MB, cores=$cpuCores, cpu=$effectiveCpuModel, machine=$machineType, disk=$diskInterface, display=$displayAdapter, 3D=$threeDAcceleration, network=$networkEnabled, sound=$soundCard, boot=$bootPriority, firmware=$firmwareMode, highPriority=$highPriority, MTTCG=$multiThreadedTcg, TCG=${effectiveTcgCacheMb}MB, usb=$effectiveUsbController, ptr=$pointerMode, hpetOff=$disableHpet, ioThread=$virtioIoThread"
                                )

                                Log.d(
                                    TAG,
                                    "Calling nativeQemuStart() in PID=${android.os.Process.myPid()}"
                                )

                                if (networkEnabled) {
                                    try {
                                        val resolvPath = setupResolvConf()
                                        nativeConfigureNetwork(resolvPath)
                                    } catch (t: Throwable) {
                                        Log.e(TAG, "Failed configuring network DNS: ${t.message}")
                                    }
                                }

                                val nativeStartTimeMs = android.os.SystemClock.elapsedRealtime()

                                val result = try {
                                    nativeQemuStart(
                                        effectiveRamMb,
                                        cpuCores,
                                        diskUri,
                                        diskImageName,
                                        isoUri,
                                        driverIsoUri,
                                        sharedDiskUri,
                                        sharedDiskImageName,
                                        sharedFolderEnabled,
                                        effectiveCpuModel,
                                        cpuFlags,
                                        effectiveTcgCacheMb,
                                        multiThreadedTcg,
                                        machineType,
                                        diskInterface,
                                        displayAdapter,
                                        threeDAcceleration,
                                        networkEnabled,
                                        networkAdapter,
                                        networkMode,
                                        effectiveQemuParams,
                                        biosDate,
                                        soundCard,
                                        bootPriority,
                                        firmwareMode
                                    )
                                } finally {
                                    telemetryActive.set(false)
                                    telemetryThread.interrupt()
                                }

                                val nativeRunTimeMs =
                                    android.os.SystemClock.elapsedRealtime() - nativeStartTimeMs

                                Log.i(
                                    TAG,
                                    "nativeQemuStart() returned after ${nativeRunTimeMs}ms: $result"
                                )

                                sendStatus(
                                    replyTo,
                                    QemuIpc.MSG_VM_STOPPED,
                                    result
                                )
                            } catch (error: Throwable) {
                                Log.e(
                                    TAG,
                                    "QEMU worker failed",
                                    error
                                )

                                sendStatus(
                                    replyTo,
                                    QemuIpc.MSG_VM_ERROR,
                                    "QEMU failed: ${error.message ?: error.javaClass.simpleName}"
                                )
                            } finally {
                                qemuProcessActive.set(false)
                                isVmPaused = false
                                qmpClient?.close()
                                qmpClient = null
                                cancelVmStatusNotification()

                                Log.d(
                                    TAG,
                                    "QEMU worker finished"
                                )

                                /*
                                 * Part 2L restored by Part 2M.3:
                                 * QEMU cannot be safely initialized a second time in the same
                                 * native process. End this isolated :qemu PID after QEMU returns.
                                 * MainActivity Part 2L.2 will receive the disconnect and bind a
                                 * completely fresh QemuService process for the next Start.
                                 */
                                Handler(Looper.getMainLooper()).postDelayed(
                                    {
                                        Log.i(
                                            TAG,
                                            "Part 2M.3: terminating old :qemu PID=${android.os.Process.myPid()} for clean restart"
                                        )
                                        android.os.Process.killProcess(android.os.Process.myPid())
                                    },
                                    350L
                                )
                            }
                        }
                    }

                    QemuIpc.MSG_STOP_VM -> {
                        Log.d(
                            TAG,
                            "MSG_STOP_VM received in :qemu process"
                        )

                        if (qemuProcessActive.get()) {
                            val accepted =
                                try {
                                    nativeQemuStop()
                                } catch (error: Throwable) {
                                    Log.e(
                                        TAG,
                                        "nativeQemuStop failed",
                                        error
                                    )

                                    false
                                }

                            sendStatus(
                                message.replyTo,
                                if (accepted) {
                                    QemuIpc.MSG_VM_STOPPING
                                } else {
                                    QemuIpc.MSG_VM_ERROR
                                },
                                if (accepted) {
                                    "QEMU shutdown requested"
                                } else {
                                    "QEMU shutdown request failed"
                                }
                            )
                        } else {
                            sendStatus(
                                message.replyTo,
                                QemuIpc.MSG_VM_STOPPED,
                                "No QEMU VM is running"
                            )
                        }
                    }

                    QemuIpc.MSG_SET_SURFACE -> {
                        Log.d(
                            TAG,
                            "MSG_SET_SURFACE received in :qemu process"
                        )

                        try {
                            val data = message.data

                            @Suppress("DEPRECATION")
                            val surface =
                                data.getParcelable<Surface>(
                                    QemuIpc.KEY_SURFACE
                                )

                            val width =
                                data.getInt(QemuIpc.KEY_SURFACE_WIDTH, 0)

                            val height =
                                data.getInt(QemuIpc.KEY_SURFACE_HEIGHT, 0)

                            val androidFormat =
                                data.getInt(QemuIpc.KEY_SURFACE_FORMAT, 0)

                            val refreshRate =
                                data.getFloat(
                                    QemuIpc.KEY_SURFACE_REFRESH_RATE,
                                    60f
                                )

                            if (surface != null && surface.isValid) {
                                if (!nativeLoadState.isCoreReady) {
                                    Log.e(TAG, "Ignoring MSG_SET_SURFACE: native libraries are not loaded")
                                    return
                                }
                                if (currentGraphicsEngine != "RGE") {
                                    SDLActivity.setRedBoxRemoteSurface(surface)
                                    nativeSetDisplaySurface(surface)
                                } else {
                                    /*
                                     * RGE renders with ANativeWindow_lock (CPU producer).
                                     * A BufferQueue accepts only ONE connected producer, so
                                     * the previous Surface copy must be fully released before
                                     * the new one can connect - otherwise lock() fails and
                                     * the screen stays black.
                                     */
                                    nativeSetDisplaySurface(null)
                                    rgeSurface?.let { old ->
                                        if (old !== surface) {
                                            try { old.release() } catch (_: Throwable) {}
                                        }
                                    }
                                    rgeSurface = surface
                                    nativeSetDisplaySurface(surface)
                                }
                                lastSurface = surface

                                if (
                                    currentGraphicsEngine != "RGE" &&
                                    qemuProcessActive.get() &&
                                    width > 0 &&
                                    height > 0
                                ) {
                                    val sdlFormat =
                                        when (androidFormat) {
                                            PixelFormat.RGBA_4444 -> 0x15421002
                                            PixelFormat.RGBA_5551 -> 0x15441002
                                            PixelFormat.RGBA_8888 -> 0x16462004
                                            PixelFormat.RGBX_8888 -> 0x16261804
                                            PixelFormat.RGB_332 -> 0x14110801
                                            PixelFormat.RGB_565 -> 0x15151002
                                            PixelFormat.RGB_888 -> 0x16161804
                                            else -> 0x15151002
                                        }

                                    SDLActivity.onNativeResize(
                                        width,
                                        height,
                                        sdlFormat,
                                        refreshRate
                                    )

                                    Log.d(
                                        TAG,
                                        "Part 2M.2 SDL resize forwarded in :qemu: ${width}x${height}, androidFormat=$androidFormat, sdlFormat=$sdlFormat, refresh=${refreshRate}Hz"
                                    )
                                }

                                Log.d(
                                    TAG,
                                    "Display Surface registered with ${if (currentGraphicsEngine == "RGE") "RGE Native (Pure ANativeWindow)" else "SDL"} in PID=${android.os.Process.myPid()}"
                                )
                            } else {
                                Log.w(
                                    TAG,
                                    "MSG_SET_SURFACE did not contain a valid Surface"
                                )
                            }
                        } catch (error: Throwable) {
                            Log.e(
                                TAG,
                                "Could not forward display Surface to native QEMU",
                                error
                            )
                        }
                    }

                    QemuIpc.MSG_CLEAR_SURFACE -> {
                        Log.d(
                            TAG,
                            "MSG_CLEAR_SURFACE received in :qemu process"
                        )

                        try {
                            if (nativeLoadState.isCoreReady) {
                                if (currentGraphicsEngine != "RGE") {
                                    SDLActivity.setRedBoxRemoteSurface(null)
                                }
                                nativeSetDisplaySurface(null)
                            }
                            rgeSurface?.let { old ->
                                try { old.release() } catch (_: Throwable) {}
                            }
                            rgeSurface = null
                            lastSurface = null
                            Log.d(
                                TAG,
                                "${if (currentGraphicsEngine == "RGE") "RGE Native" else "SDL"} display Surface cleared"
                            )
                        } catch (error: Throwable) {
                            Log.e(
                                TAG,
                                "Could not clear native QEMU display Surface",
                                error
                            )
                        }
                    }

                    QemuIpc.MSG_MOUSE_MOVE -> {
                        val dx = message.data.getInt(QemuIpc.KEY_MOUSE_DX, 0)
                        val dy = message.data.getInt(QemuIpc.KEY_MOUSE_DY, 0)

                        if (qemuProcessActive.get() && (dx != 0 || dy != 0)) {
                            try {
                                nativeQemuMouseMove(dx, dy)
                            } catch (error: Throwable) {
                                Log.e(TAG, "Part 2M.3 native mouse move failed", error)
                            }
                        }
                    }

                    QemuIpc.MSG_MOUSE_ABS -> {
                        val absX = message.data.getInt(QemuIpc.KEY_MOUSE_ABS_X, 0)
                        val absY = message.data.getInt(QemuIpc.KEY_MOUSE_ABS_Y, 0)

                        if (qemuProcessActive.get()) {
                            try {
                                nativeQemuMouseAbs(absX, absY)
                            } catch (error: Throwable) {
                                Log.e(TAG, "v1.4.0 native absolute mouse move failed", error)
                            }
                        }
                    }

                    QemuIpc.MSG_SET_RGE_FPS -> {
                        val targetFps = message.data.getInt(QemuIpc.KEY_RGE_TARGET_FPS, 0)
                        userRequestedRgeFps = targetFps
                        try {
                            RedBoxGfx.safeSetRefreshRate(targetFps)
                            Log.i(TAG, "v2.0.0 RGE refresh rate updated live -> $targetFps Hz")
                        } catch (error: Throwable) {
                            Log.w(TAG, "Could not update RGE refresh rate", error)
                        }
                    }

                    QemuIpc.MSG_SET_RGE_SHADER -> {
                        val shaderMode = message.data.getInt(QemuIpc.KEY_RGE_SHADER_MODE, 0)
                        try {
                            RedBoxGfx.safeSetShaderMode(shaderMode)
                            Log.i(TAG, "v2.0.0 RGE v3.0 GPU shader updated live -> mode $shaderMode")
                        } catch (error: Throwable) {
                            Log.w(TAG, "Could not update RGE shader mode", error)
                        }
                    }

                    QemuIpc.MSG_SET_RGE_GPU_MODE -> {
                        val gpuEnabled = message.data.getBoolean(QemuIpc.KEY_RGE_GPU_ENABLED, true)
                        try {
                            RedBoxGfx.safeSetGpuEnabled(gpuEnabled)
                            Log.i(TAG, "v2.0.0 RGE v3.0 GPU mode -> ${if (gpuEnabled) "GLES3 GPU" else "NEON CPU"}")
                        } catch (error: Throwable) {
                            Log.w(TAG, "Could not toggle RGE GPU mode", error)
                        }
                    }

                    QemuIpc.MSG_SET_AUDIO_VOLUME -> {
                        val volume = message.data.getFloat(QemuIpc.KEY_AUDIO_VOLUME, 1.0f)
                        try {
                            SDLAudioManager.setOutputVolume(volume)
                            Log.i(TAG, "v2.0.0 Live audio output volume -> ${(volume * 100).toInt()}%")
                        } catch (error: Throwable) {
                            Log.w(TAG, "Could not update live audio volume", error)
                        }
                    }

                    QemuIpc.MSG_MOUSE_BUTTON -> {
                        val button =
                            message.data.getInt(QemuIpc.KEY_MOUSE_BUTTON, 0)
                        val down =
                            message.data.getBoolean(QemuIpc.KEY_MOUSE_BUTTON_DOWN, false)

                        if (qemuProcessActive.get()) {
                            try {
                                nativeQemuMouseButton(button, down)
                            } catch (error: Throwable) {
                                Log.e(TAG, "Part 2M.3 native mouse button failed", error)
                            }
                        }
                    }

                    QemuIpc.MSG_KEYBOARD_KEY -> {
                        val keyCode =
                            message.data.getInt(QemuIpc.KEY_KEYBOARD_KEY_CODE, 0)
                        val down =
                            message.data.getBoolean(QemuIpc.KEY_KEYBOARD_KEY_DOWN, false)

                        if (qemuProcessActive.get()) {
                            try {
                                nativeQemuKeyboardKey(keyCode, down)
                            } catch (error: Throwable) {
                                Log.e(TAG, "Native keyboard input failed", error)
                            }
                        }
                    }

                    // ========================================================
                    // v2.0.0 Milestone 1: Live QMP Power, Snapshots, Hot-Swap & Monitor
                    // ========================================================
                    QemuIpc.MSG_VM_PAUSE -> {
                        val reply = message.replyTo ?: activeReplyMessenger
                        executeQmpAsync(reply, "pause") { client ->
                            val res = client.pauseVm()
                            if (res.ok) {
                                isVmPaused = true
                                sendPausedState(reply, true)
                                postVmStatusNotification(currentVmName, paused = true, sandbox = currentSandboxMode)
                            }
                            res
                        }
                    }

                    QemuIpc.MSG_VM_RESUME -> {
                        val reply = message.replyTo ?: activeReplyMessenger
                        executeQmpAsync(reply, "resume") { client ->
                            val res = client.resumeVm()
                            if (res.ok) {
                                isVmPaused = false
                                sendPausedState(reply, false)
                                postVmStatusNotification(currentVmName, paused = false, sandbox = currentSandboxMode)
                            }
                            res
                        }
                    }

                    QemuIpc.MSG_VM_ACPI_POWERDOWN -> {
                        val reply = message.replyTo ?: activeReplyMessenger
                        executeQmpAsync(reply, "acpi_powerdown") { client ->
                            val res = client.acpiPowerdown()
                            if (!res.ok) {
                                val fallbackOk = try { nativeQemuPowerdown() } catch (_: Throwable) { false }
                                if (fallbackOk) QmpCommandResult(true, "ACPI power button sent")
                                else res
                            } else {
                                QmpCommandResult(true, "ACPI power button sent to guest OS")
                            }
                        }
                    }

                    QemuIpc.MSG_VM_RESET -> {
                        val reply = message.replyTo ?: activeReplyMessenger
                        executeQmpAsync(reply, "reset") { client ->
                            val res = client.hardReset()
                            if (!res.ok) {
                                val fallbackOk = try { nativeQemuReset() } catch (_: Throwable) { false }
                                if (fallbackOk) QmpCommandResult(true, "VM reset triggered")
                                else res
                            } else {
                                isVmPaused = false
                                sendPausedState(reply, false)
                                QmpCommandResult(true, "VM hard reset triggered")
                            }
                        }
                    }

                    QemuIpc.MSG_SNAPSHOT_LIST -> {
                        val reply = message.replyTo ?: activeReplyMessenger
                        if (!qemuProcessActive.get()) {
                            sendSnapshotListResult(reply, false, "", "No VM is running")
                            return
                        }
                        qmpExecutor.execute {
                            val client = qmpClient
                            if (client == null) {
                                sendSnapshotListResult(reply, false, "", "QMP control socket unavailable")
                                return@execute
                            }
                            val (res, list) = client.listSnapshots()
                            val encoded = RedBoxQmpProtocol.encodeSnapshotsForIpc(list)
                            sendSnapshotListResult(
                                reply,
                                res.ok,
                                encoded,
                                if (res.ok) res.output else (res.errorMessage ?: "Failed to query snapshots")
                            )
                        }
                    }

                    QemuIpc.MSG_SNAPSHOT_SAVE -> {
                        val reply = message.replyTo ?: activeReplyMessenger
                        val tag = message.data.getString(QemuIpc.KEY_SNAPSHOT_NAME, "").orEmpty()
                        executeQmpAsync(reply, "snapshot_save") { client ->
                            val safeTag = RedBoxQmpProtocol.sanitizeSnapshotTag(tag)
                            val res = client.saveSnapshot(safeTag)
                            if (res.ok) {
                                val (_, updated) = client.listSnapshots()
                                sendSnapshotListResult(reply, true, RedBoxQmpProtocol.encodeSnapshotsForIpc(updated), "Saved snapshot '$safeTag'")
                                QmpCommandResult(true, "Snapshot '$safeTag' saved")
                            } else res
                        }
                    }

                    QemuIpc.MSG_SNAPSHOT_LOAD -> {
                        val reply = message.replyTo ?: activeReplyMessenger
                        val tag = message.data.getString(QemuIpc.KEY_SNAPSHOT_NAME, "").orEmpty()
                        executeQmpAsync(reply, "snapshot_load") { client ->
                            val safeTag = RedBoxQmpProtocol.sanitizeSnapshotTag(tag)
                            val res = client.loadSnapshot(safeTag)
                            if (res.ok) QmpCommandResult(true, "Restored snapshot '$safeTag'") else res
                        }
                    }

                    QemuIpc.MSG_SNAPSHOT_DELETE -> {
                        val reply = message.replyTo ?: activeReplyMessenger
                        val tag = message.data.getString(QemuIpc.KEY_SNAPSHOT_NAME, "").orEmpty()
                        executeQmpAsync(reply, "snapshot_delete") { client ->
                            val safeTag = RedBoxQmpProtocol.sanitizeSnapshotTag(tag)
                            val res = client.deleteSnapshot(safeTag)
                            if (res.ok) {
                                val (_, updated) = client.listSnapshots()
                                sendSnapshotListResult(reply, true, RedBoxQmpProtocol.encodeSnapshotsForIpc(updated), "Deleted snapshot '$safeTag'")
                                QmpCommandResult(true, "Deleted snapshot '$safeTag'")
                            } else res
                        }
                    }

                    QemuIpc.MSG_HOTSWAP_CDROM -> {
                        val reply = message.replyTo ?: activeReplyMessenger
                        val deviceId = message.data.getString(QemuIpc.KEY_HOTSWAP_DEVICE_ID, "redbox_cd0").orEmpty().ifBlank { "redbox_cd0" }
                        val uriStr = message.data.getString(QemuIpc.KEY_HOTSWAP_URI, "").orEmpty()
                        executeQmpAsync(reply, "hotswap_cdrom") { client ->
                            if (uriStr.isBlank()) {
                                QmpCommandResult(false, "", "No ISO file selected")
                            } else {
                                val pfd = try {
                                    if (uriStr.startsWith("content://")) {
                                        contentResolver.openFileDescriptor(Uri.parse(uriStr), "r")
                                    } else {
                                        ParcelFileDescriptor.open(File(uriStr), ParcelFileDescriptor.MODE_READ_ONLY)
                                    }
                                } catch (e: Throwable) {
                                    return@executeQmpAsync QmpCommandResult(false, "", "Could not open ISO: ${e.message}")
                                } ?: return@executeQmpAsync QmpCommandResult(false, "", "Could not open ISO file descriptor")

                                pfd.use {
                                    val res = client.hotSwapMedium(deviceId, it.fileDescriptor, "raw")
                                    if (res.ok) QmpCommandResult(true, "Live CD-ROM mounted on $deviceId without rebooting")
                                    else res
                                }
                            }
                        }
                    }

                    QemuIpc.MSG_EJECT_CDROM -> {
                        val reply = message.replyTo ?: activeReplyMessenger
                        val deviceId = message.data.getString(QemuIpc.KEY_HOTSWAP_DEVICE_ID, "redbox_cd0").orEmpty().ifBlank { "redbox_cd0" }
                        executeQmpAsync(reply, "eject_cdrom") { client ->
                            val res = client.ejectMedium(deviceId)
                            if (res.ok) QmpCommandResult(true, "Ejected disc from $deviceId") else res
                        }
                    }

                    QemuIpc.MSG_MONITOR_CMD -> {
                        val reply = message.replyTo ?: activeReplyMessenger
                        val cmdLine = message.data.getString(QemuIpc.KEY_MONITOR_CMD, "").orEmpty()
                        executeQmpAsync(reply, "monitor_cmd") { client ->
                            client.runHmp(cmdLine)
                        }
                    }

                    else -> {
                        super.handleMessage(message)
                    }
                }
            }
        }

    private val messenger =
        Messenger(incomingHandler)

    override fun onCreate() {
        super.onCreate()

        /*
         * REDBOX Part 2I:
         * QEMU's SDL backend now lives in the isolated :qemu process, so this
         * process must perform SDL's Android JNI/bootstrap sequence too.
         *
         * IMPORTANT: SDL.initialize() clears SDLActivity's static state,
         * including the Part 2H remote Surface slot. Therefore this runs once
         * when the service process is created, BEFORE MSG_SET_SURFACE registers
         * the Surface transferred from the UI process.
         */
        val loadState = RedBoxNativeLoader.ensureServiceLibrariesLoaded()
        nativeLoadState = loadState

        if (loadState.isCoreReady) {
            try {
                SDL.setupJNI()
                SDL.initialize()
                SDL.setContext(applicationContext)

                Log.i(
                    TAG,
                    "SDL Android bootstrap complete in :qemu PID=${android.os.Process.myPid()}"
                )
            } catch (throwable: Throwable) {
                Log.e(
                    TAG,
                    "SDL Android bootstrap failed in :qemu process",
                    throwable
                )
            }
        } else {
            Log.e(
                TAG,
                "Skipping SDL bootstrap in :qemu because native libraries failed to load:\n${loadState.diagnosticSummary()}"
            )
        }

        registerNotificationActionReceiver()

        Log.d(
            TAG,
            "QemuService created. PID=${android.os.Process.myPid()}"
        )
    }

    override fun onBind(intent: Intent?): IBinder {
        Log.d(
            TAG,
            "QemuService bound. PID=${android.os.Process.myPid()}"
        )

        return messenger.binder
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_NOTIF_PAUSE_RESUME -> handleNotificationPauseResume()
            ACTION_NOTIF_STOP -> handleNotificationStop()
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        cancelVmStatusNotification()
        if (qemuProcessActive.get() && nativeLoadState.isCoreReady) {
            try {
                nativeQemuStop()
            } catch (_: Throwable) {
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun registerNotificationActionReceiver() {
        if (notificationReceiverRegistered) return
        try {
            val filter = IntentFilter().apply {
                addAction(ACTION_NOTIF_PAUSE_RESUME)
                addAction(ACTION_NOTIF_STOP)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(vmNotificationActionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(vmNotificationActionReceiver, filter)
            }
            notificationReceiverRegistered = true
        } catch (error: Throwable) {
            Log.w(TAG, "Could not register VM notification action receiver: ${error.message}")
        }
    }

    private fun unregisterNotificationActionReceiver() {
        if (!notificationReceiverRegistered) return
        try {
            unregisterReceiver(vmNotificationActionReceiver)
        } catch (_: Throwable) {
        } finally {
            notificationReceiverRegistered = false
        }
    }

    private fun handleNotificationPauseResume() {
        if (!qemuProcessActive.get()) return
        val reply = activeReplyMessenger
        if (isVmPaused) {
            executeQmpAsync(reply, "resume") { client ->
                val res = client.resumeVm()
                if (res.ok) {
                    isVmPaused = false
                    sendPausedState(reply, false)
                    postVmStatusNotification(currentVmName, paused = false, sandbox = currentSandboxMode)
                }
                res
            }
        } else {
            executeQmpAsync(reply, "pause") { client ->
                val res = client.pauseVm()
                if (res.ok) {
                    isVmPaused = true
                    sendPausedState(reply, true)
                    postVmStatusNotification(currentVmName, paused = true, sandbox = currentSandboxMode)
                }
                res
            }
        }
    }

    private fun handleNotificationStop() {
        if (!qemuProcessActive.get()) return
        try {
            nativeQemuStop()
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        Log.d(
            TAG,
            "QemuService destroyed. PID=${android.os.Process.myPid()}"
        )

        unregisterNotificationActionReceiver()
        if (qemuProcessActive.get() && nativeLoadState.isCoreReady) {
            try {
                nativeQemuStop()
            } catch (_: Throwable) {
            }
        }
        qmpClient?.close()
        qmpClient = null
        qmpExecutor.shutdownNow()
        cancelVmStatusNotification()
        qemuExecutor.shutdownNow()

        try {
            if (nativeLoadState.isCoreReady) {
                if (currentGraphicsEngine != "RGE") {
                    SDLActivity.setRedBoxRemoteSurface(null)
                }
                nativeSetDisplaySurface(null)
            }
        } catch (error: Throwable) {
            Log.w(
                TAG,
                "Could not clear display Surface during service shutdown",
                error
            )
        }

        synchronized(limboFileDescriptors) {
            for (descriptor in limboFileDescriptors.values) {
                try {
                    descriptor.close()
                } catch (_: Exception) {
                }
            }

            limboFileDescriptors.clear()
        }

        super.onDestroy()
    }

    private fun executeQmpAsync(
        target: Messenger?,
        action: String,
        block: (RedBoxQmpClient) -> QmpCommandResult
    ) {
        if (!qemuProcessActive.get()) {
            sendQmpResult(target, action, false, "No VM is currently running")
            return
        }
        qmpExecutor.execute {
            val client = qmpClient
            if (client == null) {
                sendQmpResult(target, action, false, "QEMU control socket is not initialized")
                return@execute
            }
            val res = try {
                block(client)
            } catch (error: Throwable) {
                QmpCommandResult(false, "", error.message ?: error.javaClass.simpleName)
            }
            sendQmpResult(
                target,
                action,
                res.ok,
                if (res.ok) res.output else (res.errorMessage ?: "QMP command failed")
            )
        }
    }

    private fun sendQmpResult(
        target: Messenger?,
        action: String,
        ok: Boolean,
        output: String
    ) {
        if (target == null) return
        try {
            val msg = Message.obtain(null, QemuIpc.MSG_QMP_RESULT).apply {
                data = Bundle().apply {
                    putString(QemuIpc.KEY_QMP_ACTION, action)
                    putBoolean(QemuIpc.KEY_QMP_OK, ok)
                    putString(QemuIpc.KEY_QMP_OUTPUT, output.take(32_768))
                }
            }
            target.send(msg)
        } catch (error: Exception) {
            Log.e(TAG, "Failed to send QMP result for $action", error)
        }
    }

    private fun sendSnapshotListResult(
        target: Messenger?,
        ok: Boolean,
        encoded: String,
        message: String
    ) {
        if (target == null) return
        try {
            val msg = Message.obtain(null, QemuIpc.MSG_SNAPSHOT_LIST_RESULT).apply {
                data = Bundle().apply {
                    putBoolean(QemuIpc.KEY_QMP_OK, ok)
                    putString(QemuIpc.KEY_SNAPSHOTS_ENCODED, encoded)
                    putString(QemuIpc.KEY_QMP_OUTPUT, message.take(8192))
                }
            }
            target.send(msg)
        } catch (error: Exception) {
            Log.e(TAG, "Failed to send snapshot list result", error)
        }
    }

    private fun sendPausedState(target: Messenger?, paused: Boolean) {
        if (target == null) return
        try {
            val msg = Message.obtain(null, QemuIpc.MSG_VM_PAUSED_STATE).apply {
                data = Bundle().apply {
                    putBoolean(QemuIpc.KEY_VM_IS_PAUSED, paused)
                }
            }
            target.send(msg)
        } catch (_: Exception) {
        }
    }

    private fun postVmStatusNotification(vmName: String, paused: Boolean, sandbox: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                Log.d(TAG, "VM status notification skipped: POST_NOTIFICATIONS not granted")
                return
            }

            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    VM_NOTIFICATION_CHANNEL_ID,
                    "Running Virtual Machines",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows active RedBox VM status and quick Pause/Stop controls"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }

            val openIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPi = PendingIntent.getActivity(
                this,
                1,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            // Use package-scoped Broadcast PendingIntents instead of getService() so notification
            // actions never trigger Android 12+ BackgroundServiceStartNotAllowedException without FGS.
            val pauseIntent = Intent(ACTION_NOTIF_PAUSE_RESUME).setPackage(packageName)
            val pausePi = PendingIntent.getBroadcast(
                this,
                2,
                pauseIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val stopIntent = Intent(ACTION_NOTIF_STOP).setPackage(packageName)
            val stopPi = PendingIntent.getBroadcast(
                this,
                3,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val statusLabel = when {
                paused -> "Paused"
                sandbox -> "Running (Sandbox)"
                else -> "Running"
            }
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, VM_NOTIFICATION_CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }

            val notification = builder
                .setContentTitle("RedBox VM • $vmName")
                .setContentText("$statusLabel — Tap to return to virtual desktop")
                .setSmallIcon(R.mipmap.redbox)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openPi)
                .addAction(
                    Notification.Action.Builder(
                        null,
                        if (paused) "Resume" else "Pause",
                        pausePi
                    ).build()
                )
                .addAction(
                    Notification.Action.Builder(
                        null,
                        "Stop VM",
                        stopPi
                    ).build()
                )
                .build()

            manager.notify(VM_NOTIFICATION_ID, notification)
        } catch (error: Throwable) {
            Log.w(TAG, "VM status notification skipped (Android restriction/permission): ${error.message}")
        }
    }

    private fun cancelVmStatusNotification() {
        try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.cancel(VM_NOTIFICATION_ID)
        } catch (_: Throwable) {
        }
    }

    private fun sendStatus(
        target: Messenger?,
        messageType: Int,
        status: String
    ) {
        if (target == null) {
            return
        }

        try {
            val response =
                Message.obtain(
                    null,
                    messageType
                )

            response.data.putString(
                QemuIpc.KEY_STATUS,
                status
            )

            target.send(response)
        } catch (error: Exception) {
            Log.e(
                TAG,
                "Could not send QEMU service response",
                error
            )
        }
    }

    /*
     * SAF / Limbo compatibility bridge.
     */
    fun get_fd(path: String): Int {
        return synchronized(limboFileDescriptors) {
            try {
                if (path.isEmpty()) {
                    return@synchronized -1
                }

                val decodedPath =
                    if (path.startsWith("/content//")) {
                        path
                            .replace(
                                "/content//",
                                "content://"
                            )
                            .replace(
                                "^^^",
                                "%"
                            )
                    } else {
                        path
                    }

                val parcelFileDescriptor =
                    if (decodedPath.startsWith("content://")) {
                        val uri =
                            Uri.parse(decodedPath)

                        val mode =
                            if (
                                decodedPath
                                    .lowercase()
                                    .endsWith(".iso")
                            ) {
                                "r"
                            } else {
                                "rw"
                            }

                        contentResolver.openFileDescriptor(
                            uri,
                            mode
                        ) ?: return@synchronized -1
                    } else {
                        val file =
                            File(decodedPath)

                        if (!file.exists()) {
                            file.parentFile?.mkdirs()
                            file.createNewFile()
                        }

                        val mode =
                            if (
                                decodedPath
                                    .lowercase()
                                    .endsWith(".iso")
                            ) {
                                ParcelFileDescriptor.MODE_READ_ONLY
                            } else {
                                ParcelFileDescriptor.MODE_READ_WRITE
                            }

                        ParcelFileDescriptor.open(
                            file,
                            mode
                        )
                    }

                val fd =
                    parcelFileDescriptor.fd

                limboFileDescriptors[fd] =
                    parcelFileDescriptor

                Log.d(
                    TAG,
                    "get_fd(): $decodedPath -> FD $fd"
                )

                fd
            } catch (error: Exception) {
                Log.e(
                    TAG,
                    "get_fd() failed for: $path",
                    error
                )

                -1
            }
        }
    }

    fun close_fd(fd: Int): Int {
        return synchronized(limboFileDescriptors) {
            try {
                val parcelFileDescriptor =
                    limboFileDescriptors.remove(fd)

                if (parcelFileDescriptor != null) {
                    try {
                        parcelFileDescriptor
                            .fileDescriptor
                            .sync()
                    } catch (_: IOException) {
                    }

                    parcelFileDescriptor.close()

                    Log.d(
                        TAG,
                        "close_fd(): FD $fd closed"
                    )

                    0
                } else {
                    val fallback =
                        ParcelFileDescriptor.fromFd(fd)

                    try {
                        fallback
                            .fileDescriptor
                            .sync()
                    } catch (_: IOException) {
                    }

                    fallback.close()

                    Log.d(
                        TAG,
                        "close_fd(): fallback FD $fd handled"
                    )

                    0
                }
            } catch (error: Exception) {
                Log.e(
                    TAG,
                    "close_fd() failed for FD $fd",
                    error
                )

                -1
            }
        }
    }

    /*
     * QEMU firmware extraction.
     */
    private fun shouldExtractX86FirmwareAsset(relativePath: String): Boolean {
        val name = File(relativePath).name.lowercase(java.util.Locale.US)
        if (name.endsWith(".bz2")) return false
        if (relativePath.startsWith("keymaps/")) return true
        return name.startsWith("bios") ||
            name == "edk2-x86_64-code.fd" ||
            name == "edk2-i386-vars.fd" ||
            name.startsWith("vgabios") ||
            name.startsWith("efi-") ||
            name.startsWith("pxe-") ||
            name == "kvmvapic.bin" ||
            name.startsWith("linuxboot") ||
            name.startsWith("multiboot") ||
            name == "pvh.bin" ||
            name == "sgabios.bin" ||
            name == "qboot.rom"
    }

    /**
     * Creates or reuses a per-VM persistent EDK2 UEFI NVRAM store so Windows Boot Manager
     * and NVMe GPT boot variables survive VM restarts intact!
     */
    private fun preparePersistentUefiVars(vmName: String): String {
        val templateVars = File(filesDir, "edk2-i386-vars.fd")
        if (!templateVars.exists() || templateVars.length() == 0L) {
            prepareQemuFirmware()
        }
        val safeName = vmName.trim()
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(48)
            .ifBlank { "default_vm" }
        val varsDir = File(filesDir, "uefi_vars").apply { mkdirs() }
        val vmVarsFile = File(varsDir, "${safeName}_vars.fd")
        if (!vmVarsFile.exists() || vmVarsFile.length() == 0L) {
            if (templateVars.exists() && templateVars.length() > 0L) {
                templateVars.copyTo(vmVarsFile, overwrite = true)
                Log.i(TAG, "Created persistent per-VM UEFI NVRAM: ${vmVarsFile.absolutePath}")
            }
        } else {
            Log.i(TAG, "Reusing existing persistent per-VM UEFI NVRAM: ${vmVarsFile.absolutePath} (${vmVarsFile.length()} bytes)")
        }
        return vmVarsFile.absolutePath
    }

    fun prepareQemuFirmware(): Boolean {
        return try {
            val root =
                filesDir

            val assetRoot =
                "pc-bios"

            fun copyAssetTree(
                assetPath: String,
                relativePath: String
            ) {
                val children =
                    assets.list(assetPath)
                        ?: emptyArray()

                if (children.isEmpty()) {
                    if (relativePath.isNotEmpty() && !shouldExtractX86FirmwareAsset(relativePath)) {
                        return
                    }
                    val destination =
                        if (relativePath.isEmpty()) {
                            root
                        } else {
                            File(
                                root,
                                relativePath
                            )
                        }

                    // Preserve existing extracted x86 firmware & NEVER overwrite UEFI NVRAM vars!
                    if (destination.exists() && destination.length() > 0L) {
                        return
                    }

                    destination.parentFile?.mkdirs()

                    assets.open(assetPath).use { input ->
                        destination.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }

                    Log.d(
                        TAG,
                        "Extracted x86 firmware: ${destination.absolutePath}"
                    )

                    return
                }

                for (child in children) {
                    val childAssetPath =
                        "$assetPath/$child"

                    val childRelativePath =
                        if (relativePath.isEmpty()) {
                            child
                        } else {
                            "$relativePath/$child"
                        }

                    copyAssetTree(
                        childAssetPath,
                        childRelativePath
                    )
                }
            }

            copyAssetTree(
                assetRoot,
                ""
            )

            val biosFile =
                File(
                    root,
                    "bios-256k.bin"
                )

            if (
                !biosFile.exists() ||
                biosFile.length() == 0L
            ) {
                Log.e(
                    TAG,
                    "QEMU BIOS extraction failed"
                )

                false
            } else {
                Log.i(
                    TAG,
                    "QEMU firmware ready: ${biosFile.absolutePath} (${biosFile.length()} bytes)"
                )

                true
            }
        } catch (error: Exception) {
            Log.e(
                TAG,
                "Failed to extract QEMU firmware",
                error
            )

            false
        }
    }

    private fun setupResolvConf(): String {
        val resolvFile = File(filesDir, "resolv.conf")
        val dnsList = LinkedHashSet<String>()

        try {
            val cm = getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
            if (cm != null) {
                val activeNetwork = cm.activeNetwork
                val linkProps = cm.getLinkProperties(activeNetwork)
                linkProps?.dnsServers?.forEach { addr ->
                    val ip = addr.hostAddress
                    // Prefer IPv4 for QEMU SLIRP user-mode NAT routing
                    if (!ip.isNullOrBlank() && !ip.contains(":")) {
                        dnsList.add(ip)
                    }
                }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Could not fetch active network DNS: ${e.message}")
        }

        // Always include Google and Cloudflare DNS as rock-solid fallbacks
        dnsList.add("8.8.8.8")
        dnsList.add("1.1.1.1")
        dnsList.add("8.8.4.4")

        try {
            resolvFile.parentFile?.mkdirs()
            resolvFile.printWriter().use { out ->
                out.println("# RedBox QEMU SLIRP DNS Configuration")
                dnsList.forEach { dns ->
                    out.println("nameserver $dns")
                }
            }
            Log.i(TAG, "Generated resolv.conf at ${resolvFile.absolutePath} with: ${dnsList.joinToString(", ")}")
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to write resolv.conf", e)
        }

        return resolvFile.absolutePath
    }
}