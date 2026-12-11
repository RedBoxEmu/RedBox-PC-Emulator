package com.rimvydop.redboxpcemulator

/**
 * Verified QEMU 11.1.1 x86/x86_64 emulated CPU models supported by RedBox
 * starting from Intel Atom N270 and above.
 */
data class RedBoxCpuModelSpec(
    val id: String,
    val label: String,
    val tier: String,
    val summary: String
)

/**
 * One-tap tuned OS Quick-Setup Template (v1.4.0).
 */
data class RedBoxOsPreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val osCategory: String,
    val architecture: String,
    val ram: String,
    val cpuCores: String,
    val cpuModel: String,
    val tcgCache: String,
    val multiThreadedTcg: Boolean,
    val machineType: String,
    val diskInterface: String,
    val displayAdapter: String,
    val soundCard: String,
    val networkAdapter: String,
    val usbController: String,
    val pointerMode: String,
    val disableHpet: Boolean,
    val virtioIoThread: Boolean,
    val bigCorePinning: Boolean,
    val performancePreset: String
)

object RedBoxOsPresetCatalog {
    val presets: List<RedBoxOsPreset> = listOf(
        RedBoxOsPreset(
            id = "win10_11_turbo",
            title = "Windows 10 / 11 (Turbo)",
            subtitle = "Haswell • 4C • 3 GB • Q35 • XHCI • RGE v2.1",
            osCategory = "Windows",
            architecture = "x86_64",
            ram = "3072 MB",
            cpuCores = "4 cores",
            cpuModel = "Haswell",
            tcgCache = "256 MB",
            multiThreadedTcg = true,
            machineType = "q35",
            diskInterface = "AHCI",
            displayAdapter = "Standard VGA",
            soundCard = "Intel HDA",
            networkAdapter = "Intel E1000E",
            usbController = "XHCI",
            pointerMode = "Tablet",
            disableHpet = false, // Stable Windows multi-core TCG clock
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Turbo"
        ),
        RedBoxOsPreset(
            id = "win7_fast",
            title = "Windows 7 (Fast)",
            subtitle = "SandyBridge • 4C • AHCI • UHCI • Tablet",
            osCategory = "Windows",
            architecture = "x86_64",
            ram = "2048 MB",
            cpuCores = "4 cores",
            cpuModel = "SandyBridge",
            tcgCache = "256 MB",
            multiThreadedTcg = true,
            machineType = "pc",
            diskInterface = "AHCI",
            displayAdapter = "Standard VGA",
            soundCard = "Intel HDA",
            networkAdapter = "Intel E1000",
            usbController = "UHCI", // Win 7 SP1 lacks built-in USB 3.0 XHCI driver
            pointerMode = "Tablet",
            disableHpet = false,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Performance"
        ),
        RedBoxOsPreset(
            id = "winxp_classic",
            title = "Windows XP SP3",
            subtitle = "Core 2 Duo • 2C • IDE • AC97 • RTL8139",
            osCategory = "Windows",
            architecture = "x86",
            ram = "1024 MB",
            cpuCores = "2 cores",
            cpuModel = "core2duo",
            tcgCache = "256 MB",
            multiThreadedTcg = true,
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Standard VGA",
            soundCard = "AC97",
            networkAdapter = "Realtek RTL8139",
            usbController = "UHCI",
            pointerMode = "Tablet",
            disableHpet = false,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Balanced"
        ),
        RedBoxOsPreset(
            id = "win98_retro",
            title = "Windows 98 SE (Retro)",
            subtitle = "Atom N270 • 1C • 256 MB • IDE • SB16",
            osCategory = "Windows",
            architecture = "x86",
            ram = "256 MB",
            cpuCores = "1 core",
            cpuModel = "n270",
            tcgCache = "128 MB",
            multiThreadedTcg = false,
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Cirrus VGA",
            soundCard = "Sound Blaster 16",
            networkAdapter = "AMD PCnet",
            usbController = "UHCI",
            pointerMode = "Mouse",
            disableHpet = true,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Compatibility"
        ),
        RedBoxOsPreset(
            id = "linux_turbo",
            title = "Linux Desktop (Turbo)",
            subtitle = "Skylake • 4C • Q35 • VirtIO SCSI • XHCI",
            osCategory = "Linux",
            architecture = "x86_64",
            ram = "2048 MB",
            cpuCores = "4 cores",
            cpuModel = "Skylake-Client",
            tcgCache = "256 MB",
            multiThreadedTcg = true,
            machineType = "q35",
            diskInterface = "VirtIO SCSI",
            displayAdapter = "VirtIO VGA",
            soundCard = "Intel HDA",
            networkAdapter = "VirtIO Network",
            usbController = "XHCI",
            pointerMode = "Tablet",
            disableHpet = true,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Turbo"
        ),
        RedBoxOsPreset(
            id = "dos_freedos",
            title = "MS-DOS / FreeDOS",
            subtitle = "Atom N270 • 1C • 128 MB • SB16 • Retro",
            osCategory = "Other",
            architecture = "x86",
            ram = "128 MB",
            cpuCores = "1 core",
            cpuModel = "n270",
            tcgCache = "128 MB",
            multiThreadedTcg = false,
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Standard VGA",
            soundCard = "Sound Blaster 16",
            networkAdapter = "NE2000 (PCI)",
            usbController = "UHCI",
            pointerMode = "Mouse",
            disableHpet = true,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Compatibility"
        )
    )
}

