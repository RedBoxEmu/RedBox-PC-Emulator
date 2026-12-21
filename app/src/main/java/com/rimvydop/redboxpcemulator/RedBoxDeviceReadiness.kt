package com.rimvydop.redboxpcemulator

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rimvydop.redboxpcemulator.ui.theme.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class DeviceReadinessReport(
    val deviceModel: String,
    val androidVersion: String,
    val abi: String,
    val cpuCores: Int,
    val bigCores: Int,
    val maxCpuFreqMhz: Int,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val freeStorageGb: Double,
    val batteryTempC: Float,
    val thermalStatus: Int,
    val recommendedMaxRamMb: Int,
    val recommendedMaxCores: Int,
    val recommendedTcgCacheMb: Int,
    val rating: String,
    val advice: List<String>
) {
    val thermalLabel: String
        get() = when {
            thermalStatus >= 4 -> "Critical (Throttling)"
            thermalStatus == 3 -> "Severe (Auto-Paced)"
            thermalStatus == 2 -> "Moderate (Warm)"
            thermalStatus == 1 -> "Light"
            batteryTempC >= 43f -> "Warm"
            else -> "Cool & Optimal"
        }
}

object RedBoxDeviceReadiness {

    fun analyze(context: Context): DeviceReadinessReport {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val totalRamMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(1024L)
        val availRamMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(256L)

        val cpuCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val freqsKhz = (0 until cpuCount).map { idx ->
            runCatching {
                File("/sys/devices/system/cpu/cpu$idx/cpufreq/cpuinfo_max_freq")
                    .readText().trim().toIntOrNull() ?: 0
            }.getOrDefault(0)
        }
        val maxKhz = freqsKhz.maxOrNull() ?: 0
        val minPositiveKhz = freqsKhz.filter { it > 0 }.minOrNull() ?: maxKhz
        val bigCores = if (maxKhz > minPositiveKhz && maxKhz > 0) {
            val threshold = (maxKhz * 0.80).toInt()
            freqsKhz.count { it >= threshold }.coerceAtLeast(1)
        } else {
            (cpuCount / 2).coerceAtLeast(1)
        }

        val freeStorageGb = runCatching {
            val stat = StatFs(context.filesDir.absolutePath)
            stat.availableBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        }.getOrDefault(0.0)

        val batteryTempC = runCatching {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val tenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
            if (tenths > 0) tenths / 10f else 0f
        }.getOrDefault(0f)

        val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.currentThermalStatus ?: 0
            }.getOrDefault(0)
        } else 0

        return computeRecommendation(
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a",
            cpuCores = cpuCount,
            bigCores = bigCores,
            maxCpuFreqMhz = maxKhz / 1000,
            totalRamMb = totalRamMb,
            availableRamMb = availRamMb,
            freeStorageGb = freeStorageGb,
            batteryTempC = batteryTempC,
            thermalStatus = thermalStatus
        )
    }

    /**
     * Pure deterministic recommendation engine (unit-testable without Android Context).
     */
    fun computeRecommendation(
        deviceModel: String = "Android Device",
        androidVersion: String = "Android",
        abi: String = "arm64-v8a",
        cpuCores: Int,
        bigCores: Int,
        maxCpuFreqMhz: Int,
        totalRamMb: Long,
        availableRamMb: Long,
        freeStorageGb: Double,
        batteryTempC: Float,
        thermalStatus: Int
    ): DeviceReadinessReport {
        val safeCores = cpuCores.coerceAtLeast(1)
        val safeBig = bigCores.coerceIn(1, safeCores)

        // Safe guest RAM ceiling aligned with v2.0.0 RedBoxMemoryGuard (full 4 GB on 6-8 GB hosts)
        val safeBudget = RedBoxMemoryGuard.computeSafeBudget(
            requestedRamMb = 8192,
            requestedTcgCacheMb = 256,
            hostTotalRamMb = totalRamMb.toInt(),
            hostAvailRamMb = availableRamMb.toInt()
        )
        val rawRecommendedRam = safeBudget.effectiveRamMb
        val recommendedMaxRamMb = when {
            rawRecommendedRam >= 8192 -> 8192
            rawRecommendedRam >= 6144 -> 6144
            rawRecommendedRam >= 4096 -> 4096
            rawRecommendedRam >= 3072 -> 3072
            rawRecommendedRam >= 2048 -> 2048
            rawRecommendedRam >= 1536 -> 1536
            rawRecommendedRam >= 1024 -> 1024
            else -> 512
        }

        val recommendedMaxCores = when {
            safeCores >= 8 && safeBig >= 4 -> 4
            safeCores >= 6 -> 4
            safeCores >= 4 -> 2
            else -> 1
        }

        val recommendedTcgCacheMb = when {
            totalRamMb >= 10500 -> 512
            totalRamMb >= 6144 -> 256
            totalRamMb >= 4096 -> 256
            else -> 128
        }

        val rating = when {
            totalRamMb >= 10000 && safeCores >= 8 && maxCpuFreqMhz >= 2600 -> "Flagship Ready"
            totalRamMb >= 7500 && safeCores >= 6 -> "Great"
            totalRamMb >= 5000 && safeCores >= 4 -> "Balanced"
            else -> "Lightweight"
        }

        val advice = buildList {
            add("Safe VM RAM ceiling: up to ${recommendedMaxRamMb} MB (prevents Android LMK kills).")
            add("Best vCPU count: $recommendedMaxCores core${if (recommendedMaxCores == 1) "" else "s"} with ${recommendedTcgCacheMb} MB TCG Cache.")
            if (freeStorageGb in 0.01..4.0) {
                add("Low free storage (${String.format(Locale.US, "%.1f", freeStorageGb)} GB) — use Marketplace Storage Cleaner or lightweight Linux LiveCDs.")
            } else if (freeStorageGb >= 15.0) {
                add("Plenty of storage (${String.format(Locale.US, "%.1f", freeStorageGb)} GB free) for Windows & Linux QCOW2 disks.")
            }
            if (thermalStatus >= 2 || batteryTempC >= 41f) {
                add("Device is currently warm (${String.format(Locale.US, "%.1f°C", batteryTempC)}) — RGE v2.2 will auto-pace FPS to prevent throttling.")
            } else {
                add("Thermal headroom is cool — RGE v2.2 Adaptive Idle-Throttle is ready for smooth sessions.")
            }
        }

        return DeviceReadinessReport(
            deviceModel = deviceModel,
            androidVersion = androidVersion,
            abi = abi,
            cpuCores = safeCores,
            bigCores = safeBig,
            maxCpuFreqMhz = maxCpuFreqMhz,
            totalRamMb = totalRamMb,
            availableRamMb = availableRamMb,
            freeStorageGb = freeStorageGb,
            batteryTempC = batteryTempC,
            thermalStatus = thermalStatus,
            recommendedMaxRamMb = recommendedMaxRamMb,
            recommendedMaxCores = recommendedMaxCores,
            recommendedTcgCacheMb = recommendedTcgCacheMb,
            rating = rating,
            advice = advice
        )
    }
}

