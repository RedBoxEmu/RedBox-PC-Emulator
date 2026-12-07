package com.rimvydop.redboxpcemulator

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rimvydop.redboxpcemulator.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class RedBoxAiProvider(
    val id: String,
    val displayName: String,
    val badge: String,
    val description: String
) {
    OFFLINE(
        id = "offline",
        displayName = "Built-in RedBox AI",
        badge = "OFFLINE AI",
        description = "Instant, free, works offline & inspects your VMs locally"
    ),
    GEMINI(
        id = "gemini",
        displayName = "Google Gemini API",
        badge = "GEMINI",
        description = "Bring your own Gemini API key (Google AI Studio)"
    ),
    OPENAI_COMPAT(
        id = "openai",
        displayName = "OpenAI-Compatible API",
        badge = "CLOUD AI",
        description = "Works with OpenAI, Groq, OpenRouter, DeepSeek, or Ollama"
    );

    companion object {
        fun fromId(id: String?): RedBoxAiProvider =
            entries.firstOrNull { it.id == id } ?: OFFLINE
    }
}

data class RedBoxAiSettings(
    val provider: RedBoxAiProvider = RedBoxAiProvider.OFFLINE,
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-2.5-flash",
    val openAiBaseUrl: String = "https://api.openai.com/v1",
    val openAiApiKey: String = "",
    val openAiModel: String = "gpt-4o-mini"
)

data class RedBoxChatMessage(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val sourceLabel: String = "RedBox AI",
    val timestamp: String = SimpleDateFormat("HH:mm", Locale.US).format(Date())
)

object RedBoxAiPrefs {
    private const val PREFS_NAME = "redbox_ai_assistant_prefs"

    fun load(context: Context): RedBoxAiSettings {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return RedBoxAiSettings(
            provider = RedBoxAiProvider.fromId(p.getString("provider", RedBoxAiProvider.OFFLINE.id)),
            geminiApiKey = p.getString("gemini_api_key", "").orEmpty(),
            geminiModel = p.getString("gemini_model", "gemini-2.5-flash").orEmpty().ifBlank { "gemini-2.5-flash" },
            openAiBaseUrl = p.getString("openai_base_url", "https://api.openai.com/v1").orEmpty().ifBlank { "https://api.openai.com/v1" },
            openAiApiKey = p.getString("openai_api_key", "").orEmpty(),
            openAiModel = p.getString("openai_model", "gpt-4o-mini").orEmpty().ifBlank { "gpt-4o-mini" }
        )
    }

    fun save(context: Context, settings: RedBoxAiSettings) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("provider", settings.provider.id)
            .putString("gemini_api_key", settings.geminiApiKey.trim())
            .putString("gemini_model", settings.geminiModel.trim().ifBlank { "gemini-2.5-flash" })
            .putString("openai_base_url", settings.openAiBaseUrl.trim().trimEnd('/').ifBlank { "https://api.openai.com/v1" })
            .putString("openai_api_key", settings.openAiApiKey.trim())
            .putString("openai_model", settings.openAiModel.trim().ifBlank { "gpt-4o-mini" })
            .apply()
    }
}

/**
 * Built-in VM-aware offline RedBox AI engine + cloud prompt builder.
 * Pure Kotlin so it is fast, deterministic, privacy-safe, and unit-testable.
 */
object RedBoxAiEngine {

    fun buildSystemContext(
        savedVMs: List<VMModel>,
        focusedVM: VMModel?,
        deviceSummary: String
    ): String = buildString {
        appendLine("You are RedBox AI Assistant inside RedBox PC Emulator v1.4.0 for Android (QEMU 11.1.1 x86/x86_64 with RGE v2 Dirty-Rect NEON graphics engine).")
        appendLine("Help the user configure virtual machines, boost QEMU TCG performance, install VirtIO drivers, troubleshoot boot/BSOD/network/audio/input issues, and use RedBox features concisely and accurately.")
        appendLine("Key RedBox v1.4.0 features: XHCI USB 3.0 vs UHCI (use UHCI for Windows 7 SP1/XP/98), HPET Off, VirtIO SCSI + IOThread, Big.LITTLE ARM64 core pinning + Android ADPF, RGE v2 Dirty-Rect + live FPS cap, Direct Touch (usb-tablet) + 2-finger right-click, PC Keys Bar, Fill/Fit/4:3/16:9 Aspect Scaling, SLIRP Port Forwarding (host port 1024-65535), Two-Way Shared Folder (redbox_shared in Files tab), .redbox.json Export/Import, VMs Marketplace (Free OS, Drivers, Retro Games, Old Firefox, Apps), Theme Pack 1 + Light Mode.")
        if (deviceSummary.isNotBlank()) {
            appendLine("Host device: $deviceSummary")
        }
        if (focusedVM != null) {
            appendLine("Currently focused VM: ${summarizeVm(focusedVM)}")
        }
        if (savedVMs.isNotEmpty()) {
            appendLine("User's saved VMs (${savedVMs.size}):")
            savedVMs.take(8).forEachIndexed { idx, vm ->
                appendLine("${idx + 1}. ${summarizeVm(vm)}")
            }
        } else {
            appendLine("User currently has 0 saved VMs.")
        }
    }

