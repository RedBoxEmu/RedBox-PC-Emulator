package com.rimvydop.redboxpcemulator

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rimvydop.redboxpcemulator.advertising.AdMobManager
import com.rimvydop.redboxpcemulator.advertising.RewardedAdManager
import com.rimvydop.redboxpcemulator.download.DownloadState
import com.rimvydop.redboxpcemulator.download.RedBoxDownloadManager
import com.rimvydop.redboxpcemulator.download.RedBoxDownloadManagerDialog
import com.rimvydop.redboxpcemulator.marketplace.MarketplaceAdCoordinator
import com.rimvydop.redboxpcemulator.marketplace.MarketplaceDownloadAdDialog
import com.rimvydop.redboxpcemulator.marketplace.MarketplaceOptionalRewardSupportCard
import com.rimvydop.redboxpcemulator.marketplace.MarketplaceSponsoredBannerSlot
import com.rimvydop.redboxpcemulator.marketplace.MarketplaceSponsoredNativeSlot
import com.rimvydop.redboxpcemulator.marketplace.shouldShowNativeAdsInCategoryList
import com.rimvydop.redboxpcemulator.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt

enum class MarketplaceCategory(
    val id: String,
    val title: String,
    val shortTitle: String
) {
    ALL("all", "For you", "All"),
    PRECONFIGURED_VMS("preconfigured_vms", "Preconfigured VMs", "Prebuilt"),
    FREE_OS("free_os", "Free OS", "OS"),
    DRIVERS("drivers", "Drivers", "Drivers"),
    RETRO_GAMES("retro_games", "Retro Games", "Games"),
    OLD_FIREFOX("old_firefox", "Old Firefox", "Firefox"),
    APPS("apps", "Additional Apps", "Apps")
}

data class PreconfiguredVmProfile(
    val id: String,
    val name: String,
    val badge: String,
    val summary: String,
    val specsLine: String,
    val accentHex: Long,
    val template: VMModel
)

object RedBoxPreconfiguredVmCatalog {
    val profiles: List<PreconfiguredVmProfile> = listOf(
        PreconfiguredVmProfile(
            id = "prebuilt_win11_pro",
            name = "Windows 11 Pro (NVMe + Q35)",
            badge = "MODERN PC",
            summary = "Pre-tuned x86_64 Windows 11 profile with full 4 GB RAM, UEFI (EDK2), Q35 PCIe, native NVMe SSD & VirtIO VGA.",
            specsLine = "4096 MB · 4C Haswell · Q35 · NVMe · UEFI · VirtIO VGA",
            accentHex = 0xFF0A84FF,
            template = VMModel(
                name = "Windows 11 Pro",
                architecture = "x86_64",
                ram = "4096 MB",
                cpuCores = "4 cores",
                diskImage = "",
                diskImageName = "",
                isoImage = "",
                isoImageName = "",
                performancePreset = "Performance",
                cpuModel = "Haswell",
                tcgCache = "512 MB",
                multiThreadedTcg = true,
                machineType = "q35",
                diskInterface = "NVMe",
                displayAdapter = "VirtIO VGA",
                graphicsEngine = "RGE",
                networkEnabled = true,
                networkAdapter = "Intel E1000E",
                soundCard = "Intel HDA",
                firmwareMode = "UEFI (EDK2)",
                usbController = "XHCI",
                pointerMode = "Tablet",
                displayResolution = "1280x720",
                vramMb = 64,
                diskCacheMode = "Turbo (No-Flush)",
                notes = "Preconfigured VM Market profile: Attach your Windows 11 ISO or QCOW2/IMG disk in Edit VM -> Storage. Mount VirtIO-Win ISO for GPU drivers."
            )
        ),
        PreconfiguredVmProfile(
            id = "prebuilt_win10_perf",
            name = "Windows 10 Performance Edition",
            badge = "POPULAR",
            summary = "Balanced Windows 10 x64 workstation with full 4096 MB RAM, Q35 NVMe SSD, RGE v3.0 GPU & Turbo Disk I/O.",
            specsLine = "4096 MB · 4C Haswell · Q35 · NVMe · Standard VGA",
            accentHex = 0xFF00B4D8,
            template = VMModel(
                name = "Windows 10 Pro",
                architecture = "x86_64",
                ram = "4096 MB",
                cpuCores = "4 cores",
                diskImage = "",
                diskImageName = "",
                isoImage = "",
                isoImageName = "",
                performancePreset = "Performance",
                cpuModel = "Haswell",
                tcgCache = "512 MB",
                multiThreadedTcg = true,
                machineType = "q35",
                diskInterface = "NVMe",
                displayAdapter = "Standard VGA",
                graphicsEngine = "RGE",
                networkEnabled = true,
                networkAdapter = "Intel E1000E",
                soundCard = "Intel HDA",
                firmwareMode = "Legacy BIOS",
                usbController = "XHCI",
                pointerMode = "Tablet",
                displayResolution = "1280x720",
                vramMb = 32,
                diskCacheMode = "Turbo (No-Flush)",
                notes = "Preconfigured VM Market profile: Ready for Windows 10 ISO or imported QCOW2/IMG/VHD disk."
            )
        ),
        PreconfiguredVmProfile(
            id = "prebuilt_win7_ult",
            name = "Windows 7 Ultimate SP1",
            badge = "FAST",
            summary = "Snappy Windows 7 x64 setup with AHCI SATA, UHCI plug-and-play touch/mouse, SandyBridge 4-core & Intel HDA.",
            specsLine = "2048 MB · 4C SandyBridge · PC · AHCI · UHCI",
            accentHex = 0xFF38BDF8,
            template = VMModel(
                name = "Windows 7 Ultimate",
                architecture = "x86_64",
                ram = "2048 MB",
                cpuCores = "4 cores",
                diskImage = "",
                diskImageName = "",
                isoImage = "",
                isoImageName = "",
                performancePreset = "Balanced",
                cpuModel = "SandyBridge",
                tcgCache = "256 MB",
                multiThreadedTcg = true,
                machineType = "pc",
                diskInterface = "AHCI",
                displayAdapter = "Standard VGA",
                graphicsEngine = "RGE",
                networkEnabled = true,
                networkAdapter = "Intel E1000",
                soundCard = "Intel HDA",
                usbController = "UHCI",
                pointerMode = "Tablet",
                displayResolution = "1280x720",
                vramMb = 32,
                diskCacheMode = "Turbo (No-Flush)",
                notes = "Preconfigured VM Market profile: UHCI keeps touch/mouse working out of the box on Windows 7 SP1."
            )
        ),
        PreconfiguredVmProfile(
            id = "prebuilt_winxp_retro",
            name = "Windows XP SP3 Retro Gaming",
            badge = "RETRO",
            summary = "Blazing-fast XP SP3 x86 setup with IDE disk (zero F6 driver errors), Standard VGA, Core Duo 32-bit, AC97 audio & UHCI mouse.",
            specsLine = "1024 MB · 2C Core Duo · PC · IDE · Standard VGA · AC97",
            accentHex = 0xFF22C55E,
            template = VMModel(
                name = "Windows XP SP3",
                architecture = "x86",
                ram = "1024 MB",
                cpuCores = "2 cores",
                diskImage = "",
                diskImageName = "",
                isoImage = "",
                isoImageName = "",
                performancePreset = "Compatibility",
                cpuModel = "coreduo",
                tcgCache = "256 MB",
                multiThreadedTcg = true,
                machineType = "pc",
                diskInterface = "IDE",
                displayAdapter = "Standard VGA",
                graphicsEngine = "RGE",
                networkEnabled = true,
                networkAdapter = "Realtek RTL8139",
                soundCard = "AC97",
                usbController = "UHCI",
                pointerMode = "Tablet",
                displayResolution = "1024x768",
                vramMb = 32,
                notes = "Preconfigured VM Market profile: Ideal for Windows XP SP3 x86 software and classic 2000s PC games."
            )
        ),
        PreconfiguredVmProfile(
            id = "prebuilt_win98_vintage",
            name = "Windows 98 SE Vintage Rig",
            badge = "VINTAGE",
            summary = "Authentic 90s PC config: 256 MB RAM, single-core Atom N270, IDE, Cirrus VGA & Sound Blaster 16.",
            specsLine = "256 MB · 1C Atom N270 · PC · IDE · Cirrus · SB16",
            accentHex = 0xFFF59E0B,
            template = VMModel(
                name = "Windows 98 SE",
                architecture = "x86",
                ram = "256 MB",
                cpuCores = "1 core",
                diskImage = "",
                diskImageName = "",
                isoImage = "",
                isoImageName = "",
                performancePreset = "Compatibility",
                cpuModel = "n270",
                tcgCache = "128 MB",
                multiThreadedTcg = false,
                machineType = "pc",
                diskInterface = "IDE",
                displayAdapter = "Cirrus VGA",
                graphicsEngine = "RGE",
                networkEnabled = true,
                networkAdapter = "NE2000 (PCI)",
                soundCard = "Sound Blaster 16",
                usbController = "UHCI",
                pointerMode = "Mouse",
                disableHpet = true,
                displayResolution = "800x600",
                vramMb = 16,
                notes = "Preconfigured VM Market profile: Pair with RGE CRT Scanlines shader for authentic retro feel."
            )
        ),
        PreconfiguredVmProfile(
            id = "prebuilt_ubuntu_workstation",
            name = "Ubuntu / Xubuntu 24.04 Studio",
            badge = "LINUX",
            summary = "Modern Linux desktop tuned with Skylake 4C, Q35 NVMe, VirtIO GPU (PCI), VirtIO Sound, VirtIO-9P & HPET Off.",
            specsLine = "4096 MB · 4C Skylake · Q35 · NVMe · VirtIO GPU · 9P",
            accentHex = 0xFFE95420,
            template = VMModel(
                name = "Ubuntu Linux Workstation",
                architecture = "x86_64",
                ram = "4096 MB",
                cpuCores = "4 cores",
                diskImage = "",
                diskImageName = "",
                isoImage = "",
                isoImageName = "",
                performancePreset = "Performance",
                cpuModel = "Skylake-Client",
                tcgCache = "512 MB",
                multiThreadedTcg = true,
                machineType = "q35",
                diskInterface = "NVMe",
                displayAdapter = "VirtIO GPU (PCI)",
                graphicsEngine = "RGE",
                networkEnabled = true,
                networkAdapter = "VirtIO Network",
                soundCard = "VirtIO Sound",
                usbController = "XHCI",
                pointerMode = "Tablet",
                disableHpet = true,
                virtioBalloon = true,
                displayResolution = "1280x720",
                vramMb = 64,
                diskCacheMode = "Turbo (No-Flush)",
                sharedFolderMode = "VirtIO-9P",
                notes = "Preconfigured VM Market profile: Full VirtIO paravirtualized stack + VirtIO-9P live host folder sharing."
            )
        ),
        PreconfiguredVmProfile(
            id = "prebuilt_alpine_dev",
            name = "Alpine Linux Dev & SSH Server",
            badge = "DEVOPS",
            summary = "Lightweight headless/desktop Linux VM with VirtIO Block, zero audio overhead & SSH port forward (tcp:2222-22).",
            specsLine = "1024 MB · 4C Skylake · Q35 · VirtIO Blk · SSH :2222",
            accentHex = 0xFF0D9488,
            template = VMModel(
                name = "Alpine Dev Server",
                architecture = "x86_64",
                ram = "1024 MB",
                cpuCores = "4 cores",
                diskImage = "",
                diskImageName = "",
                isoImage = "",
                isoImageName = "",
                performancePreset = "Performance",
                cpuModel = "Skylake-Client",
                tcgCache = "256 MB",
                multiThreadedTcg = true,
                machineType = "q35",
                diskInterface = "VirtIO Block",
                displayAdapter = "VirtIO VGA",
                graphicsEngine = "RGE",
                networkEnabled = true,
                networkAdapter = "VirtIO Network",
                soundCard = "None (Max Speed)",
                usbController = "XHCI",
                pointerMode = "Tablet",
                disableHpet = true,
                virtioBalloon = true,
                portForwards = "tcp:2222-22,tcp:8080-80",
                diskCacheMode = "Turbo (No-Flush)",
                sharedFolderMode = "VirtIO-9P",
                notes = "Preconfigured VM Market profile: Connect over SSH via localhost:2222 once sshd is enabled."
            )
        ),
        PreconfiguredVmProfile(
            id = "prebuilt_reactos_dos",
            name = "ReactOS / Open-Source NT PC",
            badge = "OPEN SOURCE",
            summary = "Tested ReactOS 0.4.15 configuration with PC (i440FX), IDE storage, Standard VGA, AC97 sound & RTL8139.",
            specsLine = "1024 MB · 2C Core 2 Duo · PC · IDE · AC97 · RTL8139",
            accentHex = 0xFF8B5CF6,
            template = VMModel(
                name = "ReactOS PC",
                architecture = "x86",
                ram = "1024 MB",
                cpuCores = "2 cores",
                diskImage = "",
                diskImageName = "",
                isoImage = "",
                isoImageName = "",
                performancePreset = "Compatibility",
                cpuModel = "core2duo",
                tcgCache = "256 MB",
                multiThreadedTcg = true,
                machineType = "pc",
                diskInterface = "IDE",
                displayAdapter = "Standard VGA",
                graphicsEngine = "RGE",
                networkEnabled = true,
                networkAdapter = "Realtek RTL8139",
                soundCard = "AC97",
                usbController = "UHCI",
                pointerMode = "Tablet",
                displayResolution = "1024x768",
                vramMb = 32,
                notes = "Preconfigured VM Market profile: Download ReactOS LiveCD from Market -> Free OS and mount in 1 tap."
            )
        )
    )
}

