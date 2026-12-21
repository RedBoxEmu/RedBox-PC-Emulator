package com.rimvydop.redboxpcemulator

object QemuIpc {

    // Main process -> QEMU process
    const val MSG_START_VM = 1
    const val MSG_STOP_VM = 2

    const val MSG_SET_SURFACE = 3
    const val MSG_CLEAR_SURFACE = 4

    const val MSG_MOUSE_MOVE = 5
    const val MSG_MOUSE_BUTTON = 6
    const val MSG_KEYBOARD_KEY = 7

    // v1.4.0: Direct Touch absolute pointer + RGE refresh rate cap
    const val MSG_MOUSE_ABS = 8
    const val MSG_SET_RGE_FPS = 9

    // v2.0.0 Milestone 1: Live QMP Power, Snapshots, Hot-Swap & Monitor IPC
    const val MSG_VM_PAUSE = 10
    const val MSG_VM_RESUME = 11
    const val MSG_VM_ACPI_POWERDOWN = 12
    const val MSG_VM_RESET = 13
    const val MSG_SNAPSHOT_LIST = 14
    const val MSG_SNAPSHOT_SAVE = 15
    const val MSG_SNAPSHOT_LOAD = 16
    const val MSG_SNAPSHOT_DELETE = 17
    const val MSG_HOTSWAP_CDROM = 18
    const val MSG_EJECT_CDROM = 19
    const val MSG_MONITOR_CMD = 20

    // v2.0.0 Milestone 2: RGE v3.0 GPU Shader & Hardware Mode Live Control
    const val MSG_SET_RGE_SHADER = 21
    const val MSG_SET_RGE_GPU_MODE = 22

    // v2.0.0 Final: Live Audio Master Volume / Mute IPC
    const val MSG_SET_AUDIO_VOLUME = 23

    // QEMU process -> Main process
    const val MSG_VM_STARTING = 100
    const val MSG_VM_RUNNING = 101
    const val MSG_VM_STOPPING = 102
    const val MSG_VM_STOPPED = 103
    const val MSG_VM_ERROR = 104
    const val MSG_RGE_TELEMETRY = 105
    const val MSG_QMP_RESULT = 106
    const val MSG_SNAPSHOT_LIST_RESULT = 107
    const val MSG_VM_PAUSED_STATE = 108

    // VM configuration Bundle keys
    const val KEY_ARCHITECTURE = "architecture"
    const val KEY_RAM_MB = "ram_mb"
    const val KEY_CPU_CORES = "cpu_cores"

    const val KEY_CPU_MODEL = "cpu_model"
    const val KEY_CPU_FLAGS = "cpu_flags"
    const val KEY_TCG_CACHE_MB = "tcg_cache_mb"
    const val KEY_MULTI_THREADED_TCG = "multi_threaded_tcg"

    const val KEY_MACHINE_TYPE = "machine_type"
    const val KEY_DISK_INTERFACE = "disk_interface"
    const val KEY_DISPLAY_ADAPTER = "display_adapter"

    const val KEY_NETWORK_ENABLED = "network_enabled"
    const val KEY_NETWORK_ADAPTER = "network_adapter"
    const val KEY_NETWORK_MODE = "network_mode"

    // Advanced QEMU command-line parameters
    const val KEY_QEMU_PARAMS = "qemu_params"

    // Guest RTC / BIOS date
    const val KEY_BIOS_DATE = "bios_date"

    // Audio
    const val KEY_SOUND_CARD = "sound_card"
    const val KEY_AUDIO_VOLUME = "audio_volume"

    // v1.4.0 Performance & Control options
    const val KEY_USB_CONTROLLER = "usb_controller"
    const val KEY_POINTER_MODE = "pointer_mode"
    const val KEY_DISABLE_HPET = "disable_hpet"
    const val KEY_VIRTIO_IOTHREAD = "virtio_iothread"
    const val KEY_BIG_CORE_PINNING = "big_core_pinning"
    const val KEY_PORT_FORWARDS = "port_forwards"

    // v1.5.0 Hardware & Deep Optimization options
    const val KEY_DISPLAY_RESOLUTION = "display_resolution"
    const val KEY_VRAM_MB = "vram_mb"
    const val KEY_DISK_CACHE_MODE = "disk_cache_mode"
    const val KEY_BOOT_MENU = "boot_menu"
    const val KEY_VIRTIO_BALLOON = "virtio_balloon"
    const val KEY_USB_DRIVE_URI = "usb_drive_uri"
    const val KEY_USB_DRIVE_NAME = "usb_drive_name"