@Composable
fun RedBoxDeviceReadinessDialog(
    report: DeviceReadinessReport,
    onDismiss: () -> Unit
) {
    val badgeColor = when (report.rating) {
        "Flagship Ready" -> Color(0xFF00C875)
        "Great" -> RedBoxCyan
        "Balanced" -> RedBoxAmber
        else -> RedBoxCrimson
    }
    val ramUsageFraction = if (report.totalRamMb > 0L) {
        ((report.totalRamMb - report.availableRamMb).toFloat() / report.totalRamMb.toFloat()).coerceIn(0f, 1f)
    } else 0f

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RedBoxSurface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Memory, contentDescription = null, tint = badgeColor)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("Device Readiness Lab", fontWeight = FontWeight.Bold, color = RedBoxTextPrimary, fontSize = 17.sp)
                    Text(report.deviceModel, fontSize = 11.sp, color = RedBoxTextSecondary)
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = report.rating.uppercase(Locale.US),
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = badgeColor
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ReadinessSpecRow("OS / ABI", "${report.androidVersion} • ${report.abi}")
                ReadinessSpecRow(
                    "CPU Topology",
                    "${report.cpuCores} cores (${report.bigCores} high-perf)" +
                        if (report.maxCpuFreqMhz > 0) " • ${report.maxCpuFreqMhz} MHz" else ""
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ReadinessSpecRow(
                        "System Memory",
                        "${report.availableRamMb} MB free / ${report.totalRamMb} MB total"
                    )
                    LinearProgressIndicator(
                        progress = { ramUsageFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50)),
                        color = badgeColor,
                        trackColor = RedBoxDivider
                    )
                }
                ReadinessSpecRow("Free Storage", String.format(Locale.US, "%.1f GB available", report.freeStorageGb))
                ReadinessSpecRow(
                    "Battery / Thermal",
                    if (report.batteryTempC > 0f) {
                        String.format(Locale.US, "%.1f°C • %s", report.batteryTempC, report.thermalLabel)
                    } else {
                        report.thermalLabel
                    }
                )

                HorizontalDivider(color = RedBoxCardBorder)

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = RedBoxSurfaceElevated,
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Recommended VM Envelope",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = badgeColor
                        )
                        report.advice.forEach { tip ->
                            Text(
                                text = "• $tip",
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                color = RedBoxTextPrimary
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = RedBoxCyan, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun ReadinessSpecRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 11.sp, color = RedBoxTextSecondary, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(8.dp))
        Text(value, fontSize = 11.sp, color = RedBoxTextPrimary, fontWeight = FontWeight.Bold)
    }
}