data class MarketplaceReview(
    val author: String,
    val rating: Int,
    val date: String,
    val comment: String
)

data class MarketplaceItem(
    val id: String,
    val name: String,
    val developer: String,
    val category: MarketplaceCategory,
    val version: String,
    val sizeLabel: String,
    val targetOs: String,
    val baseRating: Float,
    val baseDownloads: Int,
    val shortSummary: String,
    val description: String,
    val highlights: List<String>,
    val tags: List<String>,
    val fileName: String,
    val downloadUrl: String,
    val isIso: Boolean = false,
    val accentHex: Long,
    val iconKey: String,
    val defaultReviews: List<MarketplaceReview>
)

object RedBoxMarketplaceCatalog {
    val items: List<MarketplaceItem> = listOf(
        // ====================================================================
        // BOOTABLE FREE OS (v1.4.0)
        // ====================================================================
        MarketplaceItem(
            id = "tinycore-linux-15",
            name = "TinyCore Linux 15 (Boot ISO)",
            developer = "TinyCore Project",
            category = MarketplaceCategory.FREE_OS,
            version = "15.x",
            sizeLabel = "~23 MB",
            targetOs = "x86 / x86_64",
            baseRating = 4.9f,
            baseDownloads = 22840,
            shortSummary = "Ultra-tiny 23 MB graphical Linux desktop that boots in seconds",
            description = "TinyCore Linux packs a full graphical FLTK desktop into just 23 MB! Save the ISO to Downloads, mount it as Primary ISO in any RedBox VM (128-512 MB RAM), and boot straight to a lightning-fast desktop.",
            highlights = listOf(
                "Boots in ~10 Seconds on TCG",
                "Tiny 23 MB Full GUI Desktop",
                "Great RGE v2 & Network Test"
            ),
            tags = listOf("Bootable ISO", "Linux", "Ultra-Light", "GUI"),
            fileName = "TinyCore-current.iso",
            downloadUrl = "https://distro.ibiblio.org/tinycorelinux/15.x/x86/release/TinyCore-current.iso",
            isIso = true,
            accentHex = 0xFF0097A7,
            iconKey = "os_linux",
            defaultReviews = listOf(
                MarketplaceReview("SpeedRunner", 5, "Dec 2026", "Booted into a full desktop in under 12 seconds with RGE v2 + XHCI!")
            )
        ),
        MarketplaceItem(
            id = "alpine-linux-virt",
            name = "Alpine Linux Virt (x86_64 ISO)",
            developer = "Alpine Linux Team",
            category = MarketplaceCategory.FREE_OS,
            version = "3.20.3",
            sizeLabel = "~65 MB",
            targetOs = "x86_64 VM",
            baseRating = 4.9f,
            baseDownloads = 17910,
            shortSummary = "Lightweight VM-optimized Linux built specifically for VirtIO/QEMU",
            description = "Alpine Linux Virtual edition ships with built-in VirtIO SCSI, VirtIO Network, and XHCI drivers for maximum speed inside RedBox. Ideal for Linux terminal workflows, SSH port forwarding, and lightweight servers.",
            highlights = listOf(
                "Built-in VirtIO & XHCI Drivers",
                "Runs Fast in 256-512 MB RAM",
                "Perfect for Port Forwarding"
            ),
            tags = listOf("Bootable ISO", "Linux", "x86_64", "VirtIO"),
            fileName = "alpine-virt-3.20.3-x86_64.iso",
            downloadUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.20/releases/x86_64/alpine-virt-3.20.3-x86_64.iso",
            isIso = true,
            accentHex = 0xFF0D47A1,
            iconKey = "os_linux",
            defaultReviews = listOf(
                MarketplaceReview("LinuxDev", 5, "Dec 2026", "Paired with VirtIO SCSI + IOThread and SSH port forward tcp:2222-22 — blazing fast!")
            )
        ),
        MarketplaceItem(
            id = "alpine-linux-standard",
            name = "Alpine Linux Standard (x86_64)",
            developer = "Alpine Linux Team",
            category = MarketplaceCategory.FREE_OS,
            version = "3.20.3",
            sizeLabel = "~200 MB",
            targetOs = "x86_64 PC",
            baseRating = 4.8f,
            baseDownloads = 13650,
            shortSummary = "Full standard Alpine Linux ISO with expanded packages & desktop tools",
            description = "Standard Alpine Linux installation ISO including broader hardware drivers and offline base packages. Supports installing XFCE or Fluxbox desktop via setup-desktop over RedBox's SLIRP internet.",
            highlights = listOf(
                "Full Standard Live/Install ISO",
                "Supports XFCE Desktop Setup",
                "Works with UEFI or Legacy BIOS"
            ),
            tags = listOf("Bootable ISO", "Linux", "Desktop", "UEFI"),
            fileName = "alpine-standard-3.20.3-x86_64.iso",
            downloadUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.20/releases/x86_64/alpine-standard-3.20.3-x86_64.iso",
            isIso = true,
            accentHex = 0xFF1565C0,
            iconKey = "os_linux",
            defaultReviews = listOf(
                MarketplaceReview("Mantas", 5, "Dec 2026", "Smooth installation to AHCI disk and internet worked immediately.")
            )
        ),
        MarketplaceItem(
            id = "freedos-1-3-live",
            name = "FreeDOS 1.3 LiveCD",
            developer = "FreeDOS Project",
            category = MarketplaceCategory.FREE_OS,
            version = "1.3",
            sizeLabel = "~404 MB",
            targetOs = "x86 / DOS",
            baseRating = 4.8f,
            baseDownloads = 19540,
            shortSummary = "Classic open-source DOS operating system for retro games & apps",
            description = "Official FreeDOS 1.3 LiveCD archive packed with classic DOS utilities, compilers, and retro games. Use RedBox Marketplace 2.0's built-in 1-tap Extract ISO button and boot instantly with Sound Blaster 16 audio!",
            highlights = listOf(
                "Authentic DOS Environment",
                "1-Tap Built-in ZIP Extractor",
                "Sound Blaster 16 Compatible"
            ),
            tags = listOf("DOS", "Retro OS", "Open Source", "SB16"),
            fileName = "FD13-LiveCD.zip",
            downloadUrl = "https://www.ibiblio.org/pub/micro/pc-stuff/freedos/files/distributions/1.3/official/FD13-LiveCD.zip",
            isIso = false,
            accentHex = 0xFF3949AB,
            iconKey = "os_dos",
            defaultReviews = listOf(
                MarketplaceReview("DosMaster", 5, "Dec 2026", "Instant boot with Atom N270 + SB16 preset!")
            )
        ),
        MarketplaceItem(
            id = "tinycore-pure64-15",
            name = "TinyCorePure64 15 (64-bit ISO)",
            developer = "TinyCore Project",
            category = MarketplaceCategory.FREE_OS,
            version = "15.x x64",
            sizeLabel = "~32 MB",
            targetOs = "x86_64 PC",
            baseRating = 4.9f,
            baseDownloads = 14820,
            shortSummary = "Pure 64-bit 32 MB graphical Linux desktop that boots straight from ISO",
            description = "The 64-bit x86_64 edition of TinyCore Linux with a fast FLTK desktop and modern 64-bit kernel. Download and tap 'Create Instant Live VM' to boot in seconds with zero hard disk image required!",
            highlights = listOf(
                "Pure x86_64 64-bit Desktop",
                "Instant LiveCD Boot (No Disk)",
                "Tiny 32 MB Download"
            ),
            tags = listOf("Bootable ISO", "Linux", "x86_64", "GUI", "v1.5"),
            fileName = "TinyCorePure64-current.iso",
            downloadUrl = "https://distro.ibiblio.org/tinycorelinux/15.x/x86_64/release/TinyCorePure64-current.iso",
            isIso = true,
            accentHex = 0xFF00838F,
            iconKey = "os_linux",
            defaultReviews = listOf(
                MarketplaceReview("Core64", 5, "Dec 2026", "Tapped Create Live VM and hit the desktop in 10 seconds flat!")
            )
        ),
        MarketplaceItem(
            id = "slitaz-core64",
            name = "SliTaz Rolling Core64 (Desktop)",
            developer = "SliTaz GNU/Linux",
            category = MarketplaceCategory.FREE_OS,
            version = "Rolling x64",
            sizeLabel = "~58 MB",
            targetOs = "x86_64 PC",
            baseRating = 4.8f,
            baseDownloads = 11960,
            shortSummary = "Complete 58 MB Openbox desktop with web browser, editor & tools",
            description = "SliTaz Rolling Core64 packs an entire lightweight desktop environment (Openbox + PCManFM + browser + networking tools) into a 58 MB bootable ISO. Runs super smoothly with RedBox RGE v2.2!",
            highlights = listOf(
                "Full Openbox Desktop in 58 MB",
                "Browser & Apps Included",
                "1-Tap LiveCD VM Ready"
            ),
            tags = listOf("Bootable ISO", "Linux", "Desktop", "Light", "v1.5"),
            fileName = "slitaz-rolling-core64.iso",
            downloadUrl = "https://mirror.slitaz.org/iso/rolling/slitaz-rolling-core64.iso",
            isIso = true,
            accentHex = 0xFF558B2F,
            iconKey = "os_linux",
            defaultReviews = listOf(
                MarketplaceReview("Lukas", 5, "Dec 2026", "Shockingly full desktop for 58 MB! Runs great at 1280x720.")
            )
        ),
        MarketplaceItem(
            id = "reactos-0-4-15-live",
            name = "ReactOS 0.4.15 LiveCD (Win32)",
            developer = "ReactOS Project",
            category = MarketplaceCategory.FREE_OS,
            version = "0.4.15",
            sizeLabel = "~82 MB",
            targetOs = "x86 Win32",
            baseRating = 4.7f,
            baseDownloads = 26410,
            shortSummary = "Open-source Windows-compatible OS — runs classic Win32 apps & EXE",
            description = "ReactOS is a free, open-source operating system engineered for binary compatibility with Windows XP/2003 applications and drivers. Download, tap 'Extract Bootable ISO', and launch directly via 'Create Instant Live VM'!",
            highlights = listOf(
                "Free Windows-Compatible OS",
                "1-Tap Built-in ZIP Extractor",
                "Classic Win32 Desktop & Apps"
            ),
            tags = listOf("ReactOS", "Win32", "Open Source", "LiveCD", "v1.5"),
            fileName = "ReactOS-0.4.15-x86-live.zip",
            downloadUrl = "https://sourceforge.net/projects/reactos/files/ReactOS/0.4.15/ReactOS-0.4.15-release-1-gdbb43bbaeb2-x86-live.zip/download",
            isIso = false,
            accentHex = 0xFF0277BD,
            iconKey = "os_dos",
            defaultReviews = listOf(
                MarketplaceReview("Win32Fan", 5, "Dec 2026", "Extracted ISO right inside RedBox and booted to the ReactOS desktop!")
            )
        ),

        // ====================================================================
        // DRIVERS
        // ====================================================================
        MarketplaceItem(
            id = "virtio-win-stable",
            name = "VirtIO-Win Stable Drivers ISO",
            developer = "Fedora VirtIO Project",
            category = MarketplaceCategory.DRIVERS,
            version = "Stable ISO",
            sizeLabel = "~837 MB",
            targetOs = "Win 7/10/11",
            baseRating = 4.9f,
            baseDownloads = 18420,
            shortSummary = "Official paravirtualized VirtIO disk, GPU & network drivers",
            description = "The official VirtIO-Win driver CD image for Windows guests running in QEMU/RedBox. Includes high-speed VirtIO Block storage drivers, VirtIO Network (NetKVM) gigabit drivers, VirtIO GPU/VGA display drivers, and balloon memory tools. Save to Downloads and mount as CD-ROM 2 (Driver ISO) in your VM.",
            highlights = listOf(
                "Max VirtIO Block Disk Speed",
                "VirtIO Gigabit Network Driver",
                "Mount directly as Driver ISO"
            ),
            tags = listOf("ISO Image", "Storage", "Network", "Windows 10/11"),
            fileName = "virtio-win-stable.iso",
            downloadUrl = "https://fedorapeople.org/groups/virt/virtio-win/direct-downloads/stable-virtio/virtio-win.iso",
            isIso = true,
            accentHex = 0xFF00897B,
            iconKey = "driver_iso",
            defaultReviews = listOf(
                MarketplaceReview("Alex K.", 5, "Nov 2026", "Worked right away on Windows 10 x64. VirtIO disk feels twice as fast as AHCI!"),
                MarketplaceReview("Lukas M.", 5, "Oct 2026", "Super convenient having the official ISO right inside RedBox Marketplace.")
            )
        ),
        MarketplaceItem(
            id = "virtio-win-legacy-xp",
            name = "VirtIO-Win Legacy ISO (XP / 7)",
            developer = "Fedora VirtIO Archive",
            category = MarketplaceCategory.DRIVERS,
            version = "0.1.173",
            sizeLabel = "~385 MB",
            targetOs = "Win XP / 7",
            baseRating = 4.8f,
            baseDownloads = 9340,
            shortSummary = "Signed legacy VirtIO drivers compatible with Windows XP & 7",
            description = "Curated archive release of VirtIO-Win preserving compatibility with Windows XP, Windows Vista, and Windows 7 guests. Ideal if newer VirtIO ISOs reject older Windows kernel versions.",
            highlights = listOf(
                "Windows XP & Vista Support",
                "Windows 7 Signed Drivers",
                "NetKVM + Storage Included"
            ),
            tags = listOf("ISO Image", "Windows XP", "Windows 7", "Legacy"),
            fileName = "virtio-win-0.1.173.iso",
            downloadUrl = "https://fedorapeople.org/groups/virt/virtio-win/direct-downloads/archive-virtio/virtio-win-0.1.173-9/virtio-win-0.1.173.iso",
            isIso = true,
            accentHex = 0xFF0284C7,
            iconKey = "driver_legacy",
            defaultReviews = listOf(
                MarketplaceReview("RetroFan98", 5, "Nov 2026", "Saved my Windows 7 SP1 VM! Network and VirtIO disk installed cleanly.")
            )
        ),
        MarketplaceItem(
            id = "virtio-gt-x64",
            name = "VirtIO Guest Tools (64-bit)",
            developer = "Fedora VirtIO Project",
            category = MarketplaceCategory.DRIVERS,
            version = "Latest x64",
            sizeLabel = "~28 MB",
            targetOs = "Win 64-bit",
            baseRating = 4.8f,
            baseDownloads = 12150,
            shortSummary = "Lightweight one-click MSI installer for all VirtIO drivers",
            description = "Compact 64-bit Windows MSI installer containing the essential VirtIO drivers without needing to download the full 700 MB ISO. Copy to your RedBox Shared Folder and double-click inside Windows.",
            highlights = listOf(
                "Lightweight 28 MB Installer",
                "One-Click Setup Wizard",
                "Ready for Shared Folder"
            ),
            tags = listOf("MSI Installer", "64-bit", "Fast Download"),
            fileName = "virtio-win-gt-x64.msi",
            downloadUrl = "https://fedorapeople.org/groups/virt/virtio-win/direct-downloads/stable-virtio/virtio-win-gt-x64.msi",
            isIso = false,
            accentHex = 0xFF2563EB,
            iconKey = "driver_tools",
            defaultReviews = listOf(
                MarketplaceReview("Mantas R.", 5, "Nov 2026", "Downloads in seconds and installs VirtIO network & display automatically.")
            )
        ),
        MarketplaceItem(
            id = "virtio-gt-x86",
            name = "VirtIO Guest Tools (32-bit)",
            developer = "Fedora VirtIO Project",
            category = MarketplaceCategory.DRIVERS,
            version = "Latest x86",
            sizeLabel = "~24 MB",
            targetOs = "Win 32-bit",
            baseRating = 4.7f,
            baseDownloads = 7490,
            shortSummary = "Compact 32-bit driver bundle for x86 Windows installations",
            description = "Compact 32-bit Windows MSI package bundling VirtIO storage, display, and network drivers for x86 virtual machines. Copy directly to RedBox Shared Folder for effortless offline installation.",
            highlights = listOf(
                "32-bit x86 Windows Support",
                "Small 24 MB Footprint",
                "Offline Shared Folder Ready"
            ),
            tags = listOf("MSI Installer", "32-bit", "x86"),
            fileName = "virtio-win-gt-x86.msi",
            downloadUrl = "https://fedorapeople.org/groups/virt/virtio-win/direct-downloads/stable-virtio/virtio-win-gt-x86.msi",
            isIso = false,
            accentHex = 0xFF0D9488,
            iconKey = "driver_tools",
            defaultReviews = listOf(
                MarketplaceReview("Tomas", 5, "Oct 2026", "Perfect for my lightweight 32-bit Windows 7 VM.")
            )
        ),

        // ====================================================================
        // RETRO GAMES
        // ====================================================================
        MarketplaceItem(
            id = "freedoom-classic",
            name = "Freedoom: Phase 1 & 2",
            developer = "Freedoom Project",
            category = MarketplaceCategory.RETRO_GAMES,
            version = "0.13.0",
            sizeLabel = "~29 MB",
            targetOs = "DOS / Win / Linux",
            baseRating = 4.9f,
            baseDownloads = 24650,
            shortSummary = "Complete open-source 90s retro FPS campaign (Phase 1 + 2 WADs)",
            description = "Two full-length classic 1990s first-person shooter campaigns built as free, open-source IWADs compatible with Chocolate Doom, DOS Doom engines, and Windows source ports. Pairs brilliantly with RedBox's built-in Touch Gamepad!",
            highlights = listOf(
                "Two Full Retro Campaigns",
                "Touch Gamepad Friendly",
                "Runs at 60+ FPS on TCG"
            ),
            tags = listOf("Retro FPS", "Open Source", "Gamepad Ready"),
            fileName = "freedoom-0.13.0.zip",
            downloadUrl = "https://github.com/freedoom/freedoom/releases/download/v0.13.0/freedoom-0.13.0.zip",
            accentHex = 0xFFD9381E,
            iconKey = "game_fps",
            defaultReviews = listOf(
                MarketplaceReview("DoomGuyXP", 5, "Nov 2026", "Super smooth with RGE graphics and the on-screen gamepad!"),
                MarketplaceReview("Karolis", 5, "Oct 2026", "Paired this with Chocolate Doom on WinXP. Instant nostalgia.")
            )
        ),
        MarketplaceItem(
            id = "chocolate-doom-win32",
            name = "Chocolate Doom (Win32 Engine)",
            developer = "Chocolate Doom Team",
            category = MarketplaceCategory.RETRO_GAMES,
            version = "3.0.1",
            sizeLabel = "~3.8 MB",
            targetOs = "Win XP / 7 / 10",
            baseRating = 4.8f,
            baseDownloads = 14300,
            shortSummary = "Faithful 1993 Doom engine ready to run Freedoom WADs",
            description = "An ultra-lightweight, historically accurate Doom engine for Windows guests. Extract alongside Freedoom Phase 1 & 2 to experience authentic 1993 gameplay with crisp Sound Blaster / OPL audio inside RedBox.",
            highlights = listOf(
                "Tiny 3.8 MB Portable Zip",
                "Authentic 1993 Rendering",
                "Zero 3D GPU Required"
            ),
            tags = listOf("Engine", "Portable", "Win32", "Classic"),
            fileName = "chocolate-doom-3.0.1-win32.zip",
            downloadUrl = "https://www.chocolate-doom.org/downloads/3.0.1/chocolate-doom-3.0.1-win32.zip",
            accentHex = 0xFF8D4925,
            iconKey = "game_arcade",
            defaultReviews = listOf(
                MarketplaceReview("Vytautas", 5, "Nov 2026", "Unzipped into Shared Folder and ran smoothly with zero lag.")
            )
        ),
        MarketplaceItem(
            id = "openttd-retro",
            name = "OpenTTD (Transport Tycoon)",
            developer = "OpenTTD Team",
            category = MarketplaceCategory.RETRO_GAMES,
            version = "13.4",
            sizeLabel = "~11 MB",
            targetOs = "Win XP / 7 / 10",
            baseRating = 4.9f,
            baseDownloads = 19120,
            shortSummary = "Iconic 1995 railway, road, air & sea business simulation",
            description = "Build sprawling rail networks, airports, and shipping empires in this legendary open-source recreation of Transport Tycoon Deluxe. Runs brilliantly with mouse touchpad controls and low RAM requirements.",
            highlights = listOf(
                "Classic Isometric Strategy",
                "Low CPU & RAM Usage",
                "Portable ZIP — No Install"
            ),
            tags = listOf("Strategy", "Tycoon", "Portable", "1995 Classic"),
            fileName = "openttd-13.4-windows-win32.zip",
            downloadUrl = "https://cdn.openttd.org/openttd-releases/13.4/openttd-13.4-windows-win32.zip",
            accentHex = 0xFF2E7D32,
            iconKey = "game_sim",
            defaultReviews = listOf(
                MarketplaceReview("RailBuilder", 5, "Nov 2026", "Runs effortlessly even on 2 cores. Hours of fun on my tablet!")
            )
        ),
        MarketplaceItem(
            id = "supertux-classic",
            name = "SuperTux Classic",
            developer = "SuperTux Team",
            category = MarketplaceCategory.RETRO_GAMES,
            version = "0.6.3",
            sizeLabel = "~160 MB",
            targetOs = "Win 7 / 10 / 11",
            baseRating = 4.7f,
            baseDownloads = 12580,
            shortSummary = "Colorful 2D jump-and-run platformer inspired by 16-bit classics",
            description = "Run, jump, and slide across icy worlds, forests, and castles in this beloved open-source 2D platformer. Great for testing RedBox's audio output and on-screen D-Pad + action buttons.",
            highlights = listOf(
                "Classic 2D Platformer",
                "Story Mode + Bonus Worlds",
                "Great Gamepad Showcase"
            ),
            tags = listOf("Platformer", "2D", "Open Source", "Family"),
            fileName = "SuperTux-v0.6.3-win32.msi",
            downloadUrl = "https://github.com/SuperTux/supertux/releases/download/v0.6.3/SuperTux-v0.6.3-win32.msi",
            accentHex = 0xFF0288D1,
            iconKey = "game_platform",
            defaultReviews = listOf(
                MarketplaceReview("TuxPlayer", 5, "Oct 2026", "Fun classic game, controls nicely with the RedBox gamepad overlay.")
            )
        ),

        // ====================================================================
        // OLD FIREFOX VERSIONS
        // ====================================================================
        MarketplaceItem(
            id = "firefox-2-0-0-20",
            name = "Firefox 2.0.0.20 (Win98 / 2000)",
            developer = "Mozilla Archive",
            category = MarketplaceCategory.OLD_FIREFOX,
            version = "2.0.0.20",
            sizeLabel = "~5.8 MB",
            targetOs = "Win 98 / 2000 / XP",
            baseRating = 4.8f,
            baseDownloads = 16890,
            shortSummary = "Classic 2008 browser — final official Firefox for Windows 98 & Me",
            description = "Authentic official installer straight from Mozilla's archive. Firefox 2.0.0.20 is the final release supporting Windows 98, Windows Me, and Windows NT 4.0, featuring tabbed browsing and an ultra-small memory footprint.",
            highlights = listOf(
                "Official Mozilla Archive EXE",
                "Works on Windows 98 & 2000",
                "Runs on 128 MB RAM"
            ),
            tags = listOf("Browser", "Win 98", "Win 2000", "Retro Web"),
            fileName = "Firefox_Setup_2.0.0.20.exe",
            downloadUrl = "https://archive.mozilla.org/pub/firefox/releases/2.0.0.20/win32/en-US/Firefox%20Setup%202.0.0.20.exe",
            accentHex = 0xFFE65100,
            iconKey = "firefox",
            defaultReviews = listOf(
                MarketplaceReview("Win98Collector", 5, "Nov 2026", "Installed cleanly on my Windows 98 SE VM! Loads retro sites fast.")
            )
        ),
        MarketplaceItem(
            id = "firefox-3-6-28",
            name = "Firefox 3.6.28 (Classic XP)",
            developer = "Mozilla Archive",
            category = MarketplaceCategory.OLD_FIREFOX,
            version = "3.6.28",
            sizeLabel = "~8.2 MB",
            targetOs = "Win 2000 / XP",
            baseRating = 4.8f,
            baseDownloads = 15410,
            shortSummary = "Beloved fast & lightweight Firefox 3 era build for Windows 2000/XP",
            description = "The iconic Firefox 3.6 release from Mozilla's official archive. Famous for its snappy UI, tiny 8 MB download, and rock-solid stability on Windows 2000 and Windows XP SP2/SP3 virtual machines.",
            highlights = listOf(
                "Fast Gecko 1.9.2 Engine",
                "Final Win 2000 Compatible Era",
                "Ultra-Light 8.2 MB Setup"
            ),
            tags = listOf("Browser", "Windows XP", "Windows 2000", "Classic UI"),
            fileName = "Firefox_Setup_3.6.28.exe",
            downloadUrl = "https://archive.mozilla.org/pub/firefox/releases/3.6.28/win32/en-US/Firefox%20Setup%203.6.28.exe",
            accentHex = 0xFFFF6D00,
            iconKey = "firefox",
            defaultReviews = listOf(
                MarketplaceReview("XP_Nostalgia", 5, "Nov 2026", "Brings back 2010 memories instantly. Super lightweight on 512 MB RAM.")
            )
        ),
        MarketplaceItem(
            id = "firefox-52-9-esr",
            name = "Firefox 52.9.0 ESR (Final XP)",
            developer = "Mozilla Archive",
            category = MarketplaceCategory.OLD_FIREFOX,
            version = "52.9.0 ESR",
            sizeLabel = "~43 MB",
            targetOs = "Win XP / Vista / 7",
            baseRating = 4.9f,
            baseDownloads = 31450,
            shortSummary = "Last official Firefox ESR for Windows XP & Vista with TLS 1.2",
            description = "The must-have browser for Windows XP SP3 and Windows Vista virtual machines. Firefox 52.9.0 ESR supports TLS 1.2 encryption and modern standards far better than Internet Explorer 6/8, making RedBox SLIRP networking shine.",
            highlights = listOf(
                "Best Official XP/Vista Browser",
                "TLS 1.2 HTTPS Compatibility",
                "Works with RedBox SLIRP Net"
            ),
            tags = listOf("Browser", "ESR", "Windows XP", "Windows Vista"),
            fileName = "Firefox_Setup_52.9.0esr.exe",
            downloadUrl = "https://archive.mozilla.org/pub/firefox/releases/52.9.0esr/win32/en-US/Firefox%20Setup%2052.9.0esr.exe",
            accentHex = 0xFFF4511E,
            iconKey = "firefox",
            defaultReviews = listOf(
                MarketplaceReview("Darius", 5, "Nov 2026", "Essential for any Windows XP VM! Browses Wikipedia and FrogFind smoothly."),
                MarketplaceReview("Elena V.", 5, "Oct 2026", "Downloaded directly into Shared Folder and installed in 30 seconds.")
            )
        ),
        MarketplaceItem(
            id = "firefox-115-esr",
            name = "Firefox 115.18.0 ESR (Win 7/8)",
            developer = "Mozilla Archive",
            category = MarketplaceCategory.OLD_FIREFOX,
            version = "115.18.0 ESR",
            sizeLabel = "~58 MB",
            targetOs = "Win 7 / 8.1 / 10",
            baseRating = 4.9f,
            baseDownloads = 27800,
            shortSummary = "Modern Extended Support Firefox for Windows 7 & Windows 8.1",
            description = "Official 64-bit Firefox 115 ESR installer from Mozilla's archive — the dedicated modern browser channel for Windows 7, Windows 8, and Windows 8.1 guests with full modern HTTPS and web app support.",
            highlights = listOf(
                "Modern Web Compatibility",
                "Supports Windows 7 & 8.1",
                "Official Mozilla 64-bit ESR"
            ),
            tags = listOf("Browser", "ESR", "Windows 7", "64-bit"),
            fileName = "Firefox_Setup_115.18.0esr.exe",
            downloadUrl = "https://archive.mozilla.org/pub/firefox/releases/115.18.0esr/win64/en-US/Firefox%20Setup%20115.18.0esr.exe",
            accentHex = 0xFFEA580C,
            iconKey = "firefox",
            defaultReviews = listOf(
                MarketplaceReview("Win7Pro", 5, "Nov 2026", "Opens modern sites cleanly on Windows 7 x64 with RedBox networking!")
            )
        ),

        // ====================================================================
        // ADDITIONAL APPS
        // ====================================================================
        MarketplaceItem(
            id = "7zip-classic",
            name = "7-Zip File Archiver",
            developer = "Igor Pavlov",
            category = MarketplaceCategory.APPS,
            version = "24.08",
            sizeLabel = "~1.3 MB",
            targetOs = "Win XP / 7 / 10 / 11",
            baseRating = 4.9f,
            baseDownloads = 29340,
            shortSummary = "Fast, tiny archiver for ZIP, 7z, RAR, TAR & ISO files",
            description = "The essential Windows utility for unpacking retro game ZIPs, driver packs, and ISO archives inside your VM. Extremely lightweight (1.3 MB) with blazing-fast extraction speed even on emulated CPUs.",
            highlights = listOf(
                "Extracts ZIP, 7z, RAR & ISO",
                "Tiny 1.3 MB Installer",
                "Works from Win XP to Win 11"
            ),
            tags = listOf("Utility", "Archiver", "Open Source", "Essential"),
            fileName = "7z2408.exe",
            downloadUrl = "https://www.7-zip.org/a/7z2408.exe",
            accentHex = 0xFF37474F,
            iconKey = "app_archive",
            defaultReviews = listOf(
                MarketplaceReview("Markas", 5, "Nov 2026", "First app I install on every single Windows VM. Tiny and fast.")
            )
        ),
        MarketplaceItem(
            id = "notepad-plusplus",
            name = "Notepad++ Editor",
            developer = "Don Ho",
            category = MarketplaceCategory.APPS,
            version = "8.6.9",
            sizeLabel = "~4.4 MB",
            targetOs = "Win 7 / 10 / 11",
            baseRating = 4.8f,
            baseDownloads = 21090,
            shortSummary = "Lightweight native C++ text & source code editor",
            description = "A fast, syntax-highlighted text and programming editor built with pure Win32 C++. Launches instantaneously in emulated environments where heavy Electron editors struggle.",
            highlights = listOf(
                "Zero Bloat Native Win32",
                "80+ Language Syntax Modes",
                "Instant Launch on TCG"
            ),
            tags = listOf("Editor", "Developer", "Open Source", "Fast"),
            fileName = "npp.8.6.9.Installer.exe",
            downloadUrl = "https://github.com/notepad-plus-plus/notepad-plus-plus/releases/download/v8.6.9/npp.8.6.9.Installer.exe",
            accentHex = 0xFF43A047,
            iconKey = "app_code",
            defaultReviews = listOf(
                MarketplaceReview("DevMobile", 5, "Oct 2026", "Way faster than VS Code inside QEMU. Great for editing scripts and config files.")
            )
        ),
        MarketplaceItem(
            id = "vlc-media-player",
            name = "VLC Media Player (32-bit)",
            developer = "VideoLAN",
            category = MarketplaceCategory.APPS,
            version = "3.0.21",
            sizeLabel = "~41 MB",
            targetOs = "Win XP SP3 / 7 / 10",
            baseRating = 4.8f,
            baseDownloads = 18760,
            shortSummary = "All-in-one offline audio & video player with built-in codecs",
            description = "Play MP3, WAV, AVI, MP4, MKV, and DVD ISO media inside your virtual PC without hunting for codec packs. 32-bit build preserves compatibility across Windows XP SP3 through Windows 11.",
            highlights = listOf(
                "All Codecs Built-In",
                "Win XP SP3 to Win 11",
                "Great AC97 / HDA Audio Test"
            ),
            tags = listOf("Media", "Video", "Audio", "Open Source"),
            fileName = "vlc-3.0.21-win32.exe",
            downloadUrl = "https://get.videolan.org/vlc/3.0.21/win32/vlc-3.0.21-win32.exe",
            accentHex = 0xFFFB8C00,
            iconKey = "app_media",
            defaultReviews = listOf(
                MarketplaceReview("AudioCheck", 5, "Nov 2026", "Played MP3s and classic AVI clips with Intel HDA audio cleanly.")
            )
        ),
        MarketplaceItem(
            id = "putty-client",
            name = "PuTTY SSH & Telnet",
            developer = "Simon Tatham",
            category = MarketplaceCategory.APPS,
            version = "0.81",
            sizeLabel = "~1.8 MB",
            targetOs = "Win XP / 7 / 10 / 11",
            baseRating = 4.7f,
            baseDownloads = 10420,
            shortSummary = "Standalone portable SSH, Telnet & serial terminal client",
            description = "Single standalone executable requiring no installation. Connect from your virtual PC to Linux servers, local network devices, or retro BBS Telnet boards through RedBox's SLIRP NAT network.",
            highlights = listOf(
                "Single Portable EXE",
                "SSH, Telnet & Raw Sockets",
                "Works over SLIRP NAT"
            ),
            tags = listOf("Terminal", "SSH", "Networking", "Portable"),
            fileName = "putty.exe",
            downloadUrl = "https://the.earth.li/~sgtatham/putty/0.81/w32/putty.exe",
            accentHex = 0xFF5C6BC0,
            iconKey = "app_terminal",
            defaultReviews = listOf(
                MarketplaceReview("SysAdmin", 5, "Nov 2026", "Tiny standalone binary, worked on first run with RedBox networking.")
            )
        )
    )

