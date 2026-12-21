package com.rimvydop.redboxpcemulator

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.SurfaceView
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class VmToolbarAction(
    val id: String,
    val defaultLabel: String,
    val description: String,
    val defaultEnabled: Boolean
) {
    // v2.0.0 Clean Default Toolbar (7 essential controls): Keys, HUD, Settings, Logs, Rec, Stop, Hide
    KEYS("keys", "Keys", "Open on-screen keyboard", true),
    HUD("hud", "HUD", "Toggle live RGE FPS & telemetry HUD", true),
    SETTINGS("settings", "Settings", "Touchpad speed, scaling & toolbar options", true),
    LOGS("logs", "Logs", "View live QEMU & RedBox diagnostic logs", true),
    RECORD("record", "Rec", "Record live VM screen to HD MP4 video", true),
    STOP("stop", "Stop", "Shutdown virtual machine", true),
    HIDE("hide", "Hide", "Collapse floating toolbar", true),

    // Additional power tools (toggleable anytime from Edit Bar)
    KEYS_BAR("keys_bar", "PC Keys", "Floating Ctrl+Alt+Del, Win, Alt+Tab, F-keys bar", false),
    MOUSE("mouse", "Mouse", "Toggle touchpad / touch input", false),
    TOUCH_MODE("touch_mode", "Touch", "Switch Direct Touch (Tablet) vs Trackpad", false),
    PAD("pad", "Pad", "Toggle on-screen touch gamepad", false),
    SCALING("scaling", "Aspect", "Display scaling (Fit / 4:3 / 16:9 / Fill)", false),
    CRT_FILTER("crt", "Shader", "RGE v3.0 GPU Shaders (CAS Sharp / Pixel / CRT)", false),
    PAUSE("pause", "Pause", "Live pause / resume running VM", false),
    SNAPSHOTS("snapshots", "Snaps", "Save, restore & delete live QCOW2 VM snapshots", false),
    CDROM("cdrom", "CD-ROM", "Live hot-swap or eject Primary & Driver ISOs", false),
    MONITOR("monitor", "Monitor", "Interactive QEMU Monitor (HMP) console", false),
    SCREENSHOT("screenshot", "Shot", "Capture VM screen screenshot (PNG)", false),
    PORTAL("portal", "Portal", "Host↔Guest Dropzone, Two-Way Clipboard & AirView Stream", false),
    PIP("pip", "PiP", "Float VM in Picture-in-Picture mini window", false),
    EXT_DISPLAY("ext_display", "Ext Disp", "HDMI / USB-C External Monitor Desktop Mode", false),
    POINTER_CAPTURE("ptr_capture", "Lock Mouse", "Capture physical USB/Bluetooth mouse (1:1)", false),
    FPS("fps", "FPS", "Live RGE/display refresh rate target", false),
    REFRESH("refresh", "Refresh", "Force display surface redraw", false),
    BACK("back", "RedBox", "Return to RedBox UI (keeps VM running)", false);

    companion object {
        fun fromId(id: String): VmToolbarAction? =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }
}

data class VmToolbarEntry(
    val action: VmToolbarAction,
    val enabled: Boolean
)

object VmToolbarConfigStore {
    private const val PREFS_NAME = "redbox_toolbar_prefs_v2"
    private const val KEY_LAYOUT = "toolbar_layout"

    fun defaultEntries(): List<VmToolbarEntry> =
        VmToolbarAction.entries.map { VmToolbarEntry(it, it.defaultEnabled) }

    fun serialize(entries: List<VmToolbarEntry>): String =
        entries.joinToString(",") { "${it.action.id}:${if (it.enabled) 1 else 0}" }

    fun deserialize(raw: String?): List<VmToolbarEntry> {
        if (raw.isNullOrBlank()) return defaultEntries()
        val parsed = mutableListOf<VmToolbarEntry>()
        val seen = mutableSetOf<VmToolbarAction>()

        raw.split(",").forEach { token ->
            val parts = token.trim().split(":")
            if (parts.isNotEmpty()) {
                val action = VmToolbarAction.fromId(parts[0])
                if (action != null && seen.add(action)) {
                    val enabled = parts.getOrNull(1)?.let { it == "1" || it.equals("true", ignoreCase = true) }
                        ?: action.defaultEnabled
                    parsed.add(VmToolbarEntry(action, enabled))
                }
            }
        }

        // Append any newly introduced actions so upgrades never lose new buttons
        VmToolbarAction.entries.forEach { action ->
            if (seen.add(action)) {
                parsed.add(VmToolbarEntry(action, action.defaultEnabled))
            }
        }

        return parsed
    }