    fun summarizeVm(vm: VMModel): String {
        return "${vm.name} [arch=${vm.architecture}, RAM=${vm.ram}, cores=${vm.cpuCores}, CPU=${vm.cpuModel}, machine=${vm.machineType}, diskBus=${vm.diskInterface}, display=${vm.displayAdapter}, gfx=${vm.graphicsEngine}, sound=${vm.soundCard}, net=${vm.networkAdapter}, usb=${vm.usbController}, pointer=${vm.pointerMode}, hpetOff=${vm.disableHpet}, ioThread=${vm.virtioIoThread}, bigCore=${vm.bigCorePinning}, tcgCache=${vm.tcgCache}, mttcg=${vm.multiThreadedTcg}, disk='${vm.diskImageName.ifBlank { "none" }}', iso='${vm.isoImageName.ifBlank { "none" }}']"
    }

    /**
     * Audits a specific VMModel and returns concrete, prioritized recommendations + optimization score.
     */
    fun auditVm(vm: VMModel): String {
        val nameLower = vm.name.lowercase(Locale.US)
        val ramMb = vm.ram.filter { it.isDigit() }.toIntOrNull() ?: 1024
        val cores = vm.cpuCores.filter { it.isDigit() }.toIntOrNull() ?: 1
        val tcgMb = vm.tcgCache.substringBefore(" ").toIntOrNull() ?: 256

        val isWin10Or11 = "10" in nameLower || "11" in nameLower || "win10" in nameLower || "win11" in nameLower
        val isWin7 = ("win" in nameLower && "7" in nameLower) || "win7" in nameLower
        val isWinXp = "xp" in nameLower
        val isWin98OrDos = "98" in nameLower || "95" in nameLower || "dos" in nameLower
        val isLinux = "linux" in nameLower || "ubuntu" in nameLower || "alpine" in nameLower ||
            "debian" in nameLower || "tinycore" in nameLower || "arch" in nameLower || "mint" in nameLower

        val findings = mutableListOf<String>()
        var score = 100

        // 1. Storage media check
        if (vm.diskImage.isBlank() && vm.isoImage.isBlank()) {
            findings.add("No Disk Image or ISO attached yet — attach a disk (.qcow2/.img/.vhd) or bootable ISO in Edit VM or download TinyCore/Alpine from Market -> Free OS.")
            score -= 15
        }

        // 2. CPU check
        if ((isWin10Or11 || isLinux) && vm.cpuModel in listOf("n270", "coreduo", "Default")) {
            val targetCpu = if (isLinux) "Skylake-Client" else "Haswell"
            findings.add("CPU '${vm.cpuModel}' limits modern 64-bit OS performance. Switch CPU Model to '$targetCpu' for SSE4.2/AVX acceleration.")
            score -= 18
        }
        if (isWin98OrDos && cores > 1) {
            findings.add("Retro OS '${vm.name}' runs best on 1 CPU core with MTTCG Off and Atom N270.")
            score -= 10
        }

        // 3. Disk bus check
        if ((isWin10Or11 || isLinux) && vm.diskInterface.equals("IDE", ignoreCase = true)) {
            val recommendedBus = if (isLinux) "VirtIO SCSI" else "AHCI (or VirtIO SCSI after installing VirtIO drivers)"
            findings.add("Disk Bus is set to legacy IDE, which bottlenecks boot and app loading. Switch to $recommendedBus.")
            score -= 15
        }

        // 4. Machine type check
        if ((isWin10Or11 || isLinux) && vm.machineType == "pc") {
            findings.add("Machine Type is 'pc' (i440FX). Modern Windows 10/11 and Linux run smoother on 'q35' (PCIe chipset).")
            score -= 6
        }

        // 5. USB controller compatibility & performance
        if (isWin7 && vm.usbController.equals("XHCI", ignoreCase = true)) {
            findings.add("Windows 7 SP1 lacks built-in USB 3.0 XHCI drivers — mouse/keyboard may not respond! Switch USB Controller to 'UHCI' for Windows 7.")
            score -= 15
        } else if ((isWin10Or11 || isLinux) && vm.usbController.equals("UHCI", ignoreCase = true)) {
            findings.add("USB Controller is UHCI (1,000 Hz polling overhead). Switch to 'XHCI' (USB 3.0) to free up CPU cycles.")
            score -= 10
        }

        // 6. RAM sizing
        if (isWin10Or11 && ramMb < 3072) {
            findings.add("RAM is ${ramMb} MB. Windows 10/11 swaps heavily under 3 GB — raising RAM to 4096 MB makes it noticeably snappier if your device has 8 GB+ RAM.")
            score -= 10
        }
        if (isWin98OrDos && ramMb > 512) {
            findings.add("Windows 98/DOS can crash with more than 512 MB RAM. Lower RAM to 128–256 MB.")
            score -= 12
        }

        // 7. TCG & Turbo toggles
        if (cores >= 4 && !vm.multiThreadedTcg) {
            findings.add("Multi-Threaded TCG (MTTCG) is OFF with $cores cores. Enable MTTCG so each vCPU runs on its own thread.")
            score -= 12
        }
        if (cores >= 6 && tcgMb < 512) {
            findings.add("With $cores cores, raise TCG Cache to 512 MB or 1024 MB to minimize JIT code cache flushes.")
            score -= 8
        }
        if (!vm.disableHpet) {
            findings.add("Enable 'Disable HPET' in Turbo Tuning to eliminate high-frequency timer emulation overhead.")
            score -= 8
        }
        if (!vm.bigCorePinning) {
            findings.add("Enable 'Big-Core Pinning + ADPF' to keep QEMU vCPUs scheduled on your phone/tablet's fastest cores.")
            score -= 6
        }
        if ((vm.diskInterface.startsWith("VirtIO", ignoreCase = true)) && !vm.virtioIoThread) {
            findings.add("Enable 'VirtIO Disk IOThread' so VirtIO disk I/O runs asynchronously off the main loop.")
            score -= 6
        }
        if (vm.graphicsEngine != "RGE") {
            findings.add("Switch Graphics Engine to 'RGE' (RGE v2 Dirty-Rect NEON) for faster frame presentation and live FPS telemetry.")
            score -= 10
        }
        if ((isWin10Or11 || isWin7 || isWinXp) && vm.displayAdapter == "VirtIO VGA" && vm.threeDAcceleration) {
            findings.add("VirGL 3D Acceleration is only supported on Linux guests; disable 3D Acceleration for Windows guests to avoid black screens.")
            score -= 10
        }

        val clampedScore = score.coerceIn(20, 100)
        return buildString {
            appendLine("VM Audit: ${vm.name}")
            appendLine("Optimization Score: $clampedScore / 100")
            appendLine("Specs: ${vm.architecture} • ${vm.ram} • ${vm.cpuCores} (${vm.cpuModel}) • ${vm.machineType.uppercase(Locale.US)} • ${vm.diskInterface} • ${vm.usbController} • ${vm.graphicsEngine}")
            appendLine()
            if (findings.isEmpty()) {
                appendLine("This VM is already tuned cleanly for RedBox v1.4.0! Pro tip: if you don't need audio, setting Sound Card to 'None (Max Speed)' gives another 5–10% FPS/CPU boost.")
            } else {
                appendLine("Recommended Upgrades:")
                findings.forEachIndexed { idx, tip ->
                    appendLine("${idx + 1}. $tip")
                }
            }
        }.trim()
    }