    // v2.0.0 Core Engine 2.0 options & QMP control keys
    const val KEY_VM_NAME = "vm_name"
    const val KEY_SANDBOX_MODE = "sandbox_mode"
    const val KEY_FLOPPY_URI = "floppy_uri"
    const val KEY_FLOPPY_NAME = "floppy_name"
    const val KEY_SHARED_FOLDER_MODE = "shared_folder_mode"
    const val KEY_ENABLE_KVM = "enable_kvm"
    const val KEY_EFFECTIVE_RAM_MB = "effective_ram_mb"
    const val KEY_REQUESTED_RAM_MB = "requested_ram_mb"
    const val KEY_RAM_CLAMPED = "ram_clamped"
    const val KEY_EFFECTIVE_TCG_MB = "effective_tcg_mb"
    const val KEY_REQUESTED_TCG_MB = "requested_tcg_mb"
    const val KEY_BELOW_4G_MB = "below_4g_mb"
    const val KEY_ABOVE_4G_MB = "above_4g_mb"
    const val KEY_RGE_GPU_SWAP_COUNT = "rge_gpu_swap_count"
    const val KEY_DIAGNOSTIC_NOTE = "diagnostic_note"
    const val KEY_SNAPSHOT_NAME = "snapshot_name"
    const val KEY_SNAPSHOTS_ENCODED = "snapshots_encoded"
    const val KEY_HOTSWAP_DEVICE_ID = "hotswap_device_id"
    const val KEY_HOTSWAP_URI = "hotswap_uri"
    const val KEY_MONITOR_CMD = "monitor_cmd"
    const val KEY_QMP_ACTION = "qmp_action"
    const val KEY_QMP_OK = "qmp_ok"
    const val KEY_QMP_OUTPUT = "qmp_output"
    const val KEY_VM_IS_PAUSED = "vm_is_paused"

    // File descriptors transferred through Binder.
    const val KEY_DISK_FD = "disk_fd"
    const val KEY_ISO_FD = "iso_fd"
    const val KEY_DRIVER_ISO_FD = "driver_iso_fd"
    const val KEY_SHARED_DISK_FD = "shared_disk_fd"

    const val KEY_DISK_IMAGE_NAME = "disk_image_name"
    const val KEY_SHARED_DISK_IMAGE_NAME = "shared_disk_image_name"

    const val KEY_SHARED_FOLDER_ENABLED = "shared_folder_enabled"

    // Display
    const val KEY_SURFACE = "surface"
    const val KEY_SURFACE_WIDTH = "surface_width"
    const val KEY_SURFACE_HEIGHT = "surface_height"
    const val KEY_SURFACE_FORMAT = "surface_format"
    const val KEY_SURFACE_REFRESH_RATE = "surface_refresh_rate"

    // Mouse (relative + v1.4.0 absolute)
    const val KEY_MOUSE_DX = "mouse_dx"
    const val KEY_MOUSE_DY = "mouse_dy"
    const val KEY_MOUSE_ABS_X = "mouse_abs_x"
    const val KEY_MOUSE_ABS_Y = "mouse_abs_y"
    const val KEY_MOUSE_BUTTON = "mouse_button"
    const val KEY_MOUSE_BUTTON_DOWN = "mouse_button_down"

    // Keyboard
    const val KEY_KEYBOARD_KEY_CODE = "keyboard_key_code"
    const val KEY_KEYBOARD_KEY_DOWN = "keyboard_key_down"

    // RGE v3.0 GPU Telemetry, Thermal, Shaders & FPS control
    const val KEY_RGE_TARGET_FPS = "rge_target_fps"
    const val KEY_RGE_LIVE_FPS = "rge_live_fps"
    const val KEY_RGE_GUEST_WIDTH = "rge_guest_width"
    const val KEY_RGE_GUEST_HEIGHT = "rge_guest_height"
    const val KEY_RGE_GPU_ACTIVE = "rge_gpu_active"
    const val KEY_RGE_GPU_NAME = "rge_gpu_name"
    const val KEY_RGE_SHADER_MODE = "rge_shader_mode"
    const val KEY_RGE_GPU_ENABLED = "rge_gpu_enabled"
    const val KEY_BATTERY_TEMP_TENTHS = "battery_temp_tenths"
    const val KEY_THERMAL_STATUS = "thermal_status"

    // Status/error information
    const val KEY_STATUS = "status"
}
