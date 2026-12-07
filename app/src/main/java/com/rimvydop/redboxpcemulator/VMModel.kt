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
    val tcgCache: String = "512 MB",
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

    // v1.4.0 Performance & Control Upgrades (backward-compatible defaults)
    val usbController: String = "XHCI",          // "XHCI" (USB 3.0 event-driven) or "UHCI" (Legacy USB 1.1)
    val pointerMode: String = "Tablet",          // "Tablet" (Direct Touch + Trackpad) or "Mouse" (Relative only)
    val disableHpet: Boolean = true,             // -machine ...,hpet=off for faster Windows TCG
    val virtioIoThread: Boolean = true,          // Dedicated disk iothread for VirtIO Block / SCSI
    val bigCorePinning: Boolean = true,          // Big.LITTLE performance core affinity + ADPF
    val portForwards: String = ""                // SLIRP hostfwd rules e.g. "tcp:2222-22,tcp:8080-80"
)