    fun generateOfflineReply(
        prompt: String,
        savedVMs: List<VMModel>,
        focusedVM: VMModel? = null,
        deviceSummary: String = ""
    ): String {
        val q = prompt.trim()
        val lower = q.lowercase(Locale.US)

        // Check if user mentioned a specific saved VM by name
        val namedVm = savedVMs.firstOrNull { vm ->
            vm.name.length >= 3 && lower.contains(vm.name.lowercase(Locale.US))
        }
        val targetVm = namedVm ?: focusedVM ?: savedVMs.firstOrNull()

        return when {
            // 1. VM Audit / Inspect / Optimize my VM
            containsAny(lower, "audit", "analy", "check my vm", "my vm", "my config", "diagnose", "review my", "inspect") -> {
                if (targetVm != null) {
                    auditVm(targetVm)
                } else {
                    "You haven't created any VMs yet!\n\nTap 'New Machine' on Home -> pick one of the 6 one-tap OS Quick-Setup Templates (Windows 10/11 Turbo, Windows 7 Fast, Windows XP, Windows 98 SE, Linux Desktop Turbo, or FreeDOS) -> attach your ISO/disk image, and ask me again to audit it."
                }
            }

            // 2. VirtIO Drivers guide
            containsAny(lower, "virtio", "driver", "viostor", "vioscsi", "netkvm") -> {
                """
                VirtIO Drivers Installation Guide (RedBox v1.4.0):
                1. Open the Market tab -> Drivers -> download "VirtIO-Win Stable Drivers ISO" (Windows 10/11) or "VirtIO-Win Legacy ISO" (Windows XP/7).
                   Tip: For an already-installed Windows VM, the lightweight ~28 MB "VirtIO Guest Tools (64-bit)" MSI can be copied straight to your Shared Folder!
                2. In Market, tap "Save to Downloads" (for ISOs) or "Copy to Shared Folder" (for MSI).
                3. Open your VM -> Edit Configuration -> attach the ISO as "Driver ISO (CD-ROM 2)".
                4. Inside Windows Setup ("Load Driver") or Device Manager, browse the VirtIO CD drive:
                   • Storage (VirtIO SCSI): vioscsi\<winver>\amd64
                   • Storage (VirtIO Block): viostor\<winver>\amd64
                   • Network: NetKVM\<winver>\amd64
                   • Display: viogpu\<winver>\amd64
                5. Once installed, switch your VM to VirtIO SCSI + IOThread + VirtIO Network for maximum disk and internet speed!
                """.trimIndent()
            }

            // 3. Windows 10 / 11 guide
            containsAny(lower, "windows 11", "win 11", "win11", "windows 10", "win 10", "win10") -> {
                val auditNote = if (targetVm != null && ("10" in targetVm.name || "11" in targetVm.name)) {
                    "\n\n---\n" + auditVm(targetVm)
                } else ""
                """
                Best Settings for Windows 10 / 11 (Turbo Preset):
                • Architecture: x86_64
                • RAM: 4096 MB (minimum 2048 MB for lightweight builds)
                • CPU: 4–6 cores • Model: Haswell or Skylake-Client • MTTCG: ON • TCG Cache: 512–1024 MB
                • Machine Type: Q35
                • Disk Bus: AHCI during setup (or VirtIO SCSI with Driver ISO mounted)
                • USB Controller: XHCI (USB 3.0) • Pointer: Tablet (Direct Touch)
                • Display: Standard VGA • Graphics Engine: RGE v2 (3D Accel OFF for Windows)
                • Network: Intel E1000E (built-in driver) or VirtIO Network
                • Turbo Flags: Disable HPET = ON, IOThread = ON, Big-Core Pinning = ON
                • Speed Hack: Set Sound Card to "None (Max Speed)" if you don't need audio.$auditNote
                """.trimIndent()
            }

            // 4. Windows 7 guide
            containsAny(lower, "windows 7", "win 7", "win7") -> {
                """
                Best Settings for Windows 7 SP1:
                • Architecture: x86_64 (or x86 for 32-bit ISO)
                • RAM: 2048 MB • CPU: 4 cores • Model: SandyBridge • TCG Cache: 512 MB
                • Machine Type: PC (i440FX) • Disk Bus: AHCI
                • IMPORTANT — USB Controller: Set to UHCI! Windows 7 SP1 does not include USB 3.0 XHCI drivers out of the box, so XHCI can make mouse/keyboard unresponsive.
                • Pointer: Tablet (Direct Touch) • Network: Intel E1000 • Sound: Intel HDA
                • For VirtIO drivers on Win 7, use "VirtIO-Win Legacy ISO (XP / 7)" from Market -> Drivers.
                """.trimIndent()
            }

            // 5. Windows XP / 98 / DOS retro guide
            containsAny(lower, "windows xp", "win xp", "winxp", "windows 98", "win98", "win 98", "freedos", "ms-dos", "dos", "retro") -> {
                """
                Best Retro PC Settings:
                • Windows XP SP3:
                  x86 • 1024 MB RAM • 2 cores (core2duo) • PC • IDE • Standard VGA • AC97 • Realtek RTL8139 • UHCI • Tablet
                • Windows 98 SE:
                  x86 • 256 MB RAM (stay <= 512 MB!) • 1 core (n270) • MTTCG OFF • PC • IDE • Cirrus VGA • Sound Blaster 16 • AMD PCnet • UHCI • Mouse
                • MS-DOS / FreeDOS:
                  x86 • 128 MB RAM • 1 core (n270) • MTTCG OFF • PC • IDE • Standard VGA • Sound Blaster 16 • NE2000 (PCI)
                  Tip: Grab FreeDOS 1.3 LiveCD or Freedoom / Chocolate Doom right inside Market!
                """.trimIndent()
            }

            // 6. Linux guide
            containsAny(lower, "linux", "ubuntu", "alpine", "tinycore", "debian", "arch", "mint") -> {
                """
                Best Settings for Linux Desktop / Server (Turbo):
                • Architecture: x86_64 • Machine: Q35
                • CPU: 4 cores • Skylake-Client • MTTCG ON • TCG Cache: 512 MB
                • Disk Bus: VirtIO SCSI + IOThread ON (Linux has built-in VirtIO drivers!)
                • Network: VirtIO Network (fastest) • USB: XHCI • Pointer: Tablet
                • Display: VirtIO VGA (or Standard VGA) + RGE v2
                • Quick Test ISOs: Open Market -> Free OS to download TinyCore Linux 15 (~23 MB, boots to GUI in seconds) or Alpine Linux Virt (~65 MB, built for VirtIO + SSH port forwarding).
                """.trimIndent()
            }

            // 7. Troubleshooting: BSOD / Black Screen / Boot Failure / Crash
            containsAny(lower, "bsod", "blue screen", "black screen", "won't boot", "not booting", "no bootable", "stuck", "freeze", "crash", "error", "inaccessible") -> {
                """
                RedBox Troubleshooting Checklist:
                1. "No bootable device":
                   • Make sure your Disk Image or Primary ISO is attached in Edit VM.
                   • When installing an OS from an ISO, set Boot Priority to "CD-ROM First".
                2. BSOD 0x7B (INACCESSIBLE_BOOT_DEVICE) on Windows:
                   • Your Windows install expects the same disk controller it was installed with (IDE vs AHCI vs VirtIO). Switch Disk Interface back to IDE/AHCI, or install VirtIO storage drivers before switching.
                3. Black Screen on Boot:
                   • Switch Display Adapter to "Standard VGA", Graphics Engine to "RGE", and turn 3D Acceleration OFF (VirGL is Linux-only).
                4. Mouse/Keyboard Not Responding in Windows 7/XP:
                   • Switch USB Controller from XHCI to UHCI in Edit VM.
                5. Need Exact Error Details?
                   • Open the VM Toolbar -> Logs (or Settings -> Diagnostic Log) to see live QEMU/RGE output.
                """.trimIndent()
            }

            // 8. Speed / FPS / Lag / Optimization
            containsAny(lower, "fast", "speed", "fps", "lag", "slow", "boost", "turbo", "optim", "performance") -> {
                val vmHint = if (targetVm != null) "\n\nWant me to inspect '${targetVm.name}' specifically? Ask: \"Analyze my VM\"" else ""
                """
                Top Ways to Maximize Speed in RedBox v1.4.0:
                1. Graphics Engine = RGE v2: Uses Dirty-Rect ARM NEON updates so unchanged pixels aren't re-converted. Cap FPS to 30 or 60 Hz in the VM display menu to save thermal headroom.
                2. USB Controller = XHCI: Eliminates legacy 1,000 Hz USB polling (use UHCI only on Win 98/XP/7).
                3. Disable HPET = ON: Stops expensive hardware timer emulation traps.
                4. Disk = VirtIO SCSI + IOThread (or AHCI): Avoid legacy IDE on modern OSes.
                5. Big-Core Pinning + ADPF = ON: Keeps vCPUs locked to your fastest ARM64 cores.
                6. CPU & Cache: Use 4–6 cores with MTTCG ON and 512–1024 MB TCG Cache (Haswell or Skylake-Client).
                7. Sound Card = "None (Max Speed)": Completely skips audio emulation when you don't need sound.$vmHint
                """.trimIndent()
            }

            // 9. Controls / Touch / Mouse / Keyboard / Scaling
            containsAny(lower, "touch", "mouse", "cursor", "trackpad", "right click", "keyboard", "key", "ctrl", "alt", "del", "aspect", "scale", "scaling", "4:3", "16:9", "fullscreen") -> {
                """
                Controls, Touch & Display Scaling Guide:
                • Direct Touch vs Trackpad: Tap the "Touch" button on the VM toolbar to switch live between Direct Touch (tap anywhere with usb-tablet) and Trackpad mode (relative cursor).
                • Right-Click: Tap anywhere with 2 fingers (or press Volume Up while the VM screen is open; Volume Down = Left Click).
                • Special PC Keys Bar: Tap "PC Keys" in the VM toolbar for one-tap Ctrl+Alt+Del, Win, Alt+Tab, Alt+F4, Esc, Tab, sticky Ctrl/Alt/Shift, F1–F12, and PrtSc.
                • Aspect Scaling: Tap "Aspect" in the toolbar to cycle Fill, Fit, 4:3, and 16:9 without restarting your VM.
                • Custom Toolbar: Tap the gear/customize option in the VM screen to reorder or hide any toolbar button (including CD-ROM swap, Logs, and Screenshots).
                """.trimIndent()
            }

            // 10. Networking / Internet / Port Forwarding
            containsAny(lower, "network", "internet", "wifi", "dns", "port", "forward", "ssh", "rdp", "slirp", "hostfwd") -> {
                """
                Networking & Port Forwarding Guide:
                • Internet Access: Enable Network -> Mode: User (NAT). RedBox automatically hooks SLIRP DNS so Android's internet works out of the box!
                • Best Network Adapter by OS:
                  - Windows 10 / 11: Intel E1000E (or VirtIO Network with drivers)
                  - Windows 7: Intel E1000
                  - Windows XP: Realtek RTL8139
                  - Windows 98: AMD PCnet
                  - Linux: VirtIO Network
                • Port Forwarding (SLIRP hostfwd):
                  In Create/Edit VM -> Port Forwarding, enter comma-separated rules:
                  Example: tcp:2222-22,tcp:8080-80
                  (Format: proto:hostPort-guestPort. Android non-root host ports must be 1024–65535.)
                """.trimIndent()
            }

            // 11. Shared Folder / Files / Export / Import / Screenshots
            containsAny(lower, "shared", "folder", "transfer", "copy file", "export", "import", "json", "screenshot", "cdrom", "cd-rom", "iso") -> {
                """
                Files, Shared Folder & Config Backup Guide:
                • Two-Way Shared Folder:
                  1. Enable "Shared Folder" in your VM settings.
                  2. Open the Files tab -> RedBox Shared Folder -> tap "Add File from Android" to place files into redbox_shared.
                  3. Inside your guest PC, files appear on a virtual FAT drive! Any file your VM saves there can be exported back to Android's Downloads/RedBox Shared folder in 1 tap.
                • Export / Import VM Config (.redbox.json):
                  - Export from VM Details ("Export VM Config (.json)") — safe to share across devices!
                  - Import from the VMs tab ("Import" button).
                • Screenshots & CD-ROM Swap:
                  Use the running VM toolbar's Screenshot button (saves to Pictures/RedBox Screenshots) and CD-ROM button to swap/eject ISOs.
                """.trimIndent()
            }

            // 12. RedBox Info / Version / Donate / Themes / About
            containsAny(lower, "info", "about", "version", "redbox", "qemu", "donate", "support", "theme", "light mode", "dark mode", "cloud", "api key", "gemini") -> {
                val deviceLine = if (deviceSummary.isNotBlank()) "\n• Your Device: $deviceSummary" else ""
                """
                RedBox PC Emulator — Info & Features:
                • Version: v1.4.0 (Performance & Control Update)
                • Engine: Native QEMU 11.1.1 (x86 / x86_64) + RGE v2 Dirty-Rect NEON Graphics
                • Saved VMs on this device: ${savedVMs.size}$deviceLine
                • Themes: Theme Pack 1 (Default, Winter, Halloween, Autumn, Summer) with full Dark & Light Mode in Settings -> Personal.
                • Cloud AI Mode: Tap the gear icon at the top right of this chat to optionally connect your own Google Gemini or OpenAI-compatible API key!
                • Support Development: Open Settings -> Community to send a voluntary tip with PayPal (paypal.me/RimvydopLTU) or join our Discord & YouTube community.
                """.trimIndent()
            }

            // 13. Greetings / general help
            containsAny(lower, "hi", "hello", "hey", "help", "what can you do", "menu", "start") -> {
                val vmStatus = if (targetVm != null) {
                    "I can see your VM '${targetVm.name}' (${targetVm.ram}, ${targetVm.cpuCores}, ${targetVm.diskInterface}). Tap \"Analyze my VM\" to get a full optimization audit!"
                } else {
                    "You have no VMs yet — ask me how to set up Windows 10, Windows 7, XP, Linux, or FreeDOS!"
                }
                """
                Hi! I'm RedBox AI Assistant. $vmStatus

                Here's what I can help with offline right now:
                • Audit & optimize your VM config ("Analyze my VM")
                • Best presets for Windows 10/11, Win 7, XP, Win 98, Linux & DOS
                • VirtIO Drivers installation step-by-step
                • Fix boot errors, BSODs, black screens & lag
                • Direct Touch, PC Keys Bar, Aspect Scaling & Port Forwarding
                • Shared Folder, Config Export/Import & RedBox v1.4.0 info

                Want general open-ended AI chat? Tap the settings icon in the top bar to connect your own Gemini or OpenAI-compatible API key.
                """.trimIndent()
            }

            // 14. Default smart fallback
            else -> {
                val vmTip = if (targetVm != null) {
                    "\n\nQuick tip for '${targetVm.name}': ask \"Analyze my VM\" for a personalized hardware & performance audit."
                } else ""
                """
                I'm running in Built-in Offline RedBox AI mode, specialized in RedBox PC Emulator & QEMU VMs.

                Try asking about:
                • "Analyze my VM" — audit your saved VM settings & score
                • "Best Windows 10 / 7 / XP / Linux settings"
                • "How to install VirtIO drivers"
                • "Fix slow VM / BSOD / black screen"
                • "How to use Direct Touch, PC Keys, or Port Forwarding"
                • "RedBox info & Shared Folder guide"

                For general open-ended questions beyond RedBox & VMs, tap the gear icon above to plug in a free Google Gemini or OpenAI-compatible API key!$vmTip
                """.trimIndent()
            }
        }
    }

    private fun containsAny(text: String, vararg needles: String): Boolean =
        needles.any { text.contains(it) }

    /**
     * Calls user-configured Google Gemini or OpenAI-compatible REST API.
     * Throws a readable Exception on error so caller can fall back cleanly to offline AI.
     */
    fun queryCloudAi(
        settings: RedBoxAiSettings,
        history: List<RedBoxChatMessage>,
        systemPrompt: String
    ): String {
        return when (settings.provider) {
            RedBoxAiProvider.GEMINI -> queryGemini(settings, history, systemPrompt)
            RedBoxAiProvider.OPENAI_COMPAT -> queryOpenAiCompatible(settings, history, systemPrompt)
            RedBoxAiProvider.OFFLINE -> throw IllegalStateException("Offline mode selected")
        }
    }

    private fun queryGemini(
        settings: RedBoxAiSettings,
        history: List<RedBoxChatMessage>,
        systemPrompt: String
    ): String {
        val apiKey = settings.geminiApiKey.trim()
        if (apiKey.isBlank()) throw IllegalStateException("Gemini API key is empty")
        val model = settings.geminiModel.trim().ifBlank { "gemini-2.5-flash" }
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"

        val contents = JSONArray()
        history.takeLast(12).forEach { msg ->
            contents.put(
                JSONObject().apply {
                    put("role", if (msg.isUser) "user" else "model")
                    put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", msg.text))
                    )
                }
            )
        }

        val body = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            )
            put("contents", contents)
        }

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 35_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }

        return try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val errMsg = runCatching { JSONObject(raw).getJSONObject("error").optString("message") }.getOrNull()
                throw IllegalStateException(errMsg?.takeIf { it.isNotBlank() } ?: "Gemini HTTP $code")
            }
            val json = JSONObject(raw)
            val candidates = json.optJSONArray("candidates")
            val text = candidates
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                ?.trim()
            if (text.isNullOrBlank()) throw IllegalStateException("Empty response from Gemini")
            text
        } finally {
            conn.disconnect()
        }
    }

    private fun queryOpenAiCompatible(
        settings: RedBoxAiSettings,
        history: List<RedBoxChatMessage>,
        systemPrompt: String
    ): String {
        val baseUrl = settings.openAiBaseUrl.trim().trimEnd('/').ifBlank { "https://api.openai.com/v1" }
        val endpoint = if (baseUrl.endsWith("/chat/completions")) baseUrl else "$baseUrl/chat/completions"
        val model = settings.openAiModel.trim().ifBlank { "gpt-4o-mini" }

        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            history.takeLast(12).forEach { msg ->
                put(
                    JSONObject()
                        .put("role", if (msg.isUser) "user" else "assistant")
                        .put("content", msg.text)
                )
            }
        }

        val body = JSONObject().apply {
            put("model", model)
            put("messages", messages)
        }

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 35_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            if (settings.openAiApiKey.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer ${settings.openAiApiKey.trim()}")
            }
        }

        return try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val errMsg = runCatching { JSONObject(raw).getJSONObject("error").optString("message") }.getOrNull()
                throw IllegalStateException(errMsg?.takeIf { it.isNotBlank() } ?: "API HTTP $code")
            }
            val json = JSONObject(raw)
            val text = json.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?.trim()
            if (text.isNullOrBlank()) throw IllegalStateException("Empty response from AI provider")
            text
        } finally {
            conn.disconnect()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RedBoxAiAssistantScreen(
    savedVMs: List<VMModel>,
    focusedVM: VMModel? = null,
    autoAuditFocusedVm: Boolean = false,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val deviceSummary = remember {
        "${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) • ${Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"}"
    }

    var settings by remember { mutableStateOf(RedBoxAiPrefs.load(context)) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var inputText by remember { mutableStateOf("") }
    var isThinking by remember { mutableStateOf(false) }
    var nextId by remember { mutableLongStateOf(2L) }

    val initialGreeting = remember(focusedVM, savedVMs.size) {
        if (focusedVM != null && autoAuditFocusedVm) {
            RedBoxAiEngine.auditVm(focusedVM)
        } else if (focusedVM != null) {
            "Hi! I'm RedBox AI Assistant, focused on your VM \"${focusedVM.name}\".\n\nAsk me to audit this VM's speed, fix boot/driver issues, set up VirtIO, or explain any RedBox v1.4.0 feature!"
        } else {
            val vmLine = if (savedVMs.isNotEmpty()) {
                "I can see ${savedVMs.size} saved VM${if (savedVMs.size == 1) "" else "s"} in your library."
            } else {
                "Ready to help you build your first virtual PC!"
            }
            "Hi! I'm RedBox AI Assistant.\n$vmLine\n\nAsk me to audit your VM, tune Windows/Linux speed, install VirtIO drivers, fix BSODs, or explore RedBox features. Works 100% offline — or connect Gemini / OpenAI in the top-right settings."
        }
    }

    val messages = remember {
        mutableStateListOf(
            RedBoxChatMessage(
                id = 1L,
                isUser = false,
                text = initialGreeting,
                sourceLabel = if (focusedVM != null && autoAuditFocusedVm) "RedBox AI • VM Audit" else "RedBox AI"
            )
        )
    }

    val quickPrompts = remember(focusedVM, savedVMs.size) {
        buildList {
            if (focusedVM != null) {
                add("Analyze ${focusedVM.name}")
            } else if (savedVMs.isNotEmpty()) {
                add("Analyze my VM")
            }
            add("Install VirtIO drivers")
            add("Best Windows 10 settings")
            add("Fix slow VM / lag")
            add("Best Linux setup")
            add("Port forwarding guide")
            add("Direct Touch & PC Keys")
            add("RedBox info")
        }
    }

    BackHandler { onBack() }

    LaunchedEffect(messages.size, isThinking) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    fun sendMessage(rawText: String) {
        val clean = rawText.trim()
        if (clean.isEmpty() || isThinking) return
        inputText = ""

        val userMsg = RedBoxChatMessage(
            id = nextId++,
            isUser = true,
            text = clean,
            sourceLabel = "You"
        )
        messages.add(userMsg)
        isThinking = true

        val historySnapshot = messages.toList()
        val activeSettings = settings

        scope.launch {
            val (replyText, label) = if (activeSettings.provider == RedBoxAiProvider.OFFLINE) {
                delay(180L)
                val offline = RedBoxAiEngine.generateOfflineReply(
                    prompt = clean,
                    savedVMs = savedVMs,
                    focusedVM = focusedVM,
                    deviceSummary = deviceSummary
                )
                offline to "RedBox AI • Offline"
            } else {
                withContext(Dispatchers.IO) {
                    try {
                        val systemPrompt = RedBoxAiEngine.buildSystemContext(
                            savedVMs = savedVMs,
                            focusedVM = focusedVM,
                            deviceSummary = deviceSummary
                        )
                        val cloud = RedBoxAiEngine.queryCloudAi(
                            settings = activeSettings,
                            history = historySnapshot,
                            systemPrompt = systemPrompt
                        )
                        cloud to "RedBox AI • ${activeSettings.provider.badge}"
                    } catch (error: Exception) {
                        val fallback = RedBoxAiEngine.generateOfflineReply(
                            prompt = clean,
                            savedVMs = savedVMs,
                            focusedVM = focusedVM,
                            deviceSummary = deviceSummary
                        )
                        "(${activeSettings.provider.displayName} unavailable: ${error.message ?: "check API key / internet"} — showing Built-in Offline AI answer)\n\n$fallback" to "RedBox AI • Offline Fallback"
                    }
                }
            }

            messages.add(
                RedBoxChatMessage(
                    id = nextId++,
                    isUser = false,
                    text = replyText,
                    sourceLabel = label
                )
            )
            isThinking = false
        }
    }

    if (showSettingsDialog) {
        RedBoxAiSettingsDialog(
            current = settings,
            onDismiss = { showSettingsDialog = false },
            onSave = { updated ->
                settings = updated
                RedBoxAiPrefs.save(context, updated)
                showSettingsDialog = false
                Toast.makeText(
                    context,
                    "AI provider set to ${updated.provider.displayName}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }

    Scaffold(
        containerColor = RedBoxBackground,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.linearGradient(listOf(RedBoxCrimson, RedBoxCyan))
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "RedBox AI Assistant",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = RedBoxTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (settings.provider == RedBoxAiProvider.OFFLINE) {
                                    RedBoxCyan.copy(alpha = 0.16f)
                                } else {
                                    RedBoxCrimson.copy(alpha = 0.16f)
                                }
                            ) {
                                Text(
                                    text = settings.provider.badge,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (settings.provider == RedBoxAiProvider.OFFLINE) RedBoxCyan else RedBoxCrimson
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = RedBoxTextPrimary
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showSettingsDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "AI Settings",
                            tint = RedBoxTextPrimary
                        )
                    }
                    IconButton(
                        onClick = {
                            messages.clear()
                            messages.add(
                                RedBoxChatMessage(
                                    id = nextId++,
                                    isUser = false,
                                    text = "Chat cleared! Ask me anything about your VMs, VirtIO drivers, or RedBox v1.4.0.",
                                    sourceLabel = "RedBox AI"
                                )
                            )
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = "Clear Chat",
                            tint = RedBoxTextSecondary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = RedBoxBackground)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
        ) {
            // Focused VM context bar
            if (focusedVM != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = RedBoxCardBg,
                    border = BorderStroke(1.dp, RedBoxCardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Computer,
                            contentDescription = null,
                            tint = RedBoxCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "VM Context: ${focusedVM.name}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = RedBoxTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${focusedVM.architecture} • ${focusedVM.ram} • ${focusedVM.cpuModel} • ${focusedVM.diskInterface}",
                                fontSize = 10.sp,
                                color = RedBoxTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = { sendMessage("Analyze ${focusedVM.name}") },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("Audit", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = RedBoxCrimson)
                        }
                    }
                }
            }

            // Messages list
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    ChatMessageBubble(
                        message = msg,
                        onCopy = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("RedBox AI", msg.text))
                            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                        }
                    )
                }

                if (isThinking) {
                    item(key = "thinking_indicator") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = RedBoxCyan
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "RedBox AI is thinking...",
                                fontSize = 12.sp,
                                color = RedBoxTextSecondary
                            )
                        }
                    }
                }
            }

            // Quick suggestion chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickPrompts.forEach { prompt ->
                    Surface(
                        modifier = Modifier.clickable(enabled = !isThinking) { sendMessage(prompt) },
                        shape = RoundedCornerShape(20.dp),
                        color = RedBoxCardBg,
                        border = BorderStroke(1.dp, RedBoxCardBorder)
                    ) {
                        Text(
                            text = prompt,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = RedBoxTextPrimary
                        )
                    }
                }
            }

            // Input bar
            Surface(
                color = RedBoxSurface,
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = {
                            Text(
                                text = "Ask about VMs, VirtIO, speed, errors...",
                                fontSize = 13.sp,
                                color = RedBoxTextSecondary
                            )
                        },
                        shape = RoundedCornerShape(22.dp),
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { sendMessage(inputText) })
                    )

                    Spacer(Modifier.width(8.dp))

                    Surface(
                        onClick = { sendMessage(inputText) },
                        enabled = inputText.isNotBlank() && !isThinking,
                        shape = CircleShape,
                        color = if (inputText.isNotBlank() && !isThinking) RedBoxCrimson else RedBoxCardBorder,
                        modifier = Modifier.size(46.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMessageBubble(
    message: RedBoxChatMessage,
    onCopy: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 340.dp),
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (message.isUser) 18.dp else 4.dp,
                bottomEnd = if (message.isUser) 4.dp else 18.dp
            ),
            color = if (message.isUser) RedBoxCrimson else RedBoxCardBg,
            border = if (message.isUser) null else BorderStroke(1.dp, RedBoxCardBorder)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (!message.isUser) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = message.sourceLabel,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = RedBoxCyan
                        )
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy reply",
                            tint = RedBoxTextSecondary,
                            modifier = Modifier
                                .size(15.dp)
                                .clickable(onClick = onCopy)
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                }

                Text(
                    text = message.text,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = if (message.isUser) Color.White else RedBoxTextPrimary
                )

                Spacer(Modifier.height(4.dp))

                Text(
                    text = message.timestamp,
                    fontSize = 9.sp,
                    color = if (message.isUser) Color.White.copy(alpha = 0.72f) else RedBoxTextSecondary,
                    modifier = Modifier.align(Alignment.End)
                )
            }
        }
    }
}

@Composable
private fun RedBoxAiSettingsDialog(
    current: RedBoxAiSettings,
    onDismiss: () -> Unit,
    onSave: (RedBoxAiSettings) -> Unit
) {
    var provider by remember { mutableStateOf(current.provider) }
    var geminiKey by remember { mutableStateOf(current.geminiApiKey) }
    var geminiModel by remember { mutableStateOf(current.geminiModel) }
    var openAiUrl by remember { mutableStateOf(current.openAiBaseUrl) }
    var openAiKey by remember { mutableStateOf(current.openAiApiKey) }
    var openAiModel by remember { mutableStateOf(current.openAiModel) }
    var showKeys by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = RedBoxCrimson)
                Spacer(Modifier.width(8.dp))
                Text("RedBox AI Provider")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Built-in RedBox AI works completely offline for free. Optionally connect your own cloud API key for general AI chat.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                RedBoxAiProvider.entries.forEach { option ->
                    val selected = provider == option
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { provider = option },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) RedBoxCrimson.copy(alpha = 0.14f) else RedBoxSurfaceElevated,
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) RedBoxCrimson else RedBoxCardBorder
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = option.displayName,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = RedBoxTextPrimary
                                )
                                Text(
                                    text = option.description,
                                    fontSize = 11.sp,
                                    color = RedBoxTextSecondary
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = RedBoxCrimson,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                if (provider == RedBoxAiProvider.GEMINI) {
                    OutlinedTextField(
                        value = geminiKey,
                        onValueChange = { geminiKey = it },
                        label = { Text("Gemini API Key") },
                        singleLine = true,
                        visualTransformation = if (showKeys) VisualTransformation.None else PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = geminiModel,
                        onValueChange = { geminiModel = it },
                        label = { Text("Gemini Model") },
                        placeholder = { Text("gemini-2.5-flash") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (provider == RedBoxAiProvider.OPENAI_COMPAT) {
                    OutlinedTextField(
                        value = openAiUrl,
                        onValueChange = { openAiUrl = it },
                        label = { Text("API Base URL") },
                        placeholder = { Text("https://api.openai.com/v1") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = openAiKey,
                        onValueChange = { openAiKey = it },
                        label = { Text("API Key") },
                        singleLine = true,
                        visualTransformation = if (showKeys) VisualTransformation.None else PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = openAiModel,
                        onValueChange = { openAiModel = it },
                        label = { Text("Model ID") },
                        placeholder = { Text("gpt-4o-mini") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (provider != RedBoxAiProvider.OFFLINE) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = showKeys, onCheckedChange = { showKeys = it })
                        Text("Show API key", fontSize = 12.sp)
                    }
                    Text(
                        text = "Your API key is stored only on this device and sent directly to your chosen provider.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        RedBoxAiSettings(
                            provider = provider,
                            geminiApiKey = geminiKey,
                            geminiModel = geminiModel,
                            openAiBaseUrl = openAiUrl,
                            openAiApiKey = openAiKey,
                            openAiModel = openAiModel
                        )
                    )
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