data class SafeVmMemoryBudget(
    val effectiveRamMb: Int,
    val effectiveTcgCacheMb: Int,
    val wasClamped: Boolean
)

/**
 * Protects isolated :qemu VMs from Android lmkd SIGKILL ("VM unexpectedly stopped")
 * and severe ZRAM swap lag by clamping guest RAM + TCG JIT cache to safe host headroom.
 */
object RedBoxMemoryGuard {
    fun computeSafeBudget(
        requestedRamMb: Int,
        requestedTcgCacheMb: Int,
        hostTotalRamMb: Int,
        hostAvailRamMb: Int
    ): SafeVmMemoryBudget {
        val safeReqRam = requestedRamMb.coerceAtLeast(128)
        val validReqTcg = when (requestedTcgCacheMb) {
            128, 256, 512, 1024, 2048 -> requestedTcgCacheMb
            else -> 256
        }
        if (hostTotalRamMb <= 0) {
            val cappedTcg = minOf(validReqTcg, 256)
            return SafeVmMemoryBudget(safeReqRam, cappedTcg, cappedTcg != validReqTcg)
        }

        val maxTcgMb = when {
            hostTotalRamMb <= 4600 -> 128
            hostTotalRamMb <= 9000 -> 256
            else -> 512
        }
        val effectiveTcg = minOf(validReqTcg, maxTcgMb)

        val maxProcessMb = maxOf(512, (hostTotalRamMb * 62) / 100)
        val availCeilingMb = if (hostAvailRamMb > 0) {
            maxOf(512, hostAvailRamMb + 768)
        } else {
            maxProcessMb
        }
        val safeTotalForVm = minOf(maxProcessMb, availCeilingMb)
        val maxGuestRamMb = maxOf(256, safeTotalForVm - effectiveTcg - 256)
        val effectiveRam = if (safeReqRam > maxGuestRamMb) {
            maxOf(256, (maxGuestRamMb / 128) * 128)
        } else {
            safeReqRam
        }
        val wasClamped = effectiveRam != safeReqRam || effectiveTcg != validReqTcg
        return SafeVmMemoryBudget(effectiveRam, effectiveTcg, wasClamped)
    }
}

object RedBoxPortForwardValidator {
    /**
     * Parses and validates comma-separated SLIRP port forwarding rules in the format:
     * "tcp:2222-22,udp:19132-19132" (host port must be 1024..65535 on Android non-root).
     */
    fun parseValidRules(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return raw.split(",").mapNotNull { entry ->
            val clean = entry.trim().lowercase()
            val match = Regex("""^(tcp|udp):(\d{4,5})-(\d{1,5})$""").matchEntire(clean)
                ?: return@mapNotNull null
            val proto = match.groupValues[1]
            val hostPort = match.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            val guestPort = match.groupValues[3].toIntOrNull() ?: return@mapNotNull null
            if (hostPort in 1024..65535 && guestPort in 1..65535) {
                "$proto:$hostPort-$guestPort"
            } else {
                null
            }
        }
    }
}