    fun moveUp(entries: List<VmToolbarEntry>, index: Int): List<VmToolbarEntry> {
        if (index <= 0 || index >= entries.size) return entries
        val copy = entries.toMutableList()
        val item = copy.removeAt(index)
        copy.add(index - 1, item)
        return copy
    }

    fun moveDown(entries: List<VmToolbarEntry>, index: Int): List<VmToolbarEntry> {
        if (index < 0 || index >= entries.lastIndex) return entries
        val copy = entries.toMutableList()
        val item = copy.removeAt(index)
        copy.add(index + 1, item)
        return copy
    }

    fun toggle(entries: List<VmToolbarEntry>, action: VmToolbarAction, enabled: Boolean): List<VmToolbarEntry> =
        entries.map { if (it.action == action) it.copy(enabled = enabled) else it }

    fun load(context: Context): List<VmToolbarEntry> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return deserialize(prefs.getString(KEY_LAYOUT, null))
    }

    fun save(context: Context, entries: List<VmToolbarEntry>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_LAYOUT, serialize(entries)).apply()
    }
}

object VmScreenshotHelper {
    fun captureSurface(
        context: Context,
        surfaceView: SurfaceView?,
        vmName: String,
        onComplete: (Boolean, String) -> Unit
    ) {
        if (surfaceView == null || surfaceView.width <= 0 || surfaceView.height <= 0 || !surfaceView.holder.surface.isValid) {
            onComplete(false, "Display surface is not ready yet")
            return
        }

        val width = surfaceView.width
        val height = surfaceView.height
        val bitmap = try {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        } catch (t: Throwable) {
            onComplete(false, "Out of memory capturing screenshot")
            return
        }

        try {
            PixelCopy.request(
                surfaceView,
                bitmap,
                { copyResult ->
                    if (copyResult == PixelCopy.SUCCESS) {
                        Thread {
                            val saved = saveBitmapPng(context, bitmap, vmName)
                            bitmap.recycle()
                            Handler(Looper.getMainLooper()).post {
                                if (saved != null) {
                                    RedBoxSupportLog.add("Captured VM screenshot: $saved")
                                    onComplete(true, saved)
                                } else {
                                    onComplete(false, "Could not save screenshot file")
                                }
                            }
                        }.start()
                    } else {
                        bitmap.recycle()
                        onComplete(false, "PixelCopy failed (code $copyResult)")
                    }
                },
                Handler(Looper.getMainLooper())
            )
        } catch (error: Throwable) {
            bitmap.recycle()
            onComplete(false, error.message ?: "Screenshot capture failed")
        }
    }

    private fun saveBitmapPng(context: Context, bitmap: Bitmap, vmName: String): String? {
        val safeVm = vmName.replace(Regex("""[^A-Za-z0-9_-]"""), "_").take(24).ifBlank { "VM" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "RedBox_${safeVm}_$stamp.png"

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/RedBox Screenshots")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                } ?: return null
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "Pictures/RedBox Screenshots/$fileName"
            } else {
                val dir = File(
                    context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                    "RedBox Screenshots"
                ).apply { mkdirs() }
                val file = File(dir, fileName)
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                file.absolutePath
            }
        } catch (_: Throwable) {
            null
        }
    }
}

object VmLiveLogCollector {
    fun collect(): String {
        val supportReport = RedBoxSupportLog.buildReport()
        val liveQemuLines = try {
            val process = ProcessBuilder(
                "logcat",
                "-d",
                "-t",
                RedBoxSafeIo.MAX_LOGCAT_LINES.toString(),
                "-v",
                "time",
                "-s",
                "RedBoxQEMU:I",
                "RedBoxQemuService:I",
                "RedBoxQEMU-STDERR:E",
                "RedBoxRGE:I",
                "RedBoxDisplay:I",
                "RedBoxNativeLoader:I"
            ).redirectErrorStream(true).start()
            val output = process.inputStream.use { stream ->
                RedBoxSafeIo.readTailLogLinesBounded(
                    inputStream = stream,
                    maxBytes = RedBoxSafeIo.MAX_LOGCAT_BYTES,
                    maxLines = RedBoxSafeIo.MAX_LOGCAT_LINES
                )
            }
            process.waitFor()
            output
        } catch (_: OutOfMemoryError) {
            "(Live logcat omitted to protect memory)"
        } catch (error: Throwable) {
            "(Live logcat unavailable: ${error.message ?: "restricted"})"
        }

        val estimatedSize = supportReport.length + liveQemuLines.length + 128
        return buildString(estimatedSize) {
            appendLine("=== REDBOX SESSION EVENTS ===")
            appendLine(supportReport)
            appendLine()
            appendLine("=== LIVE QEMU / RGE / NETWORK LOGCAT ===")
            appendLine(liveQemuLines.ifBlank { "No recent QEMU logcat lines captured." })
        }
    }
}
