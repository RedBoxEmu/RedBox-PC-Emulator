package com.rimvydop.redboxpcemulator

/**
 * Verified QEMU 11.1.1 x86/x86_64 emulated CPU models supported by RedBox v1.3.0
 * starting from Intel Atom N270 and above.
 */
data class RedBoxCpuModelSpec(
    val id: String,
    val label: String,
    val tier: String,
    val summary: String
)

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
