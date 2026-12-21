package com.rimvydop.redboxpcemulator

/**
 * RedBox v2.0 Legacy 32-bit x86 Compatibility Policy.
 *
 * Ensures 32-bit guest operating systems (Windows XP x86, Windows 7 x86, Windows 98 SE,
 * ReactOS, FreeDOS) initialize display hardware, PCI MMIO, CPUID, and legacy USB HID
 * input cleanly while leaving 64-bit x86_64 guests (Windows XP x64, Windows 7/10/11 x64,
 * Linux x64) 100% untouched.
 */
data class LegacyX86LaunchConfig(
    val architecture: String,
    val effectiveRamMb: Int,
    val effectiveCpuModel: String,
    val effectiveUsbController: String,
    val effectiveVramMb: Int,
    val allowStdVgaEdidBar: Boolean,
    val pcMaxRamBelow4gMb: Int,
    val adjustments: List<String>
)

object RedBoxLegacyX86Policy {
    /** Safe 32-bit x86 RAM ceiling leaving a full 1 GB PCI MMIO hole (0xC0000000-0xFEC00000). */
    const val MAX_LEGACY_X86_RAM_MB: Int = 3072

    /** Clean 32-bit x86 CPU default (GenuineIntel Core Duo: PAE + SSE/SSE2/SSE3 + NX, no 64-bit lm). */
    const val DEFAULT_X86_CPU_MODEL: String = "coreduo"

    fun isLegacy32BitX86(architecture: String?): Boolean {
        return architecture?.trim().equals("x86", ignoreCase = true)
    }

    /**
     * Resolves safe QEMU hardware parameters for [architecture].
     *
     * - For 64-bit `"x86_64"` (including Windows XP x64, Windows 10/11 x64, Linux x64):
     *   returns requested parameters completely unchanged.
     * - For 32-bit `"x86"` (Windows XP x86, Windows 7 x86, Windows 98, ReactOS):
     *   1. Caps RAM at 3072 MB (`max-ram-below-4g=3072M`, 0 MB above 4G) so legacy 32-bit
     *      `pci.sys` / `vgasave.sys` BAR0 framebuffer mapping never collides with RAM while
     *      Windows 7 x86 keeps full 3.0 GB usable RAM.
     *   2. Maps `cpuModel == "Default"` to `"coreduo"` (32-bit x86 without 64-bit `lm`) instead
     *      of `qemu64` (AMD64 K8).
     *   3. On `pc` (i440FX) Legacy BIOS, routes `XHCI` -> `UHCI` so Windows XP x86 and Windows 7
     *      x86 have plug-and-play USB tablet/mouse cursor input at the Welcome screen.
     *   4. Uses classic single-BAR Standard VGA (`edid=off`) and caps legacy VGA/SVGA VRAM at
     *      <= 32 MB so XP x86 `vgasave.sys` linear framebuffer mapping always succeeds.
     */
    fun resolveLaunchConfig(
        architecture: String,
        requestedRamMb: Int,
        cpuModel: String,
        machineType: String,
        usbController: String,
        displayAdapter: String,
        vramMb: Int
    ): LegacyX86LaunchConfig {
        val normalizedArch = if (isLegacy32BitX86(architecture)) "x86" else "x86_64"
        val safeVram = if (vramMb == 16 || vramMb == 32 || vramMb == 64) vramMb else 32

        if (normalizedArch != "x86") {
            return LegacyX86LaunchConfig(
                architecture = "x86_64",
                effectiveRamMb = requestedRamMb,
                effectiveCpuModel = cpuModel,
                effectiveUsbController = usbController,
                effectiveVramMb = safeVram,
                allowStdVgaEdidBar = true,
                pcMaxRamBelow4gMb = 3584,
                adjustments = emptyList()
            )
        }

        val notes = mutableListOf<String>()

        val effectiveRam = if (requestedRamMb > MAX_LEGACY_X86_RAM_MB) {
            notes.add("32-bit x86 RAM clamped ${requestedRamMb}MB -> ${MAX_LEGACY_X86_RAM_MB}MB (1 GB PCI MMIO hole)")
            MAX_LEGACY_X86_RAM_MB
        } else {
            requestedRamMb
        }

        val effectiveCpu = if (cpuModel == "Default" || cpuModel.isBlank()) {
            notes.add("32-bit x86 Default CPU -> $DEFAULT_X86_CPU_MODEL (clean 32-bit x86 without 64-bit lm)")
            DEFAULT_X86_CPU_MODEL
        } else {
            cpuModel
        }

        val effectiveUsb = if (machineType == "pc" && usbController.equals("XHCI", ignoreCase = true)) {
            notes.add("32-bit x86 PC USB XHCI -> UHCI (native XP/Win7 x86 mouse/tablet support)")
            "UHCI"
        } else {
            usbController
        }

        val isLegacyVgaOrSvga = displayAdapter == "Standard VGA" ||
            displayAdapter == "VMware SVGA-II" ||
            displayAdapter == "Cirrus VGA"
        val effectiveVram = if (isLegacyVgaOrSvga && safeVram > 32) {
            notes.add("32-bit x86 $displayAdapter VRAM clamped ${safeVram}MB -> 32MB")
            32
        } else {
            safeVram
        }

        return LegacyX86LaunchConfig(
            architecture = "x86",
            effectiveRamMb = effectiveRam,
            effectiveCpuModel = effectiveCpu,
            effectiveUsbController = effectiveUsb,
            effectiveVramMb = effectiveVram,
            allowStdVgaEdidBar = false,
            pcMaxRamBelow4gMb = MAX_LEGACY_X86_RAM_MB,
            adjustments = notes
        )
    }
}
