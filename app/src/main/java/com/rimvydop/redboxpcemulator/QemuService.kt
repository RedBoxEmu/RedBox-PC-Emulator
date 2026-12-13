package com.rimvydop.redboxpcemulator

import android.app.ActivityManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class QemuService : Service() {

    companion object {
        private const val TAG = "RedBoxQemuService"
    }

    @Volatile
    private var nativeLoadState: RedBoxNativeLoadState = RedBoxNativeLoadState()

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

                        currentGraphicsEngine =
                            data.getString("graphics_engine", "RGE") ?: "RGE"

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

                                val graphicsEngine =
                                    data.getString(
                                        "graphics_engine",
                                        "RGE"
                                    ) ?: "RGE"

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
                                    ) && displayAdapter == "VirtIO VGA"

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
                                val effectiveRamMb = budget.effectiveRamMb
                                val effectiveTcgCacheMb = budget.effectiveTcgCacheMb
                                if (budget.wasClamped) {
                                    Log.w(
                                        TAG,
                                        "v1.5.0 MemoryGuard clamped VM to prevent lmkd kill: RAM ${ramMb}MB->${effectiveRamMb}MB, TCG ${tcgCacheMb}MB->${effectiveTcgCacheMb}MB (host total=${hostTotalMb}MB, avail=${hostAvailMb}MB)"
                                    )
                                } else {
                                    Log.i(
                                        TAG,
                                        "v1.5.0 MemoryGuard OK: RAM=${effectiveRamMb}MB, TCG=${effectiveTcgCacheMb}MB (host total=${hostTotalMb}MB, avail=${hostAvailMb}MB)"
                                    )
                                }

                                try {
                                    nativeConfigureV14Performance(
                                        usbController,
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
                                        vramMb,
                                        diskCacheMode,
                                        bootMenu,
                                        virtioBalloon,
                                        usbDriveUri,
                                        usbDriveName
                                    )
                                } catch (t: Throwable) {
                                    Log.w(TAG, "v1.5.0 native hardware config failed", t)
                                }

                                // Live RGE v2.2 Telemetry + Thermal-Aware Auto-Pacing thread
                                val telemetryActive = AtomicBoolean(true)
                                val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
                                val telemetryThread = Thread {
                                    var lastSentFps = -1
                                    var lastSentW = -1
                                    var lastSentH = -1
                                    var lastSentTemp = -1
                                    var lastSentThermal = -1
                                    var lastAutoThermalHz = 30
                                    while (telemetryActive.get() && qemuProcessActive.get()) {
                                        try {
                                            Thread.sleep(1000L)
                                            if (!telemetryActive.get() || !qemuProcessActive.get()) break
                                            val fps = RedBoxGfx.safeGetFps()
                                            val gw = RedBoxGfx.safeGetWidth()
                                            val gh = RedBoxGfx.safeGetHeight()
                                            val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                try { powerManager?.currentThermalStatus ?: 0 } catch (_: Throwable) { 0 }
                                            } else 0
                                            val batteryTempTenths = try {
                                                registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                                                    ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
                                            } catch (_: Throwable) { 0 }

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
                                                        Log.i(TAG, "v1.5.0 Thermal-aware RGE pacing -> ${desiredHz}Hz (thermal=$thermalStatus)")
                                                    } catch (_: Throwable) {}
                                                }
                                            }

                                            if (replyTo != null &&
                                                (fps != lastSentFps || gw != lastSentW || gh != lastSentH ||
                                                    batteryTempTenths != lastSentTemp || thermalStatus != lastSentThermal) &&
                                                (fps > 0 || gw > 0 || batteryTempTenths > 0)
                                            ) {
                                                lastSentFps = fps
                                                lastSentW = gw
                                                lastSentH = gh
                                                lastSentTemp = batteryTempTenths
                                                lastSentThermal = thermalStatus
                                                val msg = Message.obtain(null, QemuIpc.MSG_RGE_TELEMETRY).apply {
                                                    this.data = Bundle().apply {
                                                        putInt(QemuIpc.KEY_RGE_LIVE_FPS, fps)
                                                        putInt(QemuIpc.KEY_RGE_GUEST_WIDTH, gw)
                                                        putInt(QemuIpc.KEY_RGE_GUEST_HEIGHT, gh)
                                                        putInt(QemuIpc.KEY_BATTERY_TEMP_TENTHS, batteryTempTenths)
                                                        putInt(QemuIpc.KEY_THERMAL_STATUS, thermalStatus)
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
                                    "Launch config: RAM=${effectiveRamMb}MB, cores=$cpuCores, cpu=$cpuModel, machine=$machineType, disk=$diskInterface, display=$displayAdapter, 3D=$threeDAcceleration, network=$networkEnabled, sound=$soundCard, boot=$bootPriority, firmware=$firmwareMode, highPriority=$highPriority, MTTCG=$multiThreadedTcg, TCG=${effectiveTcgCacheMb}MB, usb=$usbController, ptr=$pointerMode, hpetOff=$disableHpet, ioThread=$virtioIoThread"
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
                                        cpuModel,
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
                            Log.i(TAG, "v1.5.1 RGE refresh rate updated live -> $targetFps Hz")
                        } catch (error: Throwable) {
                            Log.w(TAG, "Could not update RGE refresh rate", error)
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

    override fun onDestroy() {
        Log.d(
            TAG,
            "QemuService destroyed. PID=${android.os.Process.myPid()}"
        )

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
                    val destination =
                        if (relativePath.isEmpty()) {
                            root
                        } else {
                            File(
                                root,
                                relativePath
                            )
                        }

                    destination.parentFile?.mkdirs()

                    assets.open(assetPath).use { input ->
                        destination.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }

                    Log.d(
                        TAG,
                        "Extracted firmware: ${destination.absolutePath}"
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