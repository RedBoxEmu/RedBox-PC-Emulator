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
    REDBOX_CLOUD(
        id = "redbox_cloud",
        displayName = "RedBox Cloud AI (Zero-Setup)",
        badge = "CLOUD v3",
        description = "Instant online Gemini, GPT, Llama & Mistral — no manual API key required!"
    ),
    OFFLINE(
        id = "offline",
        displayName = "Built-in RedBox AI v3",
        badge = "OFFLINE AI",
        description = "Instant, free, works offline & inspects your VMs locally"
    ),
    GEMINI(
        id = "gemini",
        displayName = "Google Gemini API (Own Key)",
        badge = "GEMINI BYOK",
        description = "Bring your own Gemini API key (Google AI Studio)"
    ),
    OPENAI_COMPAT(
        id = "openai",
        displayName = "OpenAI-Compatible API (Own Key)",
        badge = "CUSTOM API",
        description = "Works with OpenAI, Groq, OpenRouter, DeepSeek, or Ollama"
    );

    companion object {
        fun fromId(id: String?): RedBoxAiProvider =
            entries.firstOrNull { it.id == id } ?: REDBOX_CLOUD
    }
}

enum class RedBoxCloudModel(
    val id: String,
    val label: String,
    val description: String
) {
    GEMINI_FLASH("gemini", "Gemini", "Fast Google Gemini online model"),
    OPENAI_MINI("openai", "GPT-4o", "Balanced general chat & troubleshooting"),
    LLAMA_3("llama", "Llama 3", "Open-source Linux & QEMU specialist"),
    MISTRAL("mistral", "Mistral", "Lightweight technical assistant");

    companion object {
        fun fromId(id: String?): RedBoxCloudModel =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: GEMINI_FLASH
    }
}

data class RedBoxAiSettings(
    val provider: RedBoxAiProvider = RedBoxAiProvider.REDBOX_CLOUD,
    val cloudModel: String = RedBoxCloudModel.GEMINI_FLASH.id,
    val cloudProxyUrl: String = RedBoxAiEngine.DEFAULT_CLOUD_PROXY_URL,
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-2.5-flash",
    val openAiBaseUrl: String = "https://api.openai.com/v1",
    val openAiApiKey: String = "",
    val openAiModel: String = "gpt-4o-mini"
)

data class RedBoxAiVmFixProposal(
    val targetVmIndex: Int,
    val originalVm: VMModel,
    val optimizedVm: VMModel,
    val changes: List<String>
)

data class RedBoxAiVmBlueprint(
    val title: String,
    val summary: String,
    val vm: VMModel
)

data class RedBoxAiRichReply(
    val text: String,
    val sourceLabel: String = "RedBox AI • Offline",
    val fixProposal: RedBoxAiVmFixProposal? = null,
    val vmBlueprint: RedBoxAiVmBlueprint? = null
)

data class RedBoxChatMessage(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val sourceLabel: String = "RedBox AI",
    val timestamp: String = SimpleDateFormat("HH:mm", Locale.US).format(Date()),
    val fixProposal: RedBoxAiVmFixProposal? = null,
    val vmBlueprint: RedBoxAiVmBlueprint? = null
)

object RedBoxAiPrefs {
    private const val PREFS_NAME = "redbox_ai_assistant_prefs"

    fun load(context: Context): RedBoxAiSettings {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return RedBoxAiSettings(
            provider = RedBoxAiProvider.fromId(p.getString("provider", RedBoxAiProvider.REDBOX_CLOUD.id)),
            cloudModel = p.getString("cloud_model", RedBoxCloudModel.GEMINI_FLASH.id).orEmpty().ifBlank { RedBoxCloudModel.GEMINI_FLASH.id },
            cloudProxyUrl = p.getString("cloud_proxy_url", RedBoxAiEngine.DEFAULT_CLOUD_PROXY_URL).orEmpty().ifBlank { RedBoxAiEngine.DEFAULT_CLOUD_PROXY_URL },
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
            .putString("cloud_model", settings.cloudModel.trim().ifBlank { RedBoxCloudModel.GEMINI_FLASH.id })
            .putString("cloud_proxy_url", settings.cloudProxyUrl.trim().trimEnd('/').ifBlank { RedBoxAiEngine.DEFAULT_CLOUD_PROXY_URL })
            .putString("gemini_api_key", settings.geminiApiKey.trim())
            .putString("gemini_model", settings.geminiModel.trim().ifBlank { "gemini-2.5-flash" })
            .putString("openai_base_url", settings.openAiBaseUrl.trim().trimEnd('/').ifBlank { "https://api.openai.com/v1" })
            .putString("openai_api_key", settings.openAiApiKey.trim())
            .putString("openai_model", settings.openAiModel.trim().ifBlank { "gpt-4o-mini" })
            .apply()
    }
}

/**
 * Built-in VM-aware offline RedBox AI v3 engine + Zero-Setup Online Cloud client.
 * Pure Kotlin so it is fast, deterministic, privacy-safe, and unit-testable.
 */
object RedBoxAiEngine {
    const val DEFAULT_CLOUD_PROXY_URL = "https://text.pollinations.ai/openai"

    fun buildSystemContext(
        savedVMs: List<VMModel>,
        focusedVM: VMModel?,
        deviceSummary: String
    ): String = buildString {
        appendLine("You are RedBox AI Assistant v3 inside RedBox PC Emulator v2.0.0 Master Edition for Android (QEMU 11.1.1 x86/x86_64 with RGE v3.0 OpenGL ES 3.0 GPU engine).")
        appendLine("Help the user configure virtual machines, boost QEMU TCG performance, use QCOW2 live snapshots, RGE v3.0 GPU shaders, NVMe/VirtIO drivers, troubleshoot boot/BSOD/crash/network/audio/input issues, and answer general tech questions concisely and accurately.")
        appendLine("Key RedBox v2.0.0 Master Edition features: RGE v3.0 GPU Engine (EGL + OpenGL ES 3.0 dirty-rect upload + 6 live GLSL shaders: Bilinear, CAS Sharp, Pixel-Perfect, CRT Scanlines, Warm Amber, Retro Green + automatic NEON fallback), Live QCOW2 Snapshots (Save/Restore/Delete), Native QCOW2 v3 Sparse Disk Studio (~256 KB start), Live CD/DVD ISO Hot-Swap, NVMe PCIe SSD, Virtual Floppy Drive A:, Ensoniq ES1370 & USB Audio, VirtIO-9P Live Shared Folder, Sandbox Mode (-snapshot), Interactive QEMU Monitor Console, Live VM Desktop Thumbnails, Built-in Hardware H.264 MP4 Recorder, Host<->Guest Dropzone & Two-Way Clipboard Portal (http://10.0.2.2:8787), AirView Wi-Fi Live Stream, HDMI/USB-C External Monitor Desktop Mode, Picture-in-Picture (PiP), Physical Mouse Capture, Visual Gamepad Layout Editor, iOS Liquid Glass UI & Floating Pill Navigation Bar, Tablet Two-Pane Studio, and Zero-Setup Online RedBox AI v3.")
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
        return "${vm.name} [arch=${vm.architecture}, RAM=${vm.ram}, cores=${vm.cpuCores}, CPU=${vm.cpuModel}, machine=${vm.machineType}, diskBus=${vm.diskInterface}, cache=${vm.diskCacheMode}, display=${vm.displayAdapter} ${vm.displayResolution} ${vm.vramMb}MB, gfx=${vm.graphicsEngine}, sound=${vm.soundCard}, net=${vm.networkAdapter}, usb=${vm.usbController}, pointer=${vm.pointerMode}, hpetOff=${vm.disableHpet}, ioThread=${vm.virtioIoThread}, bigCore=${vm.bigCorePinning}, tcgCache=${vm.tcgCache}, mttcg=${vm.multiThreadedTcg}, bootMenu=${vm.bootMenu}, balloon=${vm.virtioBalloon}, disk='${vm.diskImageName.ifBlank { "none" }}', iso='${vm.isoImageName.ifBlank { "none" }}']"
    }