    fun formatDownloadCount(count: Int): String {
        return when {
            count >= 1_000_000 -> String.format(Locale.US, "%.1fM+", count / 1_000_000f)
            count >= 1_000 -> String.format(Locale.US, "%.1fK+", count / 1_000f)
            else -> "$count+"
        }
    }

    /**
     * Resolves an HTTP redirect Location header safely on Android.
     * Some servers (notably fedorapeople.org for stable-virtio/virtio-win.iso)
     * return a 301/302 Location using plain http:// even when the original request
     * was https:// and the target server enforces HSTS. Android's default network
     * security policy blocks cleartext http://, so we upgrade http:// redirects
     * back to https:// when originating from an https:// URL.
     */
    fun resolveSafeRedirectUrl(currentUrl: String, location: String): String {
        val base = URL(currentUrl)
        val resolved = URL(base, location.trim())
        if (base.protocol.equals("https", ignoreCase = true) &&
            resolved.protocol.equals("http", ignoreCase = true)
        ) {
            return URL(
                "https",
                resolved.host,
                if (resolved.port == 80) -1 else resolved.port,
                resolved.file
            ).toString()
        }
        return resolved.toString()
    }

    /**
     * SourceForge serves an HTML interstitial or HTTP 403 to generic browser UAs;
     * using Wget UA receives the direct binary file cleanly.
     */
    fun resolveUserAgentForUrl(url: String): String {
        return if (url.contains("sourceforge.net", ignoreCase = true)) {
            "Wget/1.21"
        } else {
            "Mozilla/5.0 (Linux; Android) RedBox-PC-Emulator/1.5.0"
        }
    }