// ============================================================================
// FULL REDBOX BACKUP & RESTORE CODEC (.redbox-backup.json) — v1.5.0
// Exports all VMs, profile, theme, toolbar layout & AI provider ID.
// Deliberately NEVER exports secret cloud API keys!
// ============================================================================

data class RedBoxFullBackupData(
    val formatVersion: String = "1.5.0",
    val exportedAtEpochMs: Long = 0L,
    val profileName: String = "User",
    val darkTheme: Boolean = true,
    val themePackId: String = RedBoxThemePack.DEFAULT.id,
    val toolbarSerialized: String = "",
    val aiProviderId: String = RedBoxAiProvider.OFFLINE.id,
    val vms: List<VMModel> = emptyList()
)

object RedBoxFullBackupCodec {
    private const val BACKUP_TYPE = "redbox_full_backup"

    /**
     * Strips device-scoped Android SAF content:// URIs while keeping local paths and
     * all v1.5.0 hardware/notes/favorites/runtime metadata intact.
     */
    fun sanitizeVmForBackup(vm: VMModel): VMModel = vm.copy(
        diskImage = if (vm.diskImage.startsWith("content://")) "" else vm.diskImage,
        isoImage = if (vm.isoImage.startsWith("content://")) "" else vm.isoImage,
        driverIsoImage = if (vm.driverIsoImage.startsWith("content://")) "" else vm.driverIsoImage,
        sharedDiskImage = if (vm.sharedDiskImage.startsWith("content://")) "" else vm.sharedDiskImage,
        usbDriveImage = if (vm.usbDriveImage.startsWith("content://")) "" else vm.usbDriveImage,
        floppyImage = if (vm.floppyImage.startsWith("content://")) "" else vm.floppyImage
    )

    fun buildBackupJson(
        vms: List<VMModel>,
        profileName: String,
        darkTheme: Boolean,
        themePackId: String,
        toolbarSerialized: String,
        aiProviderId: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): String {
        val vmArray = JSONArray()
        vms.take(RedBoxSafeIo.MAX_BACKUP_VM_COUNT).forEach { vm ->
            vmArray.put(RedBoxVmJsonCodec.toExportJson(sanitizeVmForBackup(vm)))
        }
        val root = JSONObject().apply {
            put("type", BACKUP_TYPE)
            put("redboxVersion", "2.0.0")
            put("exportedAtEpochMs", nowEpochMs)
            put("profileName", profileName.take(64))
            put("darkTheme", darkTheme)
            put("themePackId", themePackId)
            put("toolbarLayout", toolbarSerialized.take(2048))
            put("aiProviderId", aiProviderId)
            put("vms", vmArray)
        }
        return root.toString(2)
    }

    fun parseBackupJson(raw: String): RedBoxFullBackupData? {
        if (raw.length > RedBoxSafeIo.MAX_FULL_BACKUP_JSON_BYTES) {
            return null
        }
        return try {
            val obj = JSONObject(raw)
            val vmsArr = obj.optJSONArray("vms") ?: return null
            val limit = minOf(vmsArr.length(), RedBoxSafeIo.MAX_BACKUP_VM_COUNT)
            val vms = buildList(limit) {
                for (i in 0 until limit) {
                    val item = vmsArr.optJSONObject(i) ?: continue
                    add(RedBoxVmJsonCodec.fromJson(item))
                }
            }
            RedBoxFullBackupData(
                formatVersion = obj.optString("redboxVersion", "1.5.1"),
                exportedAtEpochMs = obj.optLong("exportedAtEpochMs", 0L),
                profileName = obj.optString("profileName", "User").take(64).ifBlank { "User" },
                darkTheme = obj.optBoolean("darkTheme", true),
                themePackId = obj.optString("themePackId", RedBoxThemePack.DEFAULT.id),
                toolbarSerialized = obj.optString("toolbarLayout", "").take(2048),
                aiProviderId = obj.optString("aiProviderId", RedBoxAiProvider.OFFLINE.id),
                vms = vms
            )
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }
}