    /**
     * Audits a specific VMModel and returns concrete, prioritized recommendations + optimization score.
     */
    fun auditVm(vm: VMModel): String {
        val nameLower = vm.name.lowercase(Locale.US)
        val ramMb = RedBoxMemoryGuard.parseRamMb(vm.ram, fallbackMb = 1024)
        val cores = vm.cpuCores.filter { it.isDigit() }.toIntOrNull() ?: 1
        val tcgMb = vm.tcgCache.substringBefore(" ").toIntOrNull() ?: 256

        val isWin10Or11 = "10" in nameLower || "11" in nameLower || "win10" in nameLower || "win11" in nameLower
        val isWin7 = ("win" in nameLower && "7" in nameLower) || "win7" in nameLower
        val isWinXp = "xp" in nameLower
        val isWin98OrDos = "98" in nameLower || "95" in nameLower || "dos" in nameLower
        val isLinux = "linux" in nameLower || "ubuntu" in nameLower || "alpine" in nameLower ||
            "debian" in nameLower || "tinycore" in nameLower || "slitaz" in nameLower ||
            "arch" in nameLower || "mint" in nameLower

        val findings = mutableListOf<String>()
        var score = 100

        // 1. Storage media check
        if (vm.diskImage.isBlank() && vm.isoImage.isBlank()) {
            findings.add("No Disk Image or ISO attached yet — attach a disk (.qcow2/.img/.vhd) or a LiveCD ISO (v1.5.0 supports ISO-only LiveCD boot with zero disk setup!).")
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

        // 3. Disk bus check (advisory only for Windows — never auto-flipped to avoid BSOD 0x7B)
        if ((isWin10Or11 || isLinux) && vm.diskInterface.equals("IDE", ignoreCase = true)) {
            val recommendedBus = if (isLinux) "VirtIO SCSI" else "AHCI (or VirtIO SCSI after installing VirtIO drivers — don't switch on an already-installed Windows disk without drivers!)"
            findings.add("Disk Bus is set to legacy IDE, which bottlenecks boot and app loading. Recommended for fresh installs: $recommendedBus.")
            score -= 12
        }

        // 4. Machine type check
        if ((isWin10Or11 || isLinux) && vm.machineType == "pc") {
            findings.add("Machine Type is 'pc' (i440FX). Modern Windows 10/11 and Linux run smoother on 'q35' (PCIe chipset).")
            score -= 6
        }

        // 5. USB controller compatibility & performance
        if ((isWin7 || isWinXp || isWin98OrDos) && vm.usbController.equals("XHCI", ignoreCase = true)) {
            findings.add("Windows 7/XP/98 lack built-in USB 3.0 XHCI drivers — mouse/keyboard may not respond! Switch USB Controller to 'UHCI'.")
            score -= 15
        } else if ((isWin10Or11 || isLinux) && vm.usbController.equals("UHCI", ignoreCase = true)) {
            findings.add("USB Controller is UHCI (1,000 Hz polling overhead). Switch to 'XHCI' (USB 3.0) to free up CPU cycles.")
            score -= 10
        }

        // 6. RAM sizing
        if (isWin10Or11 && ramMb < 3072) {
            findings.add("RAM is ${ramMb} MB. Windows 10/11 swaps heavily under 3 GB — raising RAM to 4096 MB makes it snappier if your device has 8 GB+ RAM.")
            score -= 10
        }
        if (isWin98OrDos && ramMb > 512) {
            findings.add("Windows 98/DOS can crash with more than 512 MB RAM. Lower RAM to 128–256 MB.")
            score -= 12
        }

        // 7. TCG, Stability & v1.5.0 Hardware tuning
        if (cores >= 2 && !isWin98OrDos && !vm.multiThreadedTcg) {
            findings.add("Multi-Threaded TCG (MTTCG) is OFF with $cores cores. Enable MTTCG so each vCPU runs on its own thread.")
            score -= 12
        }
        if (tcgMb >= 1024) {
            findings.add("TCG Cache is ${tcgMb} MB — on Android this reserves excessive native RAM and risks LMK kills. 256 MB is the sweet spot for speed + stability.")
            score -= 10
        } else if (cores >= 4 && tcgMb < 256) {
            findings.add("TCG Cache is ${tcgMb} MB. Raise to 256 MB to reduce JIT code flushes.")
            score -= 6
        }
        if ((isWin10Or11 || isWin7) && cores >= 2 && vm.disableHpet) {
            findings.add("'Disable HPET' is ON for multi-core Windows, which can cause TSC clock drift or hangs. Keep HPET enabled on Windows.")
            score -= 8
        } else if (isLinux && !vm.disableHpet) {
            findings.add("On Linux, enabling 'Disable HPET' reduces timer emulation traps.")
            score -= 5
        }
        if (vm.virtioIoThread) {
            findings.add("'VirtIO Disk IOThread' adds extra thread contention on mobile ARM64 CPUs; turning it OFF improves stability.")
            score -= 5
        }
        if (vm.graphicsEngine != "RGE") {
            findings.add("Switch Graphics Engine to 'RGE' (RGE v2.2 Adaptive Idle-Throttle NEON) for smoother frame pacing, lower heat, and live FPS telemetry.")
            score -= 10
        }
        if ((isWin10Or11 || isWin7 || isLinux) && vm.displayResolution == "Auto") {
            findings.add("Set Custom EDID Resolution to '1280x720' (with 32 MB VRAM) so the guest OS boots straight into crisp widescreen HD.")
            score -= 5
        }
        if (vm.vramMb < 32 && (isWin10Or11 || isWin7 || isLinux)) {
            findings.add("Video RAM is ${vm.vramMb} MB — bumping VRAM to 32 MB improves desktop compositing and widescreen modes.")
            score -= 4
        }
        if ((isWin10Or11 || isWin7 || isWinXp) && vm.displayAdapter == "VirtIO VGA" && vm.threeDAcceleration) {
            findings.add("VirGL 3D Acceleration is only supported on Linux guests; disable 3D Acceleration for Windows guests to avoid black screens.")
            score -= 10
        }

        val clampedScore = score.coerceIn(20, 100)
        return buildString {
            appendLine("VM Audit: ${vm.name}")
            appendLine("Optimization Score: $clampedScore / 100")
            appendLine("Specs: ${vm.architecture} • ${vm.ram} • ${vm.cpuCores} (${vm.cpuModel}) • ${vm.machineType.uppercase(Locale.US)} • ${vm.diskInterface} (${vm.diskCacheMode}) • ${vm.displayAdapter} ${vm.displayResolution} (${vm.vramMb}MB) • ${vm.usbController} • ${vm.graphicsEngine}")
            appendLine()
            if (findings.isEmpty()) {
                appendLine("This VM is already tuned cleanly for RedBox v1.5.0! Pro tip: use 'Turbo (No-Flush)' Disk Cache while installing Windows for 2x–4x faster setup, or set Sound Card to 'None (Max Speed)' when you don't need audio.")
            } else {
                appendLine("Recommended Upgrades:")
                findings.forEachIndexed { idx, tip ->
                    appendLine("${idx + 1}. $tip")
                }
            }
        }.trim()
    }

    /**
     * Builds a safe, non-breaking 1-tap optimization proposal for a saved VM.
     * Deliberately NEVER flips an existing Windows VM's IDE bus to AHCI/VirtIO
     * (which could trigger BSOD 0x7B INACCESSIBLE_BOOT_DEVICE on installed OSes).
     */
    fun buildOptimizationProposal(vm: VMModel, vmIndex: Int): RedBoxAiVmFixProposal? {
        if (vmIndex < 0) return null
        val nameLower = vm.name.lowercase(Locale.US)
        val cores = vm.cpuCores.filter { it.isDigit() }.toIntOrNull() ?: 1
        val tcgMb = vm.tcgCache.substringBefore(" ").toIntOrNull() ?: 256

        val isWin10Or11 = "10" in nameLower || "11" in nameLower || "win10" in nameLower || "win11" in nameLower
        val isWin7 = ("win" in nameLower && "7" in nameLower) || "win7" in nameLower
        val isWinXp = "xp" in nameLower
        val isWin98OrDos = "98" in nameLower || "95" in nameLower || "dos" in nameLower
        val isLinux = "linux" in nameLower || "ubuntu" in nameLower || "alpine" in nameLower ||
            "debian" in nameLower || "tinycore" in nameLower || "slitaz" in nameLower ||
            "arch" in nameLower || "mint" in nameLower

        var next = vm
        val changes = mutableListOf<String>()

        if (next.graphicsEngine != "RGE") {
            changes.add("Graphics Engine: ${next.graphicsEngine} -> RGE (v2.2 Adaptive NEON)")
            next = next.copy(graphicsEngine = "RGE")
        }

        if ((isWin10Or11 || isLinux) && next.cpuModel in listOf("n270", "coreduo", "Default")) {
            val targetCpu = if (isLinux) "Skylake-Client" else "Haswell"
            changes.add("CPU Model: ${next.cpuModel} -> $targetCpu")
            next = next.copy(cpuModel = targetCpu)
        }

        if ((isWin7 || isWinXp || isWin98OrDos) && next.usbController.equals("XHCI", ignoreCase = true)) {
            changes.add("USB Controller: XHCI -> UHCI (Windows 7/XP/98 input compatibility)")
            next = next.copy(usbController = "UHCI")
        } else if ((isWin10Or11 || isLinux) && next.usbController.equals("UHCI", ignoreCase = true)) {
            changes.add("USB Controller: UHCI -> XHCI (lower polling CPU overhead)")
            next = next.copy(usbController = "XHCI")
        }

        if (tcgMb >= 1024 || (cores >= 4 && tcgMb < 256)) {
            changes.add("TCG Cache: ${next.tcgCache} -> 256 MB (safe zero-OOM sweet spot)")
            next = next.copy(tcgCache = "256 MB")
        }

        if (isWin98OrDos && next.multiThreadedTcg) {
            changes.add("MTTCG: ON -> OFF (retro single-core stability)")
            next = next.copy(multiThreadedTcg = false)
        } else if (!isWin98OrDos && cores >= 2 && !next.multiThreadedTcg) {
            changes.add("MTTCG: OFF -> ON ($cores cores parallel execution)")
            next = next.copy(multiThreadedTcg = true)
        }

        if ((isWin10Or11 || isWin7) && cores >= 2 && next.disableHpet) {
            changes.add("Disable HPET: ON -> OFF (prevents multi-core Windows hangs)")
            next = next.copy(disableHpet = false)
        } else if (isLinux && !next.disableHpet) {
            changes.add("Disable HPET: OFF -> ON (faster Linux timers)")
            next = next.copy(disableHpet = true)
        }

        if (next.virtioIoThread) {
            changes.add("VirtIO IOThread: ON -> OFF (reduces mobile thread contention)")
            next = next.copy(virtioIoThread = false)
        }

        if ((isWin10Or11 || isWin7 || isWinXp) && next.threeDAcceleration) {
            changes.add("3D Acceleration: ON -> OFF (VirGL is Linux-only)")
            next = next.copy(threeDAcceleration = false)
        }

        if ((isWin10Or11 || isWin7 || isLinux) && next.displayResolution == "Auto") {
            changes.add("Display Resolution: Auto -> 1280x720 (crisp EDID HD)")
            next = next.copy(displayResolution = "1280x720")
        }

        if ((isWin10Or11 || isWin7 || isLinux) && next.vramMb < 32) {
            changes.add("Video RAM: ${next.vramMb} MB -> 32 MB")
            next = next.copy(vramMb = 32)
        }

        if (!next.bigCorePinning) {
            changes.add("Performance Tuning (ADPF): OFF -> ON")
            next = next.copy(bigCorePinning = true)
        }

        if (changes.isEmpty()) return null
        return RedBoxAiVmFixProposal(
            targetVmIndex = vmIndex,
            originalVm = vm,
            optimizedVm = next,
            changes = changes
        )
    }

    /**
     * Generates a ready-to-create VMModel blueprint when the user asks AI to create/build a PC.
     */
    fun buildVmFromPrompt(prompt: String): RedBoxAiVmBlueprint? {
        val lower = prompt.lowercase(Locale.US)
        val wantsCreate = containsAny(
            lower,
            "build a", "build me", "create a", "create me", "make a", "make me",
            "new vm", "generate vm", "setup a", "set up a", "design a"
        )
        if (!wantsCreate) return null

        return when {
            containsAny(lower, "reactos") -> RedBoxAiVmBlueprint(
                title = "ReactOS 0.4.15 PC",
                summary = "x86 • 1024 MB • 1 Core • PC • IDE • Standard VGA 1024x768 • AC97 • RTL8139 • UHCI",
                vm = VMModel(
                    name = "ReactOS 0.4.15",
                    architecture = "x86",
                    ram = "1024 MB",
                    cpuCores = "1 Core",
                    cpuModel = "core2duo",
                    machineType = "pc",
                    diskInterface = "IDE",
                    displayAdapter = "Standard VGA",
                    displayResolution = "1024x768",
                    vramMb = 32,
                    graphicsEngine = "RGE",
                    soundCard = "AC97",
                    networkAdapter = "Realtek RTL8139",
                    usbController = "UHCI",
                    pointerMode = "Tablet",
                    bootPriority = "CD/DVD ISO First",
                    diskImage = "",
                    diskImageName = "",
                    isoImage = "",
                    isoImageName = "",
                    bootMenu = true,
                    multiThreadedTcg = false,
                    tcgCache = "256 MB",
                    disableHpet = false,
                    virtioIoThread = false,
                    bigCorePinning = true,
                    notes = "Built by RedBox AI v2 for ReactOS LiveCD/Install ISO."
                )
            )

            containsAny(lower, "windows 11", "win 11", "win11", "windows 10", "win 10", "win10") -> {
                val isWin11 = containsAny(lower, "11")
                val label = if (isWin11) "Windows 11 Turbo" else "Windows 10 Turbo"
                RedBoxAiVmBlueprint(
                    title = label,
                    summary = "x86_64 • 4096 MB • 4 Cores (Haswell) • Q35 • AHCI (Turbo Cache) • 1280x720 32MB • XHCI • E1000E",
                    vm = VMModel(
                        name = label,
                        architecture = "x86_64",
                        ram = "4096 MB",
                        cpuCores = "4 Cores",
                        cpuModel = "Haswell",
                        machineType = "q35",
                        diskInterface = "AHCI",
                        diskCacheMode = "Turbo (No-Flush)",
                        displayAdapter = "Standard VGA",
                        displayResolution = "1280x720",
                        vramMb = 32,
                        graphicsEngine = "RGE",
                        soundCard = "Intel HDA",
                        networkAdapter = "Intel E1000E",
                        usbController = "XHCI",
                        pointerMode = "Tablet",
                        bootPriority = "CD/DVD ISO First",
                    diskImage = "",
                    diskImageName = "",
                    isoImage = "",
                    isoImageName = "",
                        bootMenu = true,
                        multiThreadedTcg = true,
                        tcgCache = "256 MB",
                        disableHpet = false,
                        virtioIoThread = false,
                        bigCorePinning = true,
                        notes = "Built by RedBox AI v2. Tip: switch Disk Cache back to Writeback after OS setup if you want maximum crash-safety."
                    )
                )
            }

            containsAny(lower, "windows 7", "win 7", "win7") -> RedBoxAiVmBlueprint(
                title = "Windows 7 Fast",
                summary = "x86_64 • 2048 MB • 4 Cores (SandyBridge) • PC • AHCI • 1280x720 32MB • UHCI • E1000",
                vm = VMModel(
                    name = "Windows 7 Fast",
                    architecture = "x86_64",
                    ram = "2048 MB",
                    cpuCores = "4 Cores",
                    cpuModel = "SandyBridge",
                    machineType = "pc",
                    diskInterface = "AHCI",
                    diskCacheMode = "Turbo (No-Flush)",
                    displayAdapter = "Standard VGA",
                    displayResolution = "1280x720",
                    vramMb = 32,
                    graphicsEngine = "RGE",
                    soundCard = "Intel HDA",
                    networkAdapter = "Intel E1000",
                    usbController = "UHCI",
                    pointerMode = "Tablet",
                    bootPriority = "CD/DVD ISO First",
                    diskImage = "",
                    diskImageName = "",
                    isoImage = "",
                    isoImageName = "",
                    bootMenu = true,
                    multiThreadedTcg = true,
                    tcgCache = "256 MB",
                    disableHpet = false,
                    virtioIoThread = false,
                    bigCorePinning = true,
                    notes = "Built by RedBox AI v2 with UHCI for built-in Windows 7 mouse/keyboard support."
                )
            )

            containsAny(lower, "windows xp", "win xp", "winxp", "xp") -> RedBoxAiVmBlueprint(
                title = "Windows XP SP3 Retro",
                summary = "x86 • 1024 MB • 2 Cores (core2duo) • PC • IDE • 1024x768 32MB • AC97 • RTL8139 • UHCI",
                vm = VMModel(
                    name = "Windows XP SP3",
                    architecture = "x86",
                    ram = "1024 MB",
                    cpuCores = "2 Cores",
                    cpuModel = "core2duo",
                    machineType = "pc",
                    diskInterface = "IDE",
                    diskCacheMode = "Writeback",
                    displayAdapter = "Standard VGA",
                    displayResolution = "1024x768",
                    vramMb = 32,
                    graphicsEngine = "RGE",
                    soundCard = "AC97",
                    networkAdapter = "Realtek RTL8139",
                    usbController = "UHCI",
                    pointerMode = "Tablet",
                    bootPriority = "CD/DVD ISO First",
                    diskImage = "",
                    diskImageName = "",
                    isoImage = "",
                    isoImageName = "",
                    bootMenu = true,
                    multiThreadedTcg = true,
                    tcgCache = "256 MB",
                    disableHpet = false,
                    virtioIoThread = false,
                    bigCorePinning = true,
                    notes = "Built by RedBox AI v2 for Windows XP SP3 games & classic apps."
                )
            )

            containsAny(lower, "98", "95", "dos", "freedos", "retro") -> {
                val isDos = "dos" in lower && "98" !in lower
                RedBoxAiVmBlueprint(
                    title = if (isDos) "FreeDOS / MS-DOS Retro" else "Windows 98 SE Retro",
                    summary = if (isDos) {
                        "x86 • 128 MB • 1 Core (n270) • PC • IDE • 800x600 • SB16 • NE2000"
                    } else {
                        "x86 • 256 MB • 1 Core (n270) • PC • IDE • Cirrus VGA • SB16 • PCnet • Mouse"
                    },
                    vm = VMModel(
                        name = if (isDos) "FreeDOS Retro" else "Windows 98 SE",
                        architecture = "x86",
                        ram = if (isDos) "128 MB" else "256 MB",
                        cpuCores = "1 Core",
                        cpuModel = "n270",
                        machineType = "pc",
                        diskInterface = "IDE",
                        diskCacheMode = "Writeback",
                        displayAdapter = if (isDos) "Standard VGA" else "Cirrus VGA",
                        displayResolution = "800x600",
                        vramMb = 16,
                        graphicsEngine = "RGE",
                        soundCard = "Sound Blaster 16",
                        networkAdapter = if (isDos) "NE2000 (PCI)" else "AMD PCnet",
                        usbController = "UHCI",
                        pointerMode = "Mouse",
                        bootPriority = "CD/DVD ISO First",
                    diskImage = "",
                    diskImageName = "",
                    isoImage = "",
                    isoImageName = "",
                        bootMenu = true,
                        multiThreadedTcg = false,
                        tcgCache = "128 MB",
                        disableHpet = false,
                        virtioIoThread = false,
                        bigCorePinning = true,
                        notes = "Built by RedBox AI v2 for classic DOS / 9x software."
                    )
                )
            }

            containsAny(lower, "linux", "ubuntu", "alpine", "tinycore", "slitaz", "debian", "coding", "dev", "server") -> {
                val isLight = containsAny(lower, "tinycore", "slitaz", "alpine", "light", "fast")
                RedBoxAiVmBlueprint(
                    title = if (isLight) "Lightweight Linux Live" else "Linux Desktop Turbo",
                    summary = "x86_64 • ${if (isLight) "1024 MB • 2 Cores" else "2048 MB • 4 Cores"} (Skylake-Client) • Q35 • VirtIO SCSI • 1280x720 32MB • VirtIO Net & Sound • XHCI",
                    vm = VMModel(
                        name = if (isLight) "Linux Live Fast" else "Linux Desktop Turbo",
                        architecture = "x86_64",
                        ram = if (isLight) "1024 MB" else "2048 MB",
                        cpuCores = if (isLight) "2 Cores" else "4 Cores",
                        cpuModel = "Skylake-Client",
                        machineType = "q35",
                        diskInterface = "VirtIO SCSI",
                        diskCacheMode = "Turbo (No-Flush)",
                        displayAdapter = "Standard VGA",
                        displayResolution = "1280x720",
                        vramMb = 32,
                        graphicsEngine = "RGE",
                        soundCard = "VirtIO Sound",
                        networkAdapter = "VirtIO Network",
                        usbController = "XHCI",
                        pointerMode = "Tablet",
                        bootPriority = "CD/DVD ISO First",
                    diskImage = "",
                    diskImageName = "",
                    isoImage = "",
                    isoImageName = "",
                        bootMenu = true,
                        virtioBalloon = true,
                        multiThreadedTcg = true,
                        tcgCache = "256 MB",
                        disableHpet = true,
                        virtioIoThread = false,
                        bigCorePinning = true,
                        notes = "Built by RedBox AI v2. Ready for ISO-only LiveCD boot or QCOW2 installation!"
                    )
                )
            }

            else -> null
        }
    }

    /**
     * Crash & Log Doctor — analyzes RedBoxSupportLog output and pinpoints likely causes & fixes.
     */
    fun diagnoseSupportLog(reportText: String, savedVMs: List<VMModel>): String {
        val clean = reportText.trim()
        if (clean.isBlank()) {
            return """
            Crash & Log Doctor:
            No diagnostic log entries have been captured in this session yet.

            To capture a trace:
            1. Start your VM (if it stops, lags, or fails to boot, RedBox automatically records events).
            2. Come back here and tap "Diagnose last run", or open Settings -> Diagnostic Log to export the full report.
            """.trimIndent()
        }

        val lower = clean.lowercase(Locale.US)
        val clues = mutableListOf<String>()

        if (containsAny(lower, "out of memory", "oom", "cannot allocate", "enomem", "memory guard", "clamped", "low memory")) {
            clues.add("Memory Pressure / Android LMK: Your VM RAM + TCG Cache exceeded safe Android free memory. Lower VM RAM by 512–1024 MB and set TCG Cache to 256 MB (or enable VirtIO Memory Balloon on Linux).")
        }
        if (containsAny(lower, "died", "service disconnected", "killed", "sigkill", "sigsegv", "terminated unexpectedly")) {
            clues.add("VM Process Stopped Unexpectedly: Usually caused by Android killing the :qemu process for high RAM or an incompatible guest driver. Check Device Readiness Lab for safe RAM limits, keep TCG Cache at 256 MB, and disable 3D Acceleration on Windows.")
        }
        if (containsAny(lower, "eacces", "permission", "fd failed", "get_fd", "could not open", "no such file")) {
            clues.add("Storage / File Access Error: Android's storage permission for your disk or ISO expired or the file was moved. Re-select your Disk Image / ISO in Edit VM.")
        }
        if (containsAny(lower, "no bootable", "boot failed", "cannot find boot")) {
            clues.add("No Bootable Media: Verify your ISO or Disk Image is attached, set Boot Priority to 'CD-ROM First' when installing, or enable BIOS Boot Menu (v1.5.0) to pick the boot device manually.")
        }
        if (containsAny(lower, "thermal", "throttl", "severe", "critical")) {
            clues.add("Thermal Throttling Detected: Your device got warm. RGE v2.2 auto-paces FPS when warm — capping FPS to 30 Hz and using 2–4 cores helps keep temperatures cool.")
        }
        if (containsAny(lower, "audio", "aaudio", "opensl", "snd")) {
            clues.add("Audio Subsystem Notice: If audio crackles or stalls a VM, try 'VirtIO Sound' (Linux/Win+VirtIO), 'Intel HDA' (playback-only in v1.5.0), or 'None (Max Speed)'.")
        }
        if (containsAny(lower, "xhci", "usb")) {
            clues.add("USB Controller Notice: Windows 7 SP1, XP, and 98 require USB Controller = 'UHCI' instead of XHCI.")
        }

        val recentLines = clean.lines()
            .filter { it.isNotBlank() && !it.startsWith("===") && !it.startsWith("App:") && !it.startsWith("Device:") }
            .takeLast(6)

        return buildString {
            appendLine("Crash & Log Doctor Report")
            appendLine("VMs inspected: ${savedVMs.size}")
            appendLine()
            if (clues.isEmpty()) {
                appendLine("No critical crash signatures found in the recent log buffer.")
                appendLine("If a VM feels sluggish or freezes inside Windows/Linux:")
                appendLine("1. Ask me \"Auto-optimize my VM\" for a 1-tap safe tuning card.")
                appendLine("2. Check Settings -> Device Readiness Lab to verify safe RAM & thermal headroom.")
                appendLine("3. Try 'Turbo (No-Flush)' Disk Cache during OS installation.")
            } else {
                appendLine("Detected Issues & Fixes:")
                clues.forEachIndexed { i, clue ->
                    appendLine("${i + 1}. $clue")
                }
            }
            if (recentLines.isNotEmpty()) {
                appendLine()
                appendLine("Recent Log Tail:")
                recentLines.forEach { line ->
                    appendLine("• ${line.take(120)}")
                }
            }
        }.trim()
    }

    fun generateOfflineRichReply(
        prompt: String,
        savedVMs: List<VMModel>,
        focusedVM: VMModel? = null,
        focusedVmIndex: Int = -1,
        deviceSummary: String = "",
        supportLogReport: String = ""
    ): RedBoxAiRichReply {
        val q = prompt.trim()
        val lower = q.lowercase(Locale.US)

        // 1. Check for AI VM Builder ("Build a Windows XP VM", "Create a Linux VM", etc.)
        val blueprint = buildVmFromPrompt(q)
        if (blueprint != null) {
            return RedBoxAiRichReply(
                text = "I designed a tuned RedBox v1.5.0 blueprint for **${blueprint.title}**!\n\n${blueprint.summary}\n\nTap \"Create This VM\" below to add it directly to your Library (you can attach an ISO/disk or mount one in 1 tap from Market).",
                sourceLabel = "RedBox AI v2 • VM Builder",
                vmBlueprint = blueprint
            )
        }

        // 2. Check for Crash & Log Doctor
        if (containsAny(lower, "diagnose last", "log doctor", "why did", "last run", "last crash", "support log", "crash log", "stopped vm")) {
            return RedBoxAiRichReply(
                text = diagnoseSupportLog(supportLogReport, savedVMs),
                sourceLabel = "RedBox AI v2 • Log Doctor"
            )
        }

        // Resolve target VM + its index in savedVMs
        val namedIdx = savedVMs.indexOfFirst { vm ->
            vm.name.length >= 3 && lower.contains(vm.name.lowercase(Locale.US))
        }
        val targetIdx = when {
            namedIdx >= 0 -> namedIdx
            focusedVmIndex in savedVMs.indices -> focusedVmIndex
            focusedVM != null -> savedVMs.indexOfFirst { it.name == focusedVM.name }
            savedVMs.isNotEmpty() -> 0
            else -> -1
        }
        val targetVm = if (targetIdx in savedVMs.indices) savedVMs[targetIdx] else (focusedVM ?: savedVMs.firstOrNull())

        // 3. Check for Audit / Auto-Optimize with 1-tap Fix Proposal
        if (containsAny(lower, "audit", "analy", "check my vm", "my vm", "my config", "review my", "inspect", "auto-optim", "auto optim", "fix my vm", "optimize ")) {
            if (targetVm != null) {
                val auditText = auditVm(targetVm)
                val proposal = if (targetIdx >= 0) buildOptimizationProposal(targetVm, targetIdx) else null
                val suffix = if (proposal != null) {
                    "\n\nI prepared ${proposal.changes.size} safe 1-tap fix${if (proposal.changes.size == 1) "" else "es"} below (your disk bus is left untouched so existing Windows installs stay bootable)."
                } else ""
                return RedBoxAiRichReply(
                    text = auditText + suffix,
                    sourceLabel = if (proposal != null) "RedBox AI v2 • Auto-Optimizer" else "RedBox AI v2 • VM Audit",
                    fixProposal = proposal
                )
            }
        }

        val plain = generateOfflineReply(
            prompt = q,
            savedVMs = savedVMs,
            focusedVM = targetVm,
            deviceSummary = deviceSummary
        )
        return RedBoxAiRichReply(text = plain, sourceLabel = "RedBox AI v2 • Offline")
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
            // 0. QCOW2 / IMG / VHD / VDI Disk Creation & Import Tutorial (v2.0.0)
            containsAny(
                lower,
                "qcow2", "qcow", ".img", "img ", " img", "vhd", "vdi", "import disk", "add disk",
                "how to add", "how to import", "disk image", "disk tutorial", "create disk"
            ) -> {
                """
                How to Add & Import QCOW2, IMG, VHD & VDI Disks in RedBox v2.0.0:

                OPTION A — Create a Brand-New Blank Disk (Best for Clean OS Installs):
                1. Open Create VM (or Edit VM) -> Storage tab.
                2. Tap "Create Blank Disk (QCOW2 / Raw)" to open RedBox Disk Studio.
                3. Pick QCOW2 v3 (Recommended!):
                   • Starts at only ~256 KB on Android storage and grows dynamically up to 16–256 GB!
                   • Unlocks Live VM Snapshots (Save/Restore anytime) and 16 MB L2 metadata cache.
                4. Choose your size (e.g., 32 GB for Win 10/11, 16 GB for Win 7/Linux, 4 GB for Win XP) and tap Create — it attaches automatically!

                OPTION B — Import an Existing .qcow2, .img, .raw, .vhd, or .vdi File:
                1. Place your disk file in Android Downloads or any folder on internal storage (keep filenames ending in .qcow2, .img, .vhd, or .vdi so RedBox auto-detects the exact format!).
                2. Open Create VM (Step 2: Storage) or Edit VM -> Storage.
                3. Tap "Select Disk Image" and choose your .qcow2 / .img / .vhd / .vdi file from the Android file picker.
                4. Match the Disk Interface to how the OS was originally installed:
                   • Windows 10 / 11 -> NVMe (auto-sets Q35 PCIe) or AHCI
                   • Windows 7 / Vista -> AHCI
                   • Windows XP / 98 / DOS / ReactOS -> IDE (prevents BSOD 0x7B!)
                   • Linux -> NVMe, VirtIO SCSI, or VirtIO Block
                5. Set Boot Priority:
                   • Pre-installed disk image -> "Hard Disk First"
                   • Installing from an ISO -> attach your ISO under Primary ISO and choose "CD/DVD ISO First"

                Pro Tips:
                • Enable "Turbo (No-Flush)" Disk Cache during OS installation for 2x–4x faster setup!
                • Want to test an imported QCOW2/IMG safely without modifying it? Turn ON "Sandbox Mode (-snapshot)"!
                • You can also attach a second disk via "Shared Hard Drive" or "Virtual USB Flash Drive".
                """.trimIndent()
            }

            // 1. RAM / GPU / NVMe / KVM troubleshooting (v2.0.0)
            containsAny(lower, "nvme", "kvm", "task manager", "gpu", "2gb", "4gb", "ram showing", "ram fix") -> {
                """
                RedBox v2.0.0 — RAM, GPU, NVMe & KVM Guide:
                • Full 4 GB+ Guest RAM: RedBox v2.0.0 fixed MemoryGuard clamping so 6–8 GB devices pass the full 4096 MB (4 GB) and 12 GB+ devices pass 8192 MB (8 GB) straight into Windows & Linux! (Note: 32-bit Windows caps at ~3.2 GB; use x86_64 Windows for 4 GB+.)
                • Host RGE v3.0 GPU + Windows GPU Recognition:
                  - On the host, RGE v3.0 runs native OpenGL ES 3.0/2.0 on your phone/tablet's Adreno/Mali GPU (check live HUD -> HOST GPU).
                  - Inside Windows, Standard VGA uses Microsoft Basic Display Adapter (hidden by Windows Task Manager). Switch Display Adapter to "VirtIO VGA" or "VirtIO GPU (PCI)" and mount "VirtIO-Win Drivers ISO" from Market -> Drivers to install the Red Hat VirtIO GPU driver!
                  - Enable "3D Acceleration (VirGL)" with VirtIO VGA / VirtIO GPU (PCI) for hardware-accelerated OpenGL ES 3D guests.
                • NVMe SSD Detection: Selecting "NVMe" now automatically activates the Q35 PCIe chipset with compact 4-queue MSI-X so SeaBIOS, EDK2 UEFI, Windows 10/11 (stornvme.sys) & Linux detect NVMe out of the box!
                • Optional KVM: Toggle "Enable KVM Acceleration" in Create/Edit VM — uses /dev/kvm automatically on supported x86_64 KVM hosts and safely falls back to Turbo TCG on standard ARM64 Android devices.
                """.trimIndent()
            }

            // 2. VM Audit / Inspect / Optimize my VM
            containsAny(lower, "audit", "analy", "check my vm", "my vm", "my config", "diagnose", "review my", "inspect") -> {
                if (targetVm != null) {
                    auditVm(targetVm)
                } else {
                    "You haven't created any VMs yet!\n\nSay \"Build a Windows XP VM\" or \"Build a Linux VM\" right here for 1-tap creation, or tap 'New Machine' on Home -> pick an OS Quick-Setup Template!"
                }
            }

            // 2. VirtIO Drivers guide
            containsAny(lower, "virtio", "driver", "viostor", "vioscsi", "netkvm") -> {
                """
                VirtIO Drivers Installation Guide (RedBox v1.5.0):
                1. Open the Market tab -> Drivers -> download "VirtIO-Win Stable Drivers ISO" (Windows 10/11) or "VirtIO-Win Legacy ISO" (Windows XP/7).
                   Tip: For an already-installed Windows VM, the lightweight ~28 MB "VirtIO Guest Tools (64-bit)" MSI can be copied straight to your Shared Folder!
                2. In Marketplace 2.0, tap "Mount on VM..." right inside the item card to attach it as Driver ISO (CD-ROM 2) in 1 tap!
                3. Inside Windows Setup ("Load Driver") or Device Manager, browse the VirtIO CD drive:
                   • Storage (VirtIO SCSI): vioscsi\<winver>\amd64
                   • Storage (VirtIO Block): viostor\<winver>\amd64
                   • Network: NetKVM\<winver>\amd64
                   • Display: viogpu\<winver>\amd64
                   • Sound (new in v1.5.0!): viosnd\<winver>\amd64
                4. Once installed, switch your VM to VirtIO SCSI + VirtIO Network + VirtIO Sound for maximum speed!
                """.trimIndent()
            }

            // 3. Windows 10 / 11 guide
            containsAny(lower, "windows 11", "win 11", "win11", "windows 10", "win 10", "win10") -> {
                val auditNote = if (targetVm != null && ("10" in targetVm.name || "11" in targetVm.name)) {
                    "\n\n---\n" + auditVm(targetVm)
                } else ""
                """
                Best Settings for Windows 10 / 11 (RedBox v1.5.0):
                • Architecture: x86_64 • Machine Type: Q35
                • RAM: 4096 MB (check Device Readiness Lab for your device's safe max!)
                • CPU: 4 Cores • Model: Haswell • MTTCG: ON • TCG Cache: 256 MB (zero-OOM sweet spot)
                • Disk Bus: AHCI • Disk Cache: "Turbo (No-Flush)" during setup for 2x–4x faster installs!
                • USB Controller: XHCI (USB 3.0) • Pointer: Tablet (Direct Touch)
                • Display: Standard VGA • Resolution: 1280x720 • VRAM: 32 MB • Graphics Engine: RGE v2.2 (3D Accel OFF)
                • Network: Intel E1000E (built-in) or VirtIO Network
                • Audio: Intel HDA (playback-only hda-output in v1.5.0) or "None (Max Speed)"
                • Stability: Keep Disable HPET = OFF on multi-core Windows.$auditNote
                """.trimIndent()
            }

            // 4. Windows 7 guide
            containsAny(lower, "windows 7", "win 7", "win7") -> {
                """
                Best Settings for Windows 7 SP1 (RedBox v1.5.0):
                • Architecture: x86_64 (or x86 for 32-bit ISO)
                • RAM: 2048 MB • CPU: 4 cores • Model: SandyBridge • TCG Cache: 256 MB
                • Machine Type: PC (i440FX) • Disk Bus: AHCI • Disk Cache: Turbo (No-Flush) during install
                • Display: Standard VGA • 1280x720 • 32 MB VRAM • RGE v2.2
                • IMPORTANT — USB Controller: Set to UHCI! Windows 7 SP1 lacks built-in USB 3.0 XHCI drivers.
                • Pointer: Tablet (Direct Touch) • Network: Intel E1000 • Sound: Intel HDA
                • For VirtIO drivers on Win 7, use "VirtIO-Win Legacy ISO (XP / 7)" from Market -> Drivers (1-tap Mount!).
                """.trimIndent()
            }

            // 5. Windows XP / 98 / DOS / ReactOS retro guide
            containsAny(lower, "windows xp", "win xp", "winxp", "windows 98", "win98", "win 98", "freedos", "ms-dos", "dos", "retro", "reactos", "crt") -> {
                """
                Best Retro PC Settings (RedBox v1.5.0):
                • Windows XP SP3:
                  x86 • 1024 MB RAM • 2 cores (core2duo) • PC • IDE • Standard VGA 1024x768 (32 MB) • AC97 • Realtek RTL8139 • UHCI • Tablet
                • Windows 98 SE:
                  x86 • 256 MB RAM (stay <= 512 MB!) • 1 core (n270) • MTTCG OFF • PC • IDE • Cirrus VGA • Sound Blaster 16 • AMD PCnet • UHCI • Mouse
                • MS-DOS / FreeDOS & ReactOS 0.4.15:
                  Download FreeDOS 1.3 or ReactOS 0.4.15 LiveCD in Market -> Free OS, tap "Extract ISO", and tap "Create Live VM" to boot instantly with zero disk setup!
                • Retro Visuals: Enable the optional CRT Scanlines / Warm Amber / Retro Green filter from the in-VM Display menu!
                """.trimIndent()
            }

            // 6. Linux guide
            containsAny(lower, "linux", "ubuntu", "alpine", "tinycore", "slitaz", "debian", "arch", "mint") -> {
                """
                Best Settings for Linux Desktop / LiveCD (RedBox v1.5.0):
                • Architecture: x86_64 • Machine: Q35
                • CPU: 2–4 cores • Skylake-Client • MTTCG ON • TCG Cache: 256 MB • Disable HPET: ON
                • Disk Bus: VirtIO SCSI • Disk Cache: Turbo (No-Flush) • VirtIO Memory Balloon: ON
                • Network: VirtIO Network • Sound: VirtIO Sound (new in v1.5.0!) • USB: XHCI • Pointer: Tablet
                • Display: Standard VGA or VirtIO VGA • 1280x720 (32 MB VRAM) • RGE v2.2
                • Instant LiveCD Boot: Open Market -> Free OS for TinyCore 15, TinyCorePure64, SliTaz Core64, or Alpine Virt and tap "Create Live VM" — boots straight from ISO with zero disk image needed!
                """.trimIndent()
            }

            // 7. Troubleshooting: BSOD / Black Screen / Boot Failure / Crash
            containsAny(lower, "bsod", "blue screen", "black screen", "won't boot", "not booting", "no bootable", "stuck", "freeze", "crash", "error", "inaccessible") -> {
                """
                RedBox v1.5.0 Troubleshooting Checklist:
                1. "No bootable device":
                   • Attach a Disk Image or Primary ISO in Edit VM (v1.5.0 supports ISO-only LiveCD boot!).
                   • Set Boot Priority to "CD-ROM First" or enable "BIOS Boot Menu" (press Esc at boot to choose drive).
                2. BSOD 0x7B (INACCESSIBLE_BOOT_DEVICE) on Windows:
                   • Windows expects the same disk controller it was installed with (IDE vs AHCI vs VirtIO). Switch Disk Interface back to IDE/AHCI before booting.
                3. Black Screen on Boot:
                   • Use Display Adapter = "Standard VGA", Graphics Engine = "RGE", and 3D Acceleration = OFF (VirGL is Linux-only).
                4. Mouse/Keyboard Not Responding in Windows 7/XP:
                   • Switch USB Controller from XHCI to UHCI in Edit VM.
                5. Automatic Crash Diagnosis:
                   • Tap the "Diagnose last run" chip below and RedBox AI v2 will scan your live Diagnostic Log automatically!
                """.trimIndent()
            }

            // 8. Speed / FPS / Lag / Optimization / Thermal
            containsAny(lower, "fast", "speed", "fps", "lag", "slow", "boost", "turbo", "optim", "performance", "heat", "hot", "thermal", "battery") -> {
                val vmHint = if (targetVm != null) "\n\nWant me to auto-tune '${targetVm.name}' in 1 tap? Ask: \"Auto-optimize my VM\"" else ""
                """
                Top Ways to Maximize Speed & Stay Cool in RedBox v1.5.0:
                1. RGE v2.2 Adaptive Idle-Throttle: Automatically drops polling to 8 Hz when the desktop is still (saving heat & battery) and wakes instantly on touch or motion, plus auto-paces FPS if your phone gets warm!
                2. Disk Cache = "Turbo (No-Flush)": 2x–4x faster Windows/Linux installation and boot over Android storage.
                3. TCG Cache = 256 MB + Safe RAM: Check Settings -> Device Readiness Lab so Android's LMK never kills your VM.
                4. Custom EDID Resolution = 1280x720 (or 1024x768) + 32 MB VRAM: Sharp picture with much less pixel work than 1080p.
                5. USB Controller = XHCI (Win 10/11 & Linux) or UHCI (Win 7/XP/98).
                6. Audio: Intel HDA now runs playback-only (hda-output), VirtIO Sound cuts overhead on Linux, or choose "None (Max Speed)" for maximum CPU headroom.$vmHint
                """.trimIndent()
            }

            // 9. Controls / Touch / Mouse / Keyboard / Scaling / Macros
            containsAny(lower, "touch", "mouse", "cursor", "trackpad", "right click", "keyboard", "key", "ctrl", "alt", "del", "aspect", "scale", "scaling", "4:3", "16:9", "fullscreen", "macro") -> {
                """
                Controls, Touch, Macros & Display Guide (RedBox v1.5.0):
                • Direct Touch vs Trackpad: Tap "Touch" on the VM toolbar to switch live between Direct Touch (usb-tablet) and Trackpad mode.
                • Right-Click: Tap anywhere with 2 fingers (or Volume Up = Right Click, Volume Down = Left Click).
                • PC Keys Bar + Quick & Custom Macros (v1.5.0!): Open "PC Keys" for Ctrl+Alt+Del, Win+R, Win+E, TaskMgr (Ctrl+Shift+Esc), Copy/Paste, F1–F12, AND tap "+ Macro" to save custom text commands that type into the guest in 1 tap!
                • Retro Display Filter & Aspect Scaling: Tap Display / Aspect to cycle Fill, Fit, 4:3, 16:9 and toggle CRT Scanlines / Warm Amber / Retro Green.
                • Upgraded HUD: Shows live FPS Sparkline graph, Device Temperature (°C), Thermal status, and VM Uptime.
                """.trimIndent()
            }

            // 10. Networking / Internet / Port Forwarding
            containsAny(lower, "network", "internet", "wifi", "dns", "port", "forward", "ssh", "rdp", "slirp", "hostfwd") -> {
                """
                Networking & Port Forwarding Guide:
                • Internet Access: Enable Network -> Mode: User (NAT). RedBox hooks SLIRP DNS automatically so Android's internet works out of the box!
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

            // 11. Shared Folder / Files / Export / Import / Backup / USB
            containsAny(lower, "shared", "folder", "transfer", "copy file", "export", "import", "json", "backup", "restore", "screenshot", "cdrom", "cd-rom", "iso", "usb drive", "flash drive") -> {
                """
                Files, Virtual USB, Shared Folder & Full Backup Guide (v1.5.0):
                • Two-Way Shared Folder:
                  Enable "Shared Folder" in your VM -> manage files in Files tab -> RedBox Shared Folder (appears as a virtual FAT drive inside your VM).
                • Virtual USB Flash Drive (new in v1.5.0!):
                  Attach any .img/.raw/.qcow2 image in Create/Edit VM -> Virtual USB Flash Drive to mount it as a real removable USB stick inside Windows/Linux.
                • Full RedBox Backup & Restore (.redbox-backup.json):
                  Open Settings -> App & tools -> "Export Full RedBox Backup" or "Restore Full Backup" to back up all VMs, profile, theme, and toolbar layout in one file (API keys stay private and are never exported).
                • Single VM Export/Import: Use VM Details -> "Export VM Config (.json)" or Library -> "Import".
                """.trimIndent()
            }

            // 12. RedBox Info / Version / Donate / Themes / About / Readiness
            containsAny(lower, "info", "about", "version", "redbox", "qemu", "donate", "support", "theme", "light mode", "dark mode", "cloud", "api key", "gemini", "readiness", "device") -> {
                val deviceLine = if (deviceSummary.isNotBlank()) "\n• Your Device: $deviceSummary" else ""
                """
                RedBox PC Emulator v2.0.0 — Master Edition:
                • Engine: Native QEMU 11.1.1 (arm64-v8a) + RGE v3.0 GPU (OpenGL ES 3.0 dirty-rect upload + 6 live GLSL shaders)
                • Core 2.0: Live QCOW2 Snapshots (Save/Restore/Delete), Native QCOW2 v3 Disk Studio (~256 KB start), Live CD/DVD ISO Hot-Swap, NVMe SSD, Virtual Floppy A:, Ensoniq ES1370, USB Audio, VirtIO-9P, Sandbox Mode (-snapshot), QEMU Monitor Console
                • Pro Desktop & Media: Live VM Desktop Thumbnails, Built-in H.264 MP4 Recorder, Host↔Guest Dropzone & Clipboard Portal (http://10.0.2.2:8787), AirView Wi-Fi Stream, HDMI/USB-C External Monitor Desktop Mode, Picture-in-Picture (PiP), Physical Mouse Capture, Visual Gamepad Editor
                • Experience: iOS-inspired Liquid Glass UI & Floating Pill Nav Bar, Tablet Two-Pane Studio, Zero-Setup Online RedBox AI v3 (Gemini / GPT / Llama / Mistral + Offline Fallback)
                • Saved VMs on this device: ${savedVMs.size}$deviceLine
                • Support Development: Settings -> Community -> PayPal (paypal.me/RimvydopLTU) or Discord & YouTube.
                """.trimIndent()
            }

            // 13. Greetings / general help
            containsAny(lower, "hi", "hello", "hey", "help", "what can you do", "menu", "start") -> {
                val vmStatus = if (targetVm != null) {
                    "I can see your VM '${targetVm.name}' (${targetVm.ram}, ${targetVm.cpuCores}, ${targetVm.diskInterface}). Tap \"Auto-optimize my VM\" for a 1-tap safe upgrade card!"
                } else {
                    "You have no VMs yet — try saying \"Build a Linux VM\" or \"Build a Windows XP VM\" and I'll generate one in 1 tap!"
                }
                """
                Hi! I'm RedBox AI Assistant v2. $vmStatus

                What I can do offline right now:
                • 1-Tap Auto-Optimize your VM ("Auto-optimize my VM")
                • AI VM Builder ("Build a Windows XP VM" / "Build a Linux VM" / "Build a Windows 10 VM")
                • Crash & Log Doctor ("Diagnose last run")
                • VirtIO Drivers, Best OS Settings, BSOD/lag fixes & RedBox v1.5.0 guides

                Want general open-ended AI chat? Tap the sliders icon in the top bar to connect your own Gemini or OpenAI-compatible API key.
                """.trimIndent()
            }

            // 14. Default smart fallback
            else -> {
                val vmTip = if (targetVm != null) {
                    "\n\nQuick tip for '${targetVm.name}': ask \"Auto-optimize my VM\" for a personalized 1-tap upgrade card."
                } else ""
                """
                I'm running in Built-in Offline RedBox AI v2 mode, specialized in RedBox PC Emulator & QEMU VMs.

                Try asking:
                • "Auto-optimize my VM" — audit & apply safe 1-tap fixes
                • "Build a Windows XP VM" or "Build a Linux VM" — create a tuned VM in 1 tap
                • "Diagnose last run" — scan your Diagnostic Log for errors
                • "How to install VirtIO drivers"
                • "Best Windows 10 / 7 / XP / Linux settings"
                • "RedBox info" — see everything new in v1.5.0

                For general open-ended questions beyond RedBox & VMs, tap the sliders icon above to connect a Google Gemini or OpenAI-compatible API key!$vmTip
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
            RedBoxAiProvider.REDBOX_CLOUD -> queryRedBoxCloud(settings, history, systemPrompt)
            RedBoxAiProvider.GEMINI -> queryGemini(settings, history, systemPrompt)
            RedBoxAiProvider.OPENAI_COMPAT -> queryOpenAiCompatible(settings, history, systemPrompt)
            RedBoxAiProvider.OFFLINE -> throw IllegalStateException("Offline mode selected")
        }
    }

    /**
     * Zero-setup online multi-model Cloud AI endpoint (supports Gemini, GPT-4o, Llama 3, Mistral
     * with no manual API key required; also compatible with custom Cloudflare Worker proxy URLs).
     */
    private fun queryRedBoxCloud(
        settings: RedBoxAiSettings,
        history: List<RedBoxChatMessage>,
        systemPrompt: String
    ): String {
        val proxyUrl = settings.cloudProxyUrl.trim().trimEnd('/').ifBlank { DEFAULT_CLOUD_PROXY_URL }
        val chosenModel = RedBoxCloudModel.fromId(settings.cloudModel).id
        val candidateModels = listOf(chosenModel, "openai").distinct()

        var lastError: Exception? = null
        for (modelId in candidateModels) {
            try {
                val delegated = settings.copy(
                    openAiBaseUrl = proxyUrl,
                    openAiApiKey = "",
                    openAiModel = modelId
                )
                return queryOpenAiCompatible(delegated, history, systemPrompt)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("RedBox Cloud AI unreachable")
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
            conn.outputStream.use { RedBoxSafeIo.writeUtf8Streaming(it, body.toString()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.use {
                when (val res = RedBoxSafeIo.readUtf8Truncated(it, RedBoxSafeIo.MAX_HTTP_RESPONSE_BYTES)) {
                    is BoundedTextReadResult.Success -> res.text
                    else -> ""
                }
            }.orEmpty()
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
        val endpoint = when {
            baseUrl.endsWith("/chat/completions") -> baseUrl
            baseUrl.contains("pollinations.ai") -> baseUrl
            else -> "$baseUrl/chat/completions"
        }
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
            conn.outputStream.use { RedBoxSafeIo.writeUtf8Streaming(it, body.toString()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.use {
                when (val res = RedBoxSafeIo.readUtf8Truncated(it, RedBoxSafeIo.MAX_HTTP_RESPONSE_BYTES)) {
                    is BoundedTextReadResult.Success -> res.text
                    else -> ""
                }
            }.orEmpty()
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
    focusedVmIndex: Int = -1,
    autoAuditFocusedVm: Boolean = false,
    supportLogReport: String = "",
    onApplyVmFix: (Int, VMModel) -> Unit = { _, _ -> },
    onCreateVmFromAi: (VMModel) -> Unit = {},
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
    val appliedFixMessageIds = remember { mutableStateListOf<Long>() }
    val createdBlueprintMessageIds = remember { mutableStateListOf<Long>() }

    val resolvedFocusIndex = remember(focusedVmIndex, focusedVM, savedVMs) {
        when {
            focusedVmIndex in savedVMs.indices -> focusedVmIndex
            focusedVM != null -> savedVMs.indexOfFirst { it.name == focusedVM.name }
            else -> -1
        }
    }
    val liveFocusedVm = if (resolvedFocusIndex in savedVMs.indices) savedVMs[resolvedFocusIndex] else focusedVM

    val initialMessage = remember(liveFocusedVm?.name, savedVMs.size, autoAuditFocusedVm) {
        if (liveFocusedVm != null && autoAuditFocusedVm) {
            val proposal = if (resolvedFocusIndex >= 0) {
                RedBoxAiEngine.buildOptimizationProposal(liveFocusedVm, resolvedFocusIndex)
            } else null
            RedBoxChatMessage(
                id = 1L,
                isUser = false,
                text = RedBoxAiEngine.auditVm(liveFocusedVm),
                sourceLabel = if (proposal != null) "RedBox AI v2 • Auto-Optimizer" else "RedBox AI v2 • VM Audit",
                fixProposal = proposal
            )
        } else if (liveFocusedVm != null) {
            RedBoxChatMessage(
                id = 1L,
                isUser = false,
                text = "Hi! I'm RedBox AI Assistant v2, focused on your VM \"${liveFocusedVm.name}\".\n\nTap \"Auto-optimize ${liveFocusedVm.name}\" for a 1-tap tuning card, \"Diagnose last run\" to scan your diagnostic logs, or ask me to build a brand-new VM!",
                sourceLabel = "RedBox AI v2"
            )
        } else {
            val vmLine = if (savedVMs.isNotEmpty()) {
                "I can see ${savedVMs.size} saved VM${if (savedVMs.size == 1) "" else "s"} in your library."
            } else {
                "Ready to help you build your first virtual PC!"
            }
            RedBoxChatMessage(
                id = 1L,
                isUser = false,
                text = "Hi! I'm RedBox AI Assistant v2.\n$vmLine\n\nI can auto-optimize your VMs in 1 tap, generate ready-to-add VM blueprints (\"Build a Linux VM\"), and diagnose crashes from your logs — 100% offline or with your own Gemini / OpenAI key!",
                sourceLabel = "RedBox AI v2"
            )
        }
    }

    val messages = remember {
        mutableStateListOf(initialMessage)
    }

    val quickPrompts = remember(liveFocusedVm?.name, savedVMs.size) {
        buildList {
            add("How to add & import QCOW2 / IMG")
            if (liveFocusedVm != null) {
                add("Auto-optimize ${liveFocusedVm.name}")
            } else if (savedVMs.isNotEmpty()) {
                add("Auto-optimize my VM")
            }
            add("RAM, GPU, NVMe & KVM guide")
            add("Diagnose last run")
            add("Build a Linux VM")
            add("Build a Windows XP VM")
            add("Install VirtIO drivers")
            add("Best Windows 10 settings")
            add("Fix slow VM / lag")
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
            val richReply = if (activeSettings.provider == RedBoxAiProvider.OFFLINE) {
                delay(160L)
                RedBoxAiEngine.generateOfflineRichReply(
                    prompt = clean,
                    savedVMs = savedVMs,
                    focusedVM = liveFocusedVm,
                    focusedVmIndex = resolvedFocusIndex,
                    deviceSummary = deviceSummary,
                    supportLogReport = supportLogReport
                )
            } else {
                withContext(Dispatchers.IO) {
                    val localHelper = RedBoxAiEngine.generateOfflineRichReply(
                        prompt = clean,
                        savedVMs = savedVMs,
                        focusedVM = liveFocusedVm,
                        focusedVmIndex = resolvedFocusIndex,
                        deviceSummary = deviceSummary,
                        supportLogReport = supportLogReport
                    )
                    try {
                        val systemPrompt = RedBoxAiEngine.buildSystemContext(
                            savedVMs = savedVMs,
                            focusedVM = liveFocusedVm,
                            deviceSummary = deviceSummary
                        )
                        val cloud = RedBoxAiEngine.queryCloudAi(
                            settings = activeSettings,
                            history = historySnapshot,
                            systemPrompt = systemPrompt
                        )
                        val badgeLabel = if (activeSettings.provider == RedBoxAiProvider.REDBOX_CLOUD) {
                            "RedBox AI v3 • ${RedBoxCloudModel.fromId(activeSettings.cloudModel).label} Cloud"
                        } else {
                            "RedBox AI v3 • ${activeSettings.provider.badge}"
                        }
                        RedBoxAiRichReply(
                            text = cloud,
                            sourceLabel = badgeLabel,
                            fixProposal = localHelper.fixProposal,
                            vmBlueprint = localHelper.vmBlueprint
                        )
                    } catch (error: Exception) {
                        localHelper.copy(
                            text = "(Online Cloud AI unreachable right now — answered instantly via Built-in Offline RedBox AI v3)\n\n${localHelper.text}",
                            sourceLabel = "RedBox AI v3 • Offline Fallback"
                        )
                    }
                }
            }

            messages.add(
                RedBoxChatMessage(
                    id = nextId++,
                    isUser = false,
                    text = richReply.text,
                    sourceLabel = richReply.sourceLabel,
                    fixProposal = richReply.fixProposal,
                    vmBlueprint = richReply.vmBlueprint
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
                                text = "RedBox AI Assistant v3",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = RedBoxTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (settings.provider == RedBoxAiProvider.REDBOX_CLOUD) {
                                    RedBoxStatusOnline.copy(alpha = 0.18f)
                                } else if (settings.provider == RedBoxAiProvider.OFFLINE) {
                                    RedBoxCyan.copy(alpha = 0.16f)
                                } else {
                                    RedBoxCrimson.copy(alpha = 0.16f)
                                }
                            ) {
                                Text(
                                    text = if (settings.provider == RedBoxAiProvider.REDBOX_CLOUD) {
                                        "ONLINE • ${RedBoxCloudModel.fromId(settings.cloudModel).label.uppercase()}"
                                    } else {
                                        settings.provider.badge
                                    },
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (settings.provider == RedBoxAiProvider.REDBOX_CLOUD) {
                                        RedBoxStatusOnline
                                    } else if (settings.provider == RedBoxAiProvider.OFFLINE) {
                                        RedBoxCyan
                                    } else {
                                        RedBoxCrimson
                                    }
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
                                    text = "Chat cleared! Ask me to auto-optimize a VM, build a new PC, or diagnose your last run.",
                                    sourceLabel = "RedBox AI v2"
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
            // v2.0.0 Zero-Setup 1-Tap Cloud Model & Offline Switcher Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RedBoxCloudModel.entries.forEach { model ->
                    val active = settings.provider == RedBoxAiProvider.REDBOX_CLOUD && settings.cloudModel == model.id
                    Surface(
                        modifier = Modifier.clickable {
                            val updated = settings.copy(
                                provider = RedBoxAiProvider.REDBOX_CLOUD,
                                cloudModel = model.id
                            )
                            settings = updated
                            RedBoxAiPrefs.save(context, updated)
                        },
                        shape = RoundedCornerShape(99.dp),
                        color = if (active) RedBoxCrimson else RedBoxCardBg,
                        border = BorderStroke(1.dp, if (active) RedBoxCrimson else RedBoxCardBorder)
                    ) {
                        Text(
                            text = "✦ ${model.label}",
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) Color.White else RedBoxTextPrimary
                        )
                    }
                }
                val offlineActive = settings.provider == RedBoxAiProvider.OFFLINE
                Surface(
                    modifier = Modifier.clickable {
                        val updated = settings.copy(provider = RedBoxAiProvider.OFFLINE)
                        settings = updated
                        RedBoxAiPrefs.save(context, updated)
                    },
                    shape = RoundedCornerShape(99.dp),
                    color = if (offlineActive) RedBoxCyan else RedBoxCardBg,
                    border = BorderStroke(1.dp, if (offlineActive) RedBoxCyan else RedBoxCardBorder)
                ) {
                    Text(
                        text = "⚡ Offline Local",
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                        fontSize = 11.sp,
                        fontWeight = if (offlineActive) FontWeight.Bold else FontWeight.Medium,
                        color = if (offlineActive) Color.Black else RedBoxTextPrimary
                    )
                }
            }

            // Focused VM context bar
            if (liveFocusedVm != null) {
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
                                text = "VM Context: ${liveFocusedVm.name}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = RedBoxTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${liveFocusedVm.architecture} • ${liveFocusedVm.ram} • ${liveFocusedVm.cpuModel} • ${liveFocusedVm.diskInterface} • ${liveFocusedVm.displayResolution}",
                                fontSize = 10.sp,
                                color = RedBoxTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = { sendMessage("Auto-optimize ${liveFocusedVm.name}") },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("Optimize", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = RedBoxCrimson)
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
                        fixAlreadyApplied = msg.id in appliedFixMessageIds,
                        blueprintAlreadyCreated = msg.id in createdBlueprintMessageIds,
                        onCopy = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("RedBox AI", msg.text))
                            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                        },
                        onApplyFix = { proposal ->
                            onApplyVmFix(proposal.targetVmIndex, proposal.optimizedVm)
                            if (msg.id !in appliedFixMessageIds) appliedFixMessageIds.add(msg.id)
                            Toast.makeText(
                                context,
                                "Applied ${proposal.changes.size} optimizations to ${proposal.optimizedVm.name}",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        onCreateBlueprint = { blueprint ->
                            onCreateVmFromAi(blueprint.vm)
                            if (msg.id !in createdBlueprintMessageIds) createdBlueprintMessageIds.add(msg.id)
                            Toast.makeText(
                                context,
                                "Created \"${blueprint.vm.name}\" in your Library!",
                                Toast.LENGTH_SHORT
                            ).show()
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
    fixAlreadyApplied: Boolean = false,
    blueprintAlreadyCreated: Boolean = false,
    onCopy: () -> Unit,
    onApplyFix: (RedBoxAiVmFixProposal) -> Unit = {},
    onCreateBlueprint: (RedBoxAiVmBlueprint) -> Unit = {}
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 350.dp),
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

                // Interactive 1-Tap Auto-Optimize Diff Card
                if (message.fixProposal != null) {
                    val proposal = message.fixProposal
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = RedBoxSurfaceElevated,
                        border = BorderStroke(1.dp, RedBoxCyan.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = null,
                                    tint = RedBoxCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "1-Tap Safe Fixes (${proposal.changes.size})",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = RedBoxTextPrimary
                                )
                            }
                            proposal.changes.forEach { change ->
                                Text(
                                    text = "• $change",
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    color = RedBoxTextSecondary
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = { onApplyFix(proposal) },
                                enabled = !fixAlreadyApplied,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (fixAlreadyApplied) Color(0xFF22C55E) else RedBoxCyan,
                                    disabledContainerColor = Color(0xFF22C55E).copy(alpha = 0.25f),
                                    contentColor = Color.Black,
                                    disabledContentColor = Color(0xFF22C55E)
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = if (fixAlreadyApplied) Icons.Default.CheckCircle else Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (fixAlreadyApplied) "Applied to ${proposal.optimizedVm.name}" else "Apply Recommended Fixes",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Interactive AI VM Builder Blueprint Card
                if (message.vmBlueprint != null) {
                    val blueprint = message.vmBlueprint
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = RedBoxSurfaceElevated,
                        border = BorderStroke(1.dp, RedBoxCrimson.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Computer,
                                    contentDescription = null,
                                    tint = RedBoxCrimson,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = blueprint.title,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = RedBoxTextPrimary
                                )
                            }
                            Text(
                                text = blueprint.summary,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = RedBoxTextSecondary
                            )
                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = { onCreateBlueprint(blueprint) },
                                enabled = !blueprintAlreadyCreated,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = RedBoxCrimson,
                                    disabledContainerColor = Color(0xFF22C55E).copy(alpha = 0.25f),
                                    contentColor = Color.White,
                                    disabledContentColor = Color(0xFF22C55E)
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = if (blueprintAlreadyCreated) Icons.Default.CheckCircle else Icons.Default.AddCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (blueprintAlreadyCreated) "Added to Library" else "Create This VM",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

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
    var cloudModel by remember { mutableStateOf(current.cloudModel) }
    var cloudProxyUrl by remember { mutableStateOf(current.cloudProxyUrl) }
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

                if (provider == RedBoxAiProvider.REDBOX_CLOUD) {
                    Text("Cloud Model (Zero Manual API Key)", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RedBoxTextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        RedBoxCloudModel.entries.forEach { m ->
                            val sel = cloudModel == m.id
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { cloudModel = m.id },
                                shape = RoundedCornerShape(10.dp),
                                color = if (sel) RedBoxCyan else RedBoxSurfaceElevated,
                                border = BorderStroke(1.dp, if (sel) RedBoxCyan else RedBoxCardBorder)
                            ) {
                                Box(Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                    Text(m.label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (sel) Color.Black else RedBoxTextPrimary)
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = cloudProxyUrl,
                        onValueChange = { cloudProxyUrl = it },
                        label = { Text("Cloud Proxy URL (Optional Custom Worker)") },
                        placeholder = { Text(RedBoxAiEngine.DEFAULT_CLOUD_PROXY_URL) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Works out of the box with zero API key setup and automatically falls back to Offline RedBox AI v3 when offline.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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

                if (provider == RedBoxAiProvider.GEMINI || provider == RedBoxAiProvider.OPENAI_COMPAT) {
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
                            cloudModel = cloudModel,
                            cloudProxyUrl = cloudProxyUrl,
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
