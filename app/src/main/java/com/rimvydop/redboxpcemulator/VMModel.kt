package com.rimvydop.redboxpcemulator

data class VMModel(
    val name: String,
    val architecture: String,
    val ram: String,
    val cpuCores: String,
    val diskImage: String,
    val diskImageName: String,
    val isoImage: String,
    val isoImageName: String,
    val driverIsoImage: String = "",
    val driverIsoImageName: String = "",
    val sharedDiskImage: String = "",
    val sharedDiskImageName: String = "",
    val sharedFolderEnabled: Boolean = false,
    val sharedFolderLastFileName: String = "",

    // Performance
    val performancePreset: String = "Balanced",
    val cpuModel: String = "Default",
    val cpuFlags: String = "",
    val tcgCache: String = "256 MB",
    val multiThreadedTcg: Boolean = true,
    val machineType: String = "pc",

    // Storage
    val diskInterface: String = "AHCI",

    // Display
    val displayAdapter: String = "Standard VGA",
    val threeDAcceleration: Boolean = false,
    val graphicsEngine: String = "RGE",

    // Network
    val networkEnabled: Boolean = true,
    val networkAdapter: String = "Realtek RTL8139",
    val networkMode: String = "User (NAT)",

    // Advanced
    val qemuParams: String = "",

    // Guest RTC / BIOS date
    val biosDate: String = "Default",

    // Audio
    val soundCard: String = "Intel HDA",
    val audioBackend: String = "Default",
    val bootPriority: String = "Hard Disk First",
    val firmwareMode: String = "Legacy BIOS",
    val highPriority: Boolean = true,

    // v1.4.2 Performance & Control Upgrades (backward-compatible safe defaults)
    val usbController: String = "XHCI",          // "XHCI" (USB 3.0 event-driven) or "UHCI" (Legacy USB 1.1)
    val pointerMode: String = "Tablet",          // "Tablet" (Direct Touch + Virtual Trackpad) or "Mouse"
    val disableHpet: Boolean = false,            // Optional -machine ...,hpet=off (best for Linux/1-core)
    val virtioIoThread: Boolean = false,         // Optional experimental VirtIO iothread (aio=threads already async)
    val bigCorePinning: Boolean = true,          // EAS Turbo scheduling + gentle thread priority
    val portForwards: String = "",               // SLIRP hostfwd rules e.g. "tcp:2222-22,tcp:8080-80"

    // v1.5.0 Hardware, Optimization & Workspace Upgrades (backward-compatible defaults)
    val displayResolution: String = "Auto",      // "Auto", "800x600", "1024x768", "1280x720", "1366x768", "1920x1080"
    val vramMb: Int = 32,                        // 16, 32, or 64 MB guest display VRAM
    val diskCacheMode: String = "Writeback",     // "Writeback" (Safe) or "Turbo (No-Flush)" (2x-4x faster SAF I/O)
    val bootMenu: Boolean = false,               // -boot menu=on (interactive Esc/F12 BIOS boot menu)
    val virtioBalloon: Boolean = false,          // -device virtio-balloon-pci (reclaim unused guest RAM)
    val usbDriveImage: String = "",              // Virtual USB Flash Drive URI/path (usb-storage)
    val usbDriveImageName: String = "",          // Virtual USB Flash Drive display name
    val notes: String = "",                      // Per-VM user notes (keys, SSH commands, setup notes)
    val isFavorite: Boolean = false,             // Pin favorite VMs to top of Library
    val lastRunEpochMs: Long = 0L,               // Last boot timestamp (ms)
    val totalRuntimeSeconds: Long = 0L,          // Total accumulated VM runtime (seconds)

    // v2.0.0 Core Engine 2.0 Upgrades (backward-compatible defaults)
    val floppyImage: String = "",                // Optional 1.44 MB floppy A: (.img/.ima/.flp)
    val floppyImageName: String = "",            // Floppy image display name
    val sandboxMode: Boolean = false,            // Ephemeral -snapshot boot (discards disk writes on exit)
    val sharedFolderMode: String = "VVFAT",      // "VVFAT" (Windows/DOS) or "VirtIO-9P" (Linux live)
    val enableKvm: Boolean = false               // Optional hardware KVM (/dev/kvm) with safe TCG fallback
)