object RedBoxCpuCatalog {
    val models: List<RedBoxCpuModelSpec> = listOf(
        RedBoxCpuModelSpec("Default", "Default", "Auto", "QEMU automatic selection"),
        RedBoxCpuModelSpec("n270", "Atom N270", "Legacy / Netbook", "Intel Atom N270 (x86 32-bit, SSE3/SSSE3)"),
        RedBoxCpuModelSpec("coreduo", "Core Duo", "Classic", "Intel Core Duo Yonah (x86 32-bit)"),
        RedBoxCpuModelSpec("core2duo", "Core 2 Duo", "Classic 64", "Intel Core 2 Duo (x86_64, broad XP/7 compat)"),
        RedBoxCpuModelSpec("Penryn", "Penryn", "Classic 64", "Intel Core 2 45nm (SSE4.1)"),
        RedBoxCpuModelSpec("Nehalem", "Nehalem", "Modern Intel", "Intel Core 1st Gen (SSE4.2, POPCNT)"),
        RedBoxCpuModelSpec("Westmere", "Westmere", "Modern Intel", "Intel Core 32nm (AES-NI)"),
        RedBoxCpuModelSpec("SandyBridge", "SandyBridge", "Modern Intel", "Intel Core 2nd Gen (AVX)"),
        RedBoxCpuModelSpec("IvyBridge", "IvyBridge", "Modern Intel", "Intel Core 3rd Gen (F16C, RDRAND)"),
        RedBoxCpuModelSpec("Haswell", "Haswell", "Modern Intel", "Intel Core 4th Gen (AVX2, FMA, BMI2)"),
        RedBoxCpuModelSpec("Broadwell", "Broadwell", "Modern Intel", "Intel Core 5th Gen (ADX, RDSEED)"),
        RedBoxCpuModelSpec("Skylake-Client", "Skylake", "High-End Intel", "Intel Core 6th Gen Desktop (Win 10/11)"),
        RedBoxCpuModelSpec("Skylake-Server", "Skylake-Srv", "High-End Intel", "Intel Xeon Scalable 1st Gen"),
        RedBoxCpuModelSpec("Cascadelake-Server", "Cascadelake", "High-End Intel", "Intel Xeon Scalable 2nd Gen"),
        RedBoxCpuModelSpec("Icelake-Server", "Icelake", "High-End Intel", "Intel Xeon Scalable 3rd Gen"),
        RedBoxCpuModelSpec("SapphireRapids", "SapphireRapids", "High-End Intel", "Intel Xeon Scalable 4th Gen"),
        RedBoxCpuModelSpec("EPYC", "AMD EPYC", "AMD Zen", "AMD EPYC 1st Gen (Zen 1)"),
        RedBoxCpuModelSpec("EPYC-Rome", "EPYC Rome", "AMD Zen", "AMD EPYC 2nd Gen (Zen 2)"),
        RedBoxCpuModelSpec("EPYC-Milan", "EPYC Milan", "AMD Zen", "AMD EPYC 3rd Gen (Zen 3)"),
        RedBoxCpuModelSpec("EPYC-Genoa", "EPYC Genoa", "AMD Zen", "AMD EPYC 4th Gen (Zen 4)"),
        RedBoxCpuModelSpec("qemu64", "qemu64", "Generic", "QEMU standard 64-bit virtual CPU"),
        RedBoxCpuModelSpec("max", "max", "Generic", "All TCG-supported x86_64 instructions")
    )

    val supportedIds: Set<String> = models.map { it.id }.toSet()

    fun isSupported(modelId: String): Boolean = modelId in supportedIds

    fun labelFor(modelId: String): String =
        models.firstOrNull { it.id == modelId }?.label ?: modelId

    fun recommendedTcgCacheMb(cores: Int, requestedCacheMb: Int): Int {
        val validRequested = when (requestedCacheMb) {
            128, 256, 512, 1024, 2048 -> requestedCacheMb
            else -> 256
        }
        return when {
            cores >= 8 && validRequested < 512 -> 512
            cores >= 6 && validRequested < 512 -> 512
            else -> validRequested
        }
    }
}