    /**
     * Extracts the largest .iso file from a downloaded Free OS ZIP archive (e.g. FreeDOS / ReactOS)
     * into destDir with zip-slip path safety. Returns the extracted ISO File, or null if none found.
     */
    fun extractIsoFromZip(zipFile: File, destDir: File): File? {
        if (!zipFile.exists() || !zipFile.isFile) return null
        destDir.mkdirs()
        var bestIso: File? = null
        var bestSize = -1L
        val buffer = ByteArray(64 * 1024)
        ZipInputStream(FileInputStream(zipFile).buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.endsWith(".iso", ignoreCase = true)) {
                    val safeName = File(entry.name).name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val outFile = File(destDir, safeName)
                    val canonicalDest = destDir.canonicalPath
                    if (outFile.canonicalPath.startsWith(canonicalDest)) {
                        var written = 0L
                        FileOutputStream(outFile).use { fos ->
                            while (true) {
                                val read = zis.read(buffer)
                                if (read == -1) break
                                fos.write(buffer, 0, read)
                                written += read
                            }
                        }
                        if (written > bestSize) {
                            bestSize = written
                            bestIso = outFile
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return bestIso
    }
}

internal object MarketplaceStorePrefs {
    private const val PREFS_NAME = "redbox_marketplace_v1"

    fun getExtraDownloads(context: Context, itemId: String): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt("dl_$itemId", 0)
    }

    fun incrementDownloads(context: Context, itemId: String): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val next = prefs.getInt("dl_$itemId", 0) + 1
        prefs.edit().putInt("dl_$itemId", next).apply()
        return next
    }

    fun getUserReviews(context: Context, itemId: String): List<MarketplaceReview> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString("reviews_$itemId", null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        MarketplaceReview(
                            author = obj.optString("author", "RedBox User"),
                            rating = obj.optInt("rating", 5).coerceIn(1, 5),
                            date = obj.optString("date", "Today"),
                            comment = obj.optString("comment", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addUserReview(context: Context, itemId: String, review: MarketplaceReview): List<MarketplaceReview> {
        val existing = getUserReviews(context, itemId)
        val updated = listOf(review) + existing
        val array = JSONArray()
        updated.forEach { r ->
            array.put(
                JSONObject().apply {
                    put("author", r.author)
                    put("rating", r.rating)
                    put("date", r.date)
                    put("comment", r.comment)
                }
            )
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString("reviews_$itemId", array.toString()).apply()
        return updated
    }
}

private fun marketplaceIconFor(key: String): ImageVector = when (key) {
    "os_linux" -> Icons.Filled.Dns
    "os_dos" -> Icons.Filled.Computer
    "driver_iso" -> Icons.Filled.Album
    "driver_legacy" -> Icons.Filled.DeveloperBoard
    "driver_tools" -> Icons.Filled.Build
    "game_fps" -> Icons.Filled.SportsEsports
    "game_arcade" -> Icons.Filled.Gamepad
    "game_sim" -> Icons.Filled.DirectionsTransit
    "game_platform" -> Icons.Filled.VideogameAsset
    "firefox" -> Icons.Filled.Public
    "app_archive" -> Icons.Filled.FolderZip
    "app_code" -> Icons.Filled.Code
    "app_media" -> Icons.Filled.PlayCircle
    "app_terminal" -> Icons.Filled.Terminal
    else -> Icons.Filled.Apps
}

@Composable
fun RedBoxVmsMarketplaceScreen(
    modifier: Modifier = Modifier,
    profileName: String = "RedBox User",
    savedVMs: List<VMModel> = emptyList(),
    isVmRunning: Boolean = false,
    onMountIsoOnVm: (Int, String, String, Boolean) -> Unit = { _, _, _, _ -> },
    onCreateVmWithIso: (MarketplaceItem, String, String) -> Unit = { _, _, _ -> },
    onAddPreconfiguredVm: (VMModel) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloadsDir = remember { File(context.filesDir, "marketplace_downloads").apply { mkdirs() } }

    var selectedCategory by remember { mutableStateOf(MarketplaceCategory.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedItem by remember { mutableStateOf<MarketplaceItem?>(null) }
    var showCleanerDialog by remember { mutableStateOf(false) }
    var showDownloadManagerDialog by remember { mutableStateOf(false) }
    var pendingDownloadAdItem by remember { mutableStateOf<MarketplaceItem?>(null) }

    // Download Manager integration (persists across tab switches + multi-connection Turbo speed)
    LaunchedEffect(Unit) {
        RedBoxDownloadManager.ensureInitialized(context)
    }
    val extraDownloadCounts = remember { mutableStateMapOf<String, Int>() }
    val downloadedFilesVersion = remember { mutableIntStateOf(0) }
    val extractingItemIds = remember { mutableStateListOf<String>() }

    // Synchronize file state & download counts whenever RedBoxDownloadManager completes or deletes a file
    val managerFilesVersion = RedBoxDownloadManager.filesVersion
    LaunchedEffect(managerFilesVersion) {
        downloadedFilesVersion.intValue = managerFilesVersion
        RedBoxMarketplaceCatalog.items.forEach { item ->
            extraDownloadCounts[item.id] = MarketplaceStorePrefs.getExtraDownloads(context, item.id)
        }
    }

    val activeDownloadProgress = RedBoxDownloadManager.tasks.values
        .filter { it.isRunning || it.state == DownloadState.PAUSED }
        .associate { it.id to it.progress }
    val hasActiveDownload = RedBoxDownloadManager.hasActiveDownloads

    // Lazily retry UMP consent (if launched offline) and preload 1 optional rewarded ad
    // exclusively inside Marketplace when no VM or download is active.
    LaunchedEffect(
        isVmRunning,
        hasActiveDownload,
        AdMobManager.isSdkInitialized,
        AdMobManager.canRequestAds
    ) {
        if (!isVmRunning && !hasActiveDownload) {
            MarketplaceAdCoordinator.findActivity(context)?.let { activity ->
                AdMobManager.ensureReadyIfNeeded(activity)
            }
            RewardedAdManager.preload(context)
        }
    }

    BackHandler(enabled = selectedItem != null) {
        selectedItem = null
    }

    fun downloadedFileFor(item: MarketplaceItem): File = File(downloadsDir, item.fileName)

    fun extractedDirFor(item: MarketplaceItem): File = File(downloadsDir, "extracted_${item.id}")

    fun resolvedIsoFileFor(item: MarketplaceItem): File? {
        downloadedFilesVersion.intValue
        if (item.isIso) {
            val direct = downloadedFileFor(item)
            return if (direct.exists() && direct.length() > 0L) direct else null
        }
        if (item.fileName.endsWith(".zip", ignoreCase = true)) {
            val extDir = extractedDirFor(item)
            if (extDir.exists() && extDir.isDirectory) {
                return extDir.listFiles()
                    ?.filter { it.isFile && it.name.endsWith(".iso", ignoreCase = true) && it.length() > 0L }
                    ?.maxByOrNull { it.length() }
            }
        }
        return null
    }

    fun isItemDownloaded(item: MarketplaceItem): Boolean {
        // Read version state to trigger recomposition when downloads complete
        downloadedFilesVersion.intValue
        val f = downloadedFileFor(item)
        return f.exists() && f.length() > 0L
    }

    fun extractIsoForItem(item: MarketplaceItem) {
        if (item.id in extractingItemIds) return
        val zipFile = downloadedFileFor(item)
        if (!zipFile.exists()) {
            Toast.makeText(context, "Download the ZIP archive first", Toast.LENGTH_SHORT).show()
            return
        }
        extractingItemIds.add(item.id)
        scope.launch {
            val extracted = withContext(Dispatchers.IO) {
                try {
                    RedBoxMarketplaceCatalog.extractIsoFromZip(zipFile, extractedDirFor(item))
                } catch (_: Exception) {
                    null
                }
            }
            extractingItemIds.remove(item.id)
            downloadedFilesVersion.intValue++
            if (extracted != null) {
                RedBoxSupportLog.add("Marketplace extracted ISO '${extracted.name}' from '${item.fileName}'")
                Toast.makeText(
                    context,
                    "Extracted ${extracted.name}! Ready to Create Live VM or Mount.",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                Toast.makeText(context, "No bootable .iso found inside archive", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun startDownload(item: MarketplaceItem) {
        RedBoxDownloadManager.enqueueMarketplaceItem(context, item)
    }

    fun pauseDownload(item: MarketplaceItem) {
        RedBoxDownloadManager.pauseDownload(item.id)
    }

    fun resumeDownload(item: MarketplaceItem) {
        RedBoxDownloadManager.resumeDownload(context, item.id)
    }

    fun cancelDownload(item: MarketplaceItem) {
        RedBoxDownloadManager.cancelDownload(context, item.id)
    }

    fun copyToSharedFolder(item: MarketplaceItem) {
        val source = downloadedFileFor(item)
        if (!source.exists()) {
            Toast.makeText(context, "Download the item first", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    val sharedDir = File(context.filesDir, "redbox_shared").apply { mkdirs() }
                    source.copyTo(File(sharedDir, item.fileName), overwrite = true)
                    true
                } catch (_: Exception) {
                    false
                }
            }
            if (ok) {
                RedBoxSupportLog.add("Marketplace copied '${item.fileName}' to RedBox Shared Folder")
                Toast.makeText(
                    context,
                    "Copied ${item.fileName} to RedBox Shared Folder! Enable Shared Folder in your VM to access it.",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                Toast.makeText(context, "Could not copy to Shared Folder", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun exportToDeviceDownloads(item: MarketplaceItem) {
        val source = downloadedFileFor(item)
        if (!source.exists()) {
            Toast.makeText(context, "Download the item first", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            val savedLocation = withContext(Dispatchers.IO) {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val mime = if (item.isIso) "application/x-iso9660-image" else "application/octet-stream"
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, item.fileName)
                            put(MediaStore.Downloads.MIME_TYPE, mime)
                            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/RedBox")
                        }
                        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                            ?: return@withContext null
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            source.inputStream().use { inp -> inp.copyTo(out) }
                        } ?: return@withContext null
                        "Downloads/RedBox/${item.fileName}"
                    } else {
                        val outDir = File(
                            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                            "RedBox"
                        ).apply { mkdirs() }
                        val dest = File(outDir, item.fileName)
                        source.copyTo(dest, overwrite = true)
                        dest.absolutePath
                    }
                } catch (_: Exception) {
                    null
                }
            }
            if (savedLocation != null) {
                RedBoxSupportLog.add("Marketplace exported '${item.fileName}' to $savedLocation")
                Toast.makeText(context, "Saved to $savedLocation", Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(context, "Could not export file to Downloads", Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (showCleanerDialog) {
        MarketplaceDownloadsCleanerDialog(
            downloadsDir = downloadsDir,
            filesVersion = downloadedFilesVersion.intValue,
            onFilesChanged = { downloadedFilesVersion.intValue++ },
            onDismiss = { showCleanerDialog = false }
        )
    }

    if (showDownloadManagerDialog) {
        RedBoxDownloadManagerDialog(
            onDismiss = {
                showDownloadManagerDialog = false
                downloadedFilesVersion.intValue++
            }
        )
    }

    pendingDownloadAdItem?.let { itemForAd ->
        MarketplaceDownloadAdDialog(
            item = itemForAd,
            onWatchAdAndDownload = {
                pendingDownloadAdItem = null
                MarketplaceAdCoordinator.showAdThenDownload(
                    context = context,
                    item = itemForAd,
                    isVmRunning = isVmRunning,
                    isDownloadActive = hasActiveDownload,
                    onContinueDownload = { startDownload(itemForAd) }
                )
            },
            onSkipAndDownload = {
                pendingDownloadAdItem = null
                startDownload(itemForAd)
            },
            onDismiss = {
                pendingDownloadAdItem = null
            }
        )
    }

    AnimatedContent(
        targetState = selectedItem,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "MarketplaceView"
    ) { activeItem ->
        if (activeItem != null) {
            val isoFile = resolvedIsoFileFor(activeItem)
            val activeTask = RedBoxDownloadManager.tasks[activeItem.id]
            val itemDownloadingOrPaused = activeTask != null && (activeTask.isRunning || activeTask.state == DownloadState.PAUSED)
            MarketplaceDetailScreen(
                modifier = modifier,
                item = activeItem,
                profileName = profileName,
                totalDownloads = activeItem.baseDownloads + (extraDownloadCounts[activeItem.id] ?: 0),
                isDownloaded = isItemDownloaded(activeItem),
                isExtracting = activeItem.id in extractingItemIds,
                resolvedIsoFile = isoFile,
                savedVMs = savedVMs,
                isVmRunning = isVmRunning,
                isDownloadActive = hasActiveDownload,
                progress = if (itemDownloadingOrPaused) activeTask?.progress else null,
                isPaused = activeTask?.state == DownloadState.PAUSED,
                statusText = if (itemDownloadingOrPaused) activeTask?.formattedStatusLine() else null,
                onBack = { selectedItem = null },
                onDownload = {
                    MarketplaceAdCoordinator.handleDownloadClick(
                        item = activeItem,
                        isVmRunning = isVmRunning,
                        isDownloadActive = hasActiveDownload,
                        onShowAdOpportunity = { pendingDownloadAdItem = activeItem },
                        onStartDownloadImmediately = { startDownload(activeItem) }
                    )
                },
                onPause = { pauseDownload(activeItem) },
                onResume = { resumeDownload(activeItem) },
                onCancel = { cancelDownload(activeItem) },
                onOpenDownloadManager = { showDownloadManagerDialog = true },
                onExtractIso = { extractIsoForItem(activeItem) },
                onMountIsoOnVm = { vmIdx, asDriver ->
                    val f = isoFile
                    if (f != null && f.exists()) {
                        onMountIsoOnVm(vmIdx, f.absolutePath, f.name, asDriver)
                    } else {
                        Toast.makeText(context, "Download or extract the ISO first", Toast.LENGTH_SHORT).show()
                    }
                },
                onCreateLiveVm = {
                    val f = isoFile
                    if (f != null && f.exists()) {
                        onCreateVmWithIso(activeItem, f.absolutePath, f.name)
                    } else {
                        Toast.makeText(context, "Download or extract the ISO first", Toast.LENGTH_SHORT).show()
                    }
                },
                onCopyToSharedFolder = { copyToSharedFolder(activeItem) },
                onExportDownloads = { exportToDeviceDownloads(activeItem) }
            )
        } else {
            MarketplaceBrowseScreen(
                modifier = modifier,
                selectedCategory = selectedCategory,
                onCategorySelected = { selectedCategory = it },
                searchQuery = searchQuery,
                onSearchChanged = { searchQuery = it },
                extraDownloadCounts = extraDownloadCounts,
                isItemDownloaded = { isItemDownloaded(it) },
                activeDownloadProgress = activeDownloadProgress,
                activeDownloadCount = RedBoxDownloadManager.activeDownloadCount,
                isVmRunning = isVmRunning,
                isDownloadActive = hasActiveDownload,
                onOpenDownloadManager = { showDownloadManagerDialog = true },
                onOpenCleaner = { showCleanerDialog = true },
                onItemClick = { selectedItem = it },
                onAddPreconfiguredVm = { profile ->
                    onAddPreconfiguredVm(profile.template)
                    Toast.makeText(
                        context,
                        "Added '${profile.template.name}' to your VM Library! Attach your disk or ISO in Edit VM.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            )
        }
    }
}

@Composable
private fun MarketplaceDownloadsCleanerDialog(
    downloadsDir: File,
    filesVersion: Int,
    onFilesChanged: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var localTick by remember { mutableIntStateOf(0) }
    val allFiles = remember(filesVersion, localTick) {
        downloadsDir.walkTopDown()
            .filter { it.isFile && !it.name.endsWith(".part") }
            .sortedByDescending { it.length() }
            .toList()
    }
    val totalMb = remember(allFiles) {
        allFiles.sumOf { it.length() } / (1024.0 * 1024.0)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RedBoxSurface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CleaningServices, contentDescription = null, tint = RedBoxCyan)
                Spacer(Modifier.width(8.dp))
                Column {
                    Text("Marketplace Storage", fontWeight = FontWeight.Bold, color = RedBoxTextPrimary, fontSize = 17.sp)
                    Text(
                        text = String.format(Locale.US, "%d file(s) • %.1f MB cached", allFiles.size, totalMb),
                        fontSize = 11.sp,
                        color = RedBoxTextSecondary
                    )
                }
            }
        },
        text = {
            if (allFiles.isEmpty()) {
                Text(
                    text = "No cached Marketplace downloads on this device.",
                    fontSize = 13.sp,
                    color = RedBoxTextSecondary
                )
            } else {
                Column(
                    modifier = Modifier
                        .heightIn(max = 340.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    allFiles.forEach { file ->
                        val sizeMb = file.length() / (1024.0 * 1024.0)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = RedBoxSurfaceElevated,
                            border = BorderStroke(1.dp, RedBoxCardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = file.name,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = RedBoxTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.1f MB", sizeMb),
                                        fontSize = 10.sp,
                                        color = RedBoxTextSecondary
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        file.delete()
                                        localTick++
                                        onFilesChanged()
                                        Toast.makeText(context, "Deleted ${file.name}", Toast.LENGTH_SHORT).show()
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = "Delete",
                                        tint = RedBoxCrimson,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (allFiles.isNotEmpty()) {
                TextButton(
                    onClick = {
                        allFiles.forEach { it.delete() }
                        downloadsDir.listFiles()?.filter { it.isDirectory }?.forEach { it.deleteRecursively() }
                        localTick++
                        onFilesChanged()
                        Toast.makeText(context, "Cleared Marketplace cache", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("Clear All", color = RedBoxCrimson, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = RedBoxTextSecondary)
            }
        }
    )
}

@Composable
private fun MarketplaceBrowseScreen(
    modifier: Modifier,
    selectedCategory: MarketplaceCategory,
    onCategorySelected: (MarketplaceCategory) -> Unit,
    searchQuery: String,
    onSearchChanged: (String) -> Unit,
    extraDownloadCounts: Map<String, Int>,
    isItemDownloaded: (MarketplaceItem) -> Boolean,
    activeDownloadProgress: Map<String, Float>,
    activeDownloadCount: Int,
    isVmRunning: Boolean,
    isDownloadActive: Boolean,
    onOpenDownloadManager: () -> Unit,
    onOpenCleaner: () -> Unit,
    onItemClick: (MarketplaceItem) -> Unit,
    onAddPreconfiguredVm: (PreconfiguredVmProfile) -> Unit
) {
    val playGreen = if (RedBoxIsDark) Color(0xFF00C875) else Color(0xFF01875F)
    val allItems = RedBoxMarketplaceCatalog.items
    val filteredPrebuiltVms = remember(searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) RedBoxPreconfiguredVmCatalog.profiles
        else RedBoxPreconfiguredVmCatalog.profiles.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.summary.contains(q, ignoreCase = true) ||
                it.specsLine.contains(q, ignoreCase = true) ||
                it.badge.contains(q, ignoreCase = true)
        }
    }

    val filteredItems = remember(selectedCategory, searchQuery) {
        allItems.filter { item ->
            val catMatch = selectedCategory == MarketplaceCategory.ALL || item.category == selectedCategory
            val q = searchQuery.trim()
            val searchMatch = q.isEmpty() ||
                item.name.contains(q, ignoreCase = true) ||
                item.developer.contains(q, ignoreCase = true) ||
                item.shortSummary.contains(q, ignoreCase = true) ||
                item.tags.any { it.contains(q, ignoreCase = true) }
            catMatch && searchMatch
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(RedBoxBackground),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // ====================================================================
        // 1. GOOGLE PLAY STYLE SEARCH HEADER BAR
        // ====================================================================
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = playGreen.copy(alpha = 0.16f),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Storefront,
                                contentDescription = null,
                                tint = playGreen,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "RedBox Marketplace 2.0",
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = RedBoxTextPrimary
                        )
                        Text(
                            text = "Free OS • Drivers • Retro Games • Old Firefox • Apps",
                            fontSize = 11.sp,
                            color = RedBoxTextSecondary
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (activeDownloadCount > 0) playGreen.copy(alpha = 0.2f) else RedBoxSurfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            if (activeDownloadCount > 0) playGreen.copy(alpha = 0.55f) else RedBoxCardBorder
                        ),
                        modifier = Modifier.clickable { onOpenDownloadManager() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Download,
                                contentDescription = "Download Manager",
                                tint = if (activeDownloadCount > 0) playGreen else RedBoxCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (activeDownloadCount > 0) "$activeDownloadCount" else "DL",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (activeDownloadCount > 0) playGreen else RedBoxTextPrimary
                            )
                        }
                    }
                    IconButton(onClick = onOpenCleaner) {
                        Icon(
                            imageVector = Icons.Filled.CleaningServices,
                            contentDescription = "Manage Downloads Storage",
                            tint = RedBoxTextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = playGreen.copy(alpha = 0.15f),
                        border = BorderStroke(1.dp, playGreen.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = "LIVE",
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = playGreen
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Play Store Rounded Search Pill
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChanged,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "Search drivers, retro games, Firefox, apps...",
                            color = RedBoxTextMuted,
                            fontSize = 13.sp
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            tint = RedBoxTextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChanged("") }) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Clear",
                                    tint = RedBoxTextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(28.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = RedBoxSurface,
                        unfocusedContainerColor = RedBoxSurface,
                        focusedBorderColor = playGreen,
                        unfocusedBorderColor = RedBoxCardBorder,
                        focusedTextColor = RedBoxTextPrimary,
                        unfocusedTextColor = RedBoxTextPrimary
                    )
                )
            }
        }

        // ====================================================================
        // 2. GOOGLE PLAY STYLE CATEGORY TAB STRIP
        // ====================================================================
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MarketplaceCategory.entries.forEach { cat ->
                    val selected = selectedCategory == cat
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onCategorySelected(cat) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = cat.title,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) playGreen else RedBoxTextSecondary
                        )
                        Spacer(Modifier.height(5.dp))
                        Box(
                            modifier = Modifier
                                .width(if (selected) 28.dp else 0.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(50))
                                .background(playGreen)
                        )
                    }
                }
            }
            HorizontalDivider(color = RedBoxDivider)
        }

        // ====================================================================
        // 3. PRECONFIGURED VIRTUAL MACHINES SHELF + EDITOR'S CHOICE (For you)
        // ====================================================================
        if (selectedCategory == MarketplaceCategory.PRECONFIGURED_VMS) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = RedBoxCardBg,
                    border = BorderStroke(1.dp, RedBoxCyan.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Computer, null, tint = RedBoxCyan, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Preconfigured Virtual Machines",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp,
                                color = RedBoxTextPrimary
                            )
                            Text(
                                text = "Tap 'Add to Library' to create a fully tuned VM profile in 1 tap, then attach your own ISO or QCOW2/IMG disk.",
                                fontSize = 11.5.sp,
                                color = RedBoxTextSecondary
                            )
                        }
                    }
                }
            }
            items(filteredPrebuiltVms, key = { it.id }) { profile ->
                PreconfiguredVmMarketCard(
                    profile = profile,
                    playGreen = playGreen,
                    onAdd = { onAddPreconfiguredVm(profile) }
                )
            }
        } else if (selectedCategory == MarketplaceCategory.ALL && searchQuery.isBlank()) {
            // Featured Preconfigured Virtual Machines horizontal shelf right at the top!
            item(key = "shelf_preconfigured_vms") {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Preconfigured Virtual Machines",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = RedBoxTextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { onCategorySelected(MarketplaceCategory.PRECONFIGURED_VMS) }) {
                            Text(
                                text = "See all →",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = playGreen
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(RedBoxPreconfiguredVmCatalog.profiles, key = { it.id }) { profile ->
                            PreconfiguredVmShelfCard(
                                profile = profile,
                                onAdd = { onAddPreconfiguredVm(profile) }
                            )
                        }
                    }
                }
            }

            val featured = allItems.first { it.id == "firefox-52-9-esr" }
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clickable { onItemClick(featured) },
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = RedBoxSurface),
                    border = BorderStroke(1.dp, RedBoxCardBorder),
                    elevation = CardDefaults.cardElevation(defaultElevation = if (RedBoxIsDark) 6.dp else 2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        Color(featured.accentHex).copy(alpha = if (RedBoxIsDark) 0.28f else 0.16f),
                                        RedBoxSurface
                                    )
                                )
                            )
                            .padding(18.dp)
                    ) {
                        Column {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = playGreen.copy(alpha = 0.18f)
                            ) {
                                Text(
                                    text = "EDITOR'S CHOICE • RETRO ESSENTIAL",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.8.sp,
                                    color = playGreen
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                MarketplaceAppIcon(item = featured, size = 58.dp)
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = featured.name,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = RedBoxTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = featured.shortSummary,
                                        fontSize = 12.sp,
                                        color = RedBoxTextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "${featured.baseRating} ★  •  ${RedBoxMarketplaceCatalog.formatDownloadCount(featured.baseDownloads + (extraDownloadCounts[featured.id] ?: 0))}  •  ${featured.sizeLabel}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = RedBoxTextMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Category Horizontal Shelves ("Free OS", "Drivers", "Retro Games", "Old Firefox", "Additional Apps")
            listOf(
                MarketplaceCategory.FREE_OS to "Bootable Free OS Images",
                MarketplaceCategory.DRIVERS to "Drivers & Guest Tools",
                MarketplaceCategory.RETRO_GAMES to "Retro Games",
                MarketplaceCategory.OLD_FIREFOX to "Old Firefox Versions",
                MarketplaceCategory.APPS to "Additional PC Apps"
            ).forEach { (cat, heading) ->
                val catItems = allItems.filter { it.category == cat }
                item(key = "shelf_${cat.id}") {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = heading,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = RedBoxTextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { onCategorySelected(cat) }) {
                                Text(
                                    text = "See all →",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = playGreen
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(catItems, key = { it.id }) { item ->
                                MarketplaceShelfCard(
                                    item = item,
                                    totalDownloads = item.baseDownloads + (extraDownloadCounts[item.id] ?: 0),
                                    isDownloaded = isItemDownloaded(item),
                                    onClick = { onItemClick(item) }
                                )
                            }
                        }
                    }
                }

                // Clearly labeled Sponsored Native Ads placed naturally between shelves
                if (cat == MarketplaceCategory.FREE_OS) {
                    item(key = "marketplace_home_native_1") {
                        MarketplaceSponsoredNativeSlot(
                            slotKey = "marketplace_home_native_1",
                            isVmRunning = isVmRunning,
                            isDownloadActive = isDownloadActive
                        )
                    }
                } else if (cat == MarketplaceCategory.RETRO_GAMES) {
                    item(key = "marketplace_home_native_2") {
                        MarketplaceSponsoredNativeSlot(
                            slotKey = "marketplace_home_native_2",
                            isVmRunning = isVmRunning,
                            isDownloadActive = isDownloadActive
                        )
                    }
                }
            }

            // Optional Rewarded Ad card to support free RedBox without mandatory Premium
            item(key = "marketplace_optional_reward_card") {
                MarketplaceOptionalRewardSupportCard(
                    isVmRunning = isVmRunning,
                    isDownloadActive = isDownloadActive
                )
            }
        } else {
            // Filtered / Category List View (Google Play Top Charts Row Style)
            if (filteredItems.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SearchOff,
                            contentDescription = null,
                            tint = RedBoxTextMuted,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "No matching programs found",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = RedBoxTextPrimary
                        )
                        Text(
                            text = "Try searching for VirtIO, Freedoom, Firefox, or 7-Zip.",
                            fontSize = 12.sp,
                            color = RedBoxTextSecondary
                        )
                    }
                }
            } else {
                val nativeInterval = AdMobManager.remoteSettings.nativeAdInsertInterval.coerceAtLeast(2)
                val allowCategoryNativeAds = shouldShowNativeAdsInCategoryList(selectedCategory)
                itemsIndexed(filteredItems, key = { _, item -> item.id }) { index, item ->
                    val dlProgress = activeDownloadProgress[item.id]
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        MarketplaceListRow(
                            item = item,
                            totalDownloads = item.baseDownloads + (extraDownloadCounts[item.id] ?: 0),
                            isDownloaded = isItemDownloaded(item),
                            downloadProgress = dlProgress,
                            playGreen = playGreen,
                            onClick = { onItemClick(item) }
                        )
                        if (allowCategoryNativeAds && (index + 1) % nativeInterval == 0) {
                            MarketplaceSponsoredNativeSlot(
                                slotKey = "list_${selectedCategory.id}_$index",
                                isVmRunning = isVmRunning,
                                isDownloadActive = isDownloadActive
                            )
                        }
                    }
                }
            }
        }

        // Clearly labeled Sponsored Adaptive Banner pinned cleanly at bottom of Marketplace
        item(key = "marketplace_bottom_banner") {
            MarketplaceSponsoredBannerSlot(
                isVmRunning = isVmRunning,
                isDownloadActive = isDownloadActive
            )
        }
    }
}

@Composable
private fun PreconfiguredVmShelfCard(
    profile: PreconfiguredVmProfile,
    onAdd: () -> Unit
) {
    val accent = Color(profile.accentHex)
    Surface(
        modifier = Modifier
            .width(230.dp)
            .clickable { onAdd() },
        shape = RoundedCornerShape(18.dp),
        color = RedBoxCardBg,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.38f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = accent.copy(alpha = 0.18f),
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Computer, null, tint = accent, modifier = Modifier.size(20.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = accent.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = profile.badge,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = accent
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = profile.name,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = RedBoxTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = profile.specsLine,
                fontSize = 10.sp,
                color = accent,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = profile.summary,
                fontSize = 11.sp,
                color = RedBoxTextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 15.sp
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onAdd,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White)
            ) {
                Icon(Icons.Filled.Add, null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add to Library", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PreconfiguredVmMarketCard(
    profile: PreconfiguredVmProfile,
    playGreen: Color,
    onAdd: () -> Unit
) {
    val accent = Color(profile.accentHex)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(20.dp),
        color = RedBoxCardBg,
        border = BorderStroke(1.dp, RedBoxCardBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = accent.copy(alpha = 0.18f),
                    modifier = Modifier.size(46.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Computer, null, tint = accent, modifier = Modifier.size(24.dp))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = profile.name,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = RedBoxTextPrimary,
                            modifier = Modifier.weight(1f, fill = false),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = accent.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = profile.badge,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = accent
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = profile.specsLine,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = accent
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = profile.summary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = RedBoxTextSecondary
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onAdd,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = playGreen, contentColor = Color.White)
            ) {
                Icon(Icons.Filled.Add, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add Preconfigured VM to Library", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun MarketplaceAppIcon(
    item: MarketplaceItem,
    size: androidx.compose.ui.unit.Dp
) {
    val accent = Color(item.accentHex)
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.24f))
            .background(
                Brush.linearGradient(
                    listOf(
                        accent,
                        accent.copy(alpha = 0.72f)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = marketplaceIconFor(item.iconKey),
            contentDescription = item.name,
            tint = Color.White,
            modifier = Modifier.size(size * 0.52f)
        )
    }
}

@Composable
private fun MarketplaceShelfCard(
    item: MarketplaceItem,
    totalDownloads: Int,
    isDownloaded: Boolean,
    onClick: () -> Unit
) {
    val playGreen = if (RedBoxIsDark) Color(0xFF00C875) else Color(0xFF01875F)
    Surface(
        modifier = Modifier
            .width(138.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = RedBoxSurface,
        border = BorderStroke(1.dp, RedBoxCardBorder)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Box {
                MarketplaceAppIcon(item = item, size = 64.dp)
                if (isDownloaded) {
                    Surface(
                        shape = CircleShape,
                        color = playGreen,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(20.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Downloaded",
                                tint = Color.White,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = item.name,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = RedBoxTextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 16.sp
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${item.baseRating} ★  •  ${item.sizeLabel}",
                fontSize = 11.sp,
                color = RedBoxTextSecondary,
                maxLines = 1
            )
            Text(
                text = RedBoxMarketplaceCatalog.formatDownloadCount(totalDownloads),
                fontSize = 10.sp,
                color = RedBoxTextMuted,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MarketplaceListRow(
    item: MarketplaceItem,
    totalDownloads: Int,
    isDownloaded: Boolean,
    downloadProgress: Float?,
    playGreen: Color,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = RedBoxSurface,
        border = BorderStroke(1.dp, RedBoxCardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MarketplaceAppIcon(item = item, size = 56.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = RedBoxTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.developer} • ${item.targetOs}",
                    fontSize = 11.sp,
                    color = RedBoxTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = String.format(Locale.US, "%.1f ★", item.baseRating),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RedBoxTextPrimary
                    )
                    Text(
                        text = "  •  ${RedBoxMarketplaceCatalog.formatDownloadCount(totalDownloads)}  •  ${item.sizeLabel}",
                        fontSize = 11.sp,
                        color = RedBoxTextMuted
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = when {
                    downloadProgress != null -> playGreen.copy(alpha = 0.2f)
                    isDownloaded -> playGreen.copy(alpha = 0.14f)
                    else -> playGreen
                },
                border = if (isDownloaded || downloadProgress != null) BorderStroke(1.dp, playGreen.copy(alpha = 0.5f)) else null
            ) {
                Text(
                    text = when {
                        downloadProgress != null -> if (downloadProgress >= 0f) "${(downloadProgress * 100).roundToInt()}%" else "..."
                        isDownloaded -> "SAVED"
                        else -> "GET"
                    },
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (isDownloaded || downloadProgress != null) playGreen else Color.White
                )
            }
        }
    }
}

@Composable
private fun MarketplaceDetailScreen(
    modifier: Modifier,
    item: MarketplaceItem,
    profileName: String,
    totalDownloads: Int,
    isDownloaded: Boolean,
    isExtracting: Boolean,
    resolvedIsoFile: File?,
    savedVMs: List<VMModel>,
    isVmRunning: Boolean,
    isDownloadActive: Boolean,
    progress: Float?,
    isPaused: Boolean,
    statusText: String?,
    onBack: () -> Unit,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onOpenDownloadManager: () -> Unit,
    onExtractIso: () -> Unit,
    onMountIsoOnVm: (Int, Boolean) -> Unit,
    onCreateLiveVm: () -> Unit,
    onCopyToSharedFolder: () -> Unit,
    onExportDownloads: () -> Unit
) {
    val context = LocalContext.current
    val playGreen = if (RedBoxIsDark) Color(0xFF00C875) else Color(0xFF01875F)
    val accent = Color(item.accentHex)

    var showMountDialog by remember { mutableStateOf(false) }
    var mountAsDriverIso by remember(item.id) { mutableStateOf(item.category == MarketplaceCategory.DRIVERS) }

    if (showMountDialog && resolvedIsoFile != null) {
        AlertDialog(
            onDismissRequest = { showMountDialog = false },
            containerColor = RedBoxSurface,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Album, contentDescription = null, tint = RedBoxCyan)
                    Spacer(Modifier.width(8.dp))
                    Text("Mount ISO on VM", fontWeight = FontWeight.Bold, color = RedBoxTextPrimary)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "ISO: ${resolvedIsoFile.name}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RedBoxCyan
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !mountAsDriverIso,
                            onClick = { mountAsDriverIso = false },
                            label = { Text("Primary ISO (CD 1)", fontSize = 11.sp) }
                        )
                        FilterChip(
                            selected = mountAsDriverIso,
                            onClick = { mountAsDriverIso = true },
                            label = { Text("Driver ISO (CD 2)", fontSize = 11.sp) }
                        )
                    }
                    if (savedVMs.isEmpty()) {
                        Text(
                            text = "No saved VMs yet. Use 'Create Instant Live VM' or create a VM first!",
                            fontSize = 12.sp,
                            color = RedBoxTextSecondary
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .heightIn(max = 260.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            savedVMs.forEachIndexed { idx, vm ->
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onMountIsoOnVm(idx, mountAsDriverIso)
                                            showMountDialog = false
                                        },
                                    shape = RoundedCornerShape(12.dp),
                                    color = RedBoxSurfaceElevated,
                                    border = BorderStroke(1.dp, RedBoxCardBorder)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.Computer, null, tint = playGreen, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(vm.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = RedBoxTextPrimary)
                                            Text("${vm.architecture} • ${vm.ram} • ${vm.diskInterface}", fontSize = 11.sp, color = RedBoxTextSecondary)
                                        }
                                        Icon(Icons.Filled.ChevronRight, null, tint = RedBoxTextMuted)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showMountDialog = false }) {
                    Text("Close", color = RedBoxTextSecondary)
                }
            }
        )
    }

    var userReviews by remember(item.id) {
        mutableStateOf(MarketplaceStorePrefs.getUserReviews(context, item.id))
    }
    val allReviews = remember(userReviews, item.id) { userReviews + item.defaultReviews }
    val computedRating = remember(allReviews, item.baseRating) {
        if (userReviews.isEmpty()) {
            item.baseRating
        } else {
            val baseWeight = 20f
            val totalScore = item.baseRating * baseWeight + userReviews.sumOf { it.rating }.toFloat()
            (totalScore / (baseWeight + userReviews.size)).coerceIn(1f, 5f)
        }
    }

    var showWriteReviewDialog by remember { mutableStateOf(false) }
    var draftStars by remember { mutableIntStateOf(5) }
    var draftComment by remember { mutableStateOf("") }

    if (showWriteReviewDialog) {
        AlertDialog(
            onDismissRequest = { showWriteReviewDialog = false },
            containerColor = RedBoxSurface,
            title = {
                Text("Rate ${item.name}", fontWeight = FontWeight.Bold, color = RedBoxTextPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Tap a star to rate your experience inside RedBox:",
                        fontSize = 12.sp,
                        color = RedBoxTextSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        (1..5).forEach { star ->
                            IconButton(onClick = { draftStars = star }) {
                                Icon(
                                    imageVector = if (star <= draftStars) Icons.Filled.Star else Icons.Filled.StarOutline,
                                    contentDescription = "$star stars",
                                    tint = if (star <= draftStars) playGreen else RedBoxTextMuted,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = draftComment,
                        onValueChange = { draftComment = it.take(300) },
                        label = { Text("Describe your experience (optional)") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val dateStr = SimpleDateFormat("MMM yyyy", Locale.US).format(Date())
                        val review = MarketplaceReview(
                            author = profileName.ifBlank { "RedBox User" },
                            rating = draftStars,
                            date = dateStr,
                            comment = draftComment.trim().ifBlank { "Great program for RedBox VMs!" }
                        )
                        userReviews = MarketplaceStorePrefs.addUserReview(context, item.id, review)
                        draftComment = ""
                        showWriteReviewDialog = false
                        Toast.makeText(context, "Review posted!", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = playGreen)
                ) {
                    Text("Post", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showWriteReviewDialog = false }) {
                    Text("Cancel", color = RedBoxTextSecondary)
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(RedBoxBackground)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 28.dp)
    ) {
        // ====================================================================
        // TOP BAR
        // ====================================================================
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = RedBoxTextPrimary
                )
            }
            Text(
                text = item.category.title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = RedBoxTextSecondary,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = RedBoxChipBg,
                border = BorderStroke(1.dp, RedBoxChipBorder)
            ) {
                Text(
                    text = "v${item.version}",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = RedBoxTextSecondary
                )
            }
            Spacer(Modifier.width(8.dp))
        }

        Column(modifier = Modifier.padding(horizontal = 18.dp)) {
            // ================================================================
            // GOOGLE PLAY HERO HEADER (ICON + TITLE + VERIFIED DEV)
            // ================================================================
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                MarketplaceAppIcon(item = item, size = 76.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = RedBoxTextPrimary,
                        lineHeight = 25.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = item.developer,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = playGreen
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Filled.Verified,
                            contentDescription = "Verified",
                            tint = playGreen,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Free  •  Verified for RedBox PC Emulator",
                        fontSize = 11.sp,
                        color = RedBoxTextMuted
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            // ================================================================
            // GOOGLE PLAY 4-COLUMN STATS STRIP (RATING | DOWNLOADS | SIZE | OS)
            // ================================================================
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlayStatColumn(
                    top = String.format(Locale.US, "%.1f ★", computedRating),
                    bottom = "${allReviews.size} reviews",
                    modifier = Modifier.weight(1f)
                )
                PlayVerticalDivider()
                PlayStatColumn(
                    top = RedBoxMarketplaceCatalog.formatDownloadCount(totalDownloads),
                    bottom = "Downloads",
                    modifier = Modifier.weight(1f)
                )
                PlayVerticalDivider()
                PlayStatColumn(
                    top = item.sizeLabel,
                    bottom = "Size",
                    modifier = Modifier.weight(1f)
                )
                PlayVerticalDivider()
                PlayStatColumn(
                    top = item.targetOs,
                    bottom = "Guest OS",
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(20.dp))

            // ================================================================
            // PRIMARY DOWNLOAD / PROGRESS / POST-DOWNLOAD ACTION BUTTONS
            // ================================================================
            if (progress != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = RedBoxSurface,
                    border = BorderStroke(1.dp, (if (isPaused) RedBoxCyan else playGreen).copy(alpha = 0.45f))
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = statusText ?: "Downloading...",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = RedBoxTextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = if (isPaused) onResume else onPause) {
                                Text(
                                    text = if (isPaused) "Resume" else "Pause",
                                    color = if (isPaused) playGreen else RedBoxCyan,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            TextButton(onClick = onCancel) {
                                Text("Cancel", color = RedBoxCrimson, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (progress >= 0f) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(50)),
                                color = if (isPaused) RedBoxCyan else playGreen,
                                trackColor = RedBoxDivider
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(50)),
                                color = playGreen,
                                trackColor = RedBoxDivider
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = onOpenDownloadManager) {
                                Icon(Icons.Filled.Bolt, null, tint = RedBoxCyan, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Open Download Manager", fontSize = 11.5.sp, color = RedBoxCyan, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            } else if (isDownloaded) {
                val isZippedFreeOs = item.category == MarketplaceCategory.FREE_OS &&
                    item.fileName.endsWith(".zip", ignoreCase = true)

                // Marketplace 2.0: Built-in 1-tap ZIP ISO Extractor for FreeDOS / ReactOS
                if (isZippedFreeOs && resolvedIsoFile == null) {
                    Button(
                        onClick = onExtractIso,
                        enabled = !isExtracting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(25.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = RedBoxCyan)
                    ) {
                        if (isExtracting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.Black
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("Extracting Bootable ISO...", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        } else {
                            Icon(Icons.Filled.FolderZip, null, tint = Color.Black, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Extract Bootable ISO (1-Tap)", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                // Marketplace 2.0: 1-Tap Instant Live VM & Mount on Existing VM for any ready ISO
                if (resolvedIsoFile != null) {
                    if (item.category == MarketplaceCategory.FREE_OS) {
                        Button(
                            onClick = onCreateLiveVm,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(25.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = RedBoxCrimson)
                        ) {
                            Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Create Instant Live VM", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Button(
                        onClick = { showMountDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = playGreen)
                    ) {
                        Icon(Icons.Filled.Album, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (item.category == MarketplaceCategory.DRIVERS) "Mount as Driver ISO on VM..." else "Mount ISO on Existing VM...",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                } else if (!isZippedFreeOs) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onCopyToSharedFolder,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(24.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = playGreen)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.FolderShared,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Send to VM Shared Folder",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = if (item.isIso) onExportDownloads else onCopyToSharedFolder,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, RedBoxCardBorder)
                    ) {
                        Text(
                            text = if (item.isIso) "Save to Downloads" else "Shared Folder",
                            fontSize = 12.sp,
                            color = RedBoxTextPrimary
                        )
                    }
                    OutlinedButton(
                        onClick = if (item.isIso) onCopyToSharedFolder else onExportDownloads,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, RedBoxCardBorder)
                    ) {
                        Text(
                            text = if (item.isIso) "Shared Folder" else "Save Downloads",
                            fontSize = 12.sp,
                            color = RedBoxTextPrimary
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onDownload,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, RedBoxCardBorder)
                ) {
                    Icon(Icons.Filled.Refresh, null, modifier = Modifier.size(16.dp), tint = RedBoxTextSecondary)
                    Spacer(Modifier.width(4.dp))
                    Text("Redownload (${item.fileName})", fontSize = 12.sp, color = RedBoxTextSecondary)
                }
            } else {
                Button(
                    onClick = onDownload,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(25.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = playGreen)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Download  (${item.sizeLabel})",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            }

            Spacer(Modifier.height(22.dp))

            // ================================================================
            // PLAY STORE PREVIEW HIGHLIGHT CARDS (HORIZONTAL CAROUSEL)
            // ================================================================
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item.highlights.forEachIndexed { idx, highlight ->
                    Surface(
                        modifier = Modifier
                            .width(185.dp)
                            .height(100.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = RedBoxSurface,
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.3f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            accent.copy(alpha = if (RedBoxIsDark) 0.22f else 0.12f),
                                            RedBoxSurface
                                        )
                                    )
                                )
                                .padding(14.dp)
                        ) {
                            Column(
                                verticalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Text(
                                    text = "HIGHLIGHT #${idx + 1}",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 1.sp,
                                    color = accent
                                )
                                Text(
                                    text = highlight,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = RedBoxTextPrimary,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(22.dp))

            // ================================================================
            // ABOUT THIS PROGRAM
            // ================================================================
            Text(
                text = "About this program",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = RedBoxTextPrimary
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = item.description,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = RedBoxTextSecondary
            )

            Spacer(Modifier.height(12.dp))

            // Category / OS Tags
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item.tags.forEach { tag ->
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = RedBoxChipBg,
                        border = BorderStroke(1.dp, RedBoxChipBorder)
                    ) {
                        Text(
                            text = tag,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = RedBoxTextSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            HorizontalDivider(color = RedBoxDivider)
            Spacer(Modifier.height(20.dp))

            // ================================================================
            // RATINGS AND REVIEWS (CLASSIC PLAY STORE LAYOUT)
            // ================================================================
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Ratings and reviews",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = RedBoxTextPrimary,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = { showWriteReviewDialog = true },
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, playGreen.copy(alpha = 0.5f)),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Filled.RateReview, null, tint = playGreen, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Write a review", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = playGreen)
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(104.dp)) {
                    Text(
                        text = String.format(Locale.US, "%.1f", computedRating),
                        fontSize = 44.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = RedBoxTextPrimary
                    )
                    Row {
                        val filled = computedRating.roundToInt().coerceIn(1, 5)
                        (1..5).forEach { i ->
                            Icon(
                                imageVector = if (i <= filled) Icons.Filled.Star else Icons.Filled.StarOutline,
                                contentDescription = null,
                                tint = playGreen,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "${allReviews.size} reviews",
                        fontSize = 11.sp,
                        color = RedBoxTextMuted
                    )
                }

                Spacer(Modifier.width(16.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val breakdown = listOf(
                        5 to 0.84f,
                        4 to 0.11f,
                        3 to 0.03f,
                        2 to 0.01f,
                        1 to 0.01f
                    )
                    breakdown.forEach { (star, ratio) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "$star",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = RedBoxTextSecondary,
                                modifier = Modifier.width(14.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(50)),
                                color = playGreen,
                                trackColor = RedBoxChipBg
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            // Individual Review Cards
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                allReviews.forEach { review ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = RedBoxSurface,
                        border = BorderStroke(1.dp, RedBoxCardBorder)
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(accent.copy(alpha = 0.22f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = review.author.firstOrNull()?.uppercase() ?: "R",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = accent
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = review.author,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = RedBoxTextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = review.date,
                                    fontSize = 11.sp,
                                    color = RedBoxTextMuted
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row {
                                (1..5).forEach { star ->
                                    Icon(
                                        imageVector = if (star <= review.rating) Icons.Filled.Star else Icons.Filled.StarOutline,
                                        contentDescription = null,
                                        tint = if (star <= review.rating) playGreen else RedBoxTextMuted,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = review.comment,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                color = RedBoxTextSecondary
                            )
                        }
                    }
                }
            }
        }

        // Clearly labeled bottom banner (strictly hidden during active downloads or running VMs)
        Spacer(Modifier.height(20.dp))
        MarketplaceSponsoredBannerSlot(
            isVmRunning = isVmRunning,
            isDownloadActive = isDownloadActive || progress != null
        )
    }
}

@Composable
private fun PlayStatColumn(
    top: String,
    bottom: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = top,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            color = RedBoxTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = bottom,
            fontSize = 11.sp,
            color = RedBoxTextSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun PlayVerticalDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(26.dp)
            .background(RedBoxDivider)
    )
}
