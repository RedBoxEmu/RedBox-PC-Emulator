package com.rimvydop.redboxpcemulator

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.util.Log
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileDescriptor
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.atomic.AtomicInteger

data class VmSnapshotEntry(
    val id: String,
    val tag: String,
    val vmSize: String,
    val date: String,
    val vmClock: String
)

data class QmpCommandResult(
    val ok: Boolean,
    val output: String,
    val errorMessage: String? = null
)

/**
 * Pure-Kotlin QEMU Machine Protocol (QMP) command builder & HMP output parser (v2.0.0).
 * Fully JVM unit-testable with zero Android framework dependency.
 */
object RedBoxQmpProtocol {

    private val SAFE_SNAPSHOT_REGEX = Regex("""[^A-Za-z0-9_-]""")

    fun sanitizeSnapshotTag(raw: String): String {
        val cleaned = SAFE_SNAPSHOT_REGEX.replace(raw.trim().replace(' ', '_'), "")
            .take(32)
        return cleaned.ifBlank { "snap_${System.currentTimeMillis() % 100000}" }
    }

    fun buildCapabilitiesJson(): String = """{"execute":"qmp_capabilities"}"""

    fun buildSimpleCommandJson(command: String): String = """{"execute":"${escapeJson(command)}"}"""

    fun buildHmpCommandJson(commandLine: String): String =
        """{"execute":"human-monitor-command","arguments":{"command-line":"${escapeJson(commandLine)}"}}"""

    fun buildSaveSnapshotJson(tag: String): String =
        buildHmpCommandJson("savevm ${sanitizeSnapshotTag(tag)}")

    fun buildLoadSnapshotJson(tag: String): String =
        buildHmpCommandJson("loadvm ${sanitizeSnapshotTag(tag)}")

    fun buildDeleteSnapshotJson(tag: String): String =
        buildHmpCommandJson("delvm ${sanitizeSnapshotTag(tag)}")

    fun buildListSnapshotsJson(): String =
        buildHmpCommandJson("info snapshots")

    fun buildAddFdJson(fdsetId: Int): String =
        """{"execute":"add-fd","arguments":{"fdset-id":$fdsetId}}"""

    fun buildChangeMediumJson(deviceId: String, fdsetId: Int, format: String = "raw"): String =
        """{"execute":"blockdev-change-medium","arguments":{"id":"${escapeJson(deviceId)}","filename":"/dev/fdset/$fdsetId","format":"${escapeJson(format)}","read-only-mode":"retain"}}"""

    fun buildOpenTrayJson(deviceId: String): String =
        """{"execute":"blockdev-open-tray","arguments":{"id":"${escapeJson(deviceId)}","force":true}}"""

    fun buildRemoveMediumJson(deviceId: String): String =
        """{"execute":"blockdev-remove-medium","arguments":{"id":"${escapeJson(deviceId)}"}}"""

    /**
     * Parses QEMU `info snapshots` HMP table output into structured [VmSnapshotEntry] items.
     *
     * Example QEMU 11 output:
     *   List of snapshots present on all disks:
     *   ID        TAG               VM SIZE                DATE     VM CLOCK     ICOUNT
     *   --        clean_win10       412 MiB 2026-12-15 13:10:02 00:02:14.512
     */
    fun parseSnapshotsTable(hmpOutput: String): List<VmSnapshotEntry> {
        if (hmpOutput.isBlank()) return emptyList()
        val result = mutableListOf<VmSnapshotEntry>()
        val lines = hmpOutput.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        var inTable = false

        val rowRegex = Regex(
            """^(\S+)\s+(\S+)\s+([0-9.]+\s*(?:B|KiB|MiB|GiB|TiB|K|M|G|T)?)\s+(\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2})\s+(\S+)"""
        )

        for (line in lines) {
            if (line.startsWith("ID") && line.contains("TAG")) {
                inTable = true
                continue
            }
            if (!inTable) continue
            if (line.startsWith("List of") || line.startsWith("There is no")) continue

            val match = rowRegex.find(line)
            if (match != null) {
                result.add(
                    VmSnapshotEntry(
                        id = match.groupValues[1],
                        tag = match.groupValues[2],
                        vmSize = match.groupValues[3].trim(),
                        date = match.groupValues[4].trim(),
                        vmClock = match.groupValues[5].trim()
                    )
                )
            } else {
                // Fallback whitespace split for unusual QEMU snapshot rows
                val tokens = line.split(Regex("""\s+"""))
                if (tokens.size >= 5 && !tokens[1].equals("TAG", ignoreCase = true)) {
                    result.add(
                        VmSnapshotEntry(
                            id = tokens[0],
                            tag = tokens[1],
                            vmSize = tokens[2],
                            date = tokens[3],
                            vmClock = tokens.getOrElse(4) { "" }
                        )
                    )
                }
            }
        }
        return result
    }

    /**
     * Serializes snapshot list using dependency-free control-character delimiters
     * (safe across Android IPC bundles and JVM unit tests).
     */
    fun encodeSnapshotsForIpc(entries: List<VmSnapshotEntry>): String =
        entries.joinToString("\u001E") { e ->
            listOf(e.id, e.tag, e.vmSize, e.date, e.vmClock).joinToString("\u001F")
        }

    fun decodeSnapshotsFromIpc(raw: String?): List<VmSnapshotEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split("\u001E").mapNotNull { rec ->
            val parts = rec.split("\u001F")
            if (parts.size >= 5 && parts[1].isNotBlank()) {
                VmSnapshotEntry(parts[0], parts[1], parts[2], parts[3], parts[4])
            } else null
        }
    }

    private fun escapeJson(value: String): String = buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code >= 0x20) append(ch)
            }
        }
    }
}

/**
 * Thread-safe Android Unix-socket QMP client running inside :qemu (QemuService).
 * Connects lazily to `<filesDir>/redbox_qmp.sock` created by QEMU `-qmp unix:...,server=on,wait=off`.
 */
class RedBoxQmpClient(private val socketPath: String) {
    companion object {
        private const val TAG = "RedBoxQMP"
        private const val MAX_QMP_RESPONSE_CHARS = 256 * 1024
        private const val DEFAULT_TIMEOUT_MS = 15_000
        private const val SNAPSHOT_TIMEOUT_MS = 90_000
    }

    private val nextHotSwapFdsetId = AtomicInteger(20)
    private var socket: LocalSocket? = null
    private var reader: BufferedReader? = null
    private var writer: BufferedWriter? = null

    @Synchronized
    fun close() {
        try { reader?.close() } catch (_: Throwable) {}
        try { writer?.close() } catch (_: Throwable) {}
        try { socket?.close() } catch (_: Throwable) {}
        reader = null
        writer = null
        socket = null
    }

    @Synchronized
    private fun ensureConnected(timeoutMs: Int = DEFAULT_TIMEOUT_MS): Boolean {
        val current = socket
        if (current != null && current.isConnected && reader != null && writer != null) {
            try {
                current.soTimeout = timeoutMs
                return true
            } catch (_: Throwable) {
                close()
            }
        }

        val sockFile = File(socketPath)
        if (!sockFile.exists()) {
            Log.w(TAG, "QMP socket not created yet: $socketPath")
            return false
        }

        return try {
            val ls = LocalSocket()
            ls.connect(LocalSocketAddress(socketPath, LocalSocketAddress.Namespace.FILESYSTEM))
            ls.soTimeout = timeoutMs
            val r = BufferedReader(InputStreamReader(ls.inputStream, Charsets.UTF_8), 8192)
            val w = BufferedWriter(OutputStreamWriter(ls.outputStream, Charsets.UTF_8), 4096)

            // Read QEMU greeting banner: {"QMP": {"version": ..., "capabilities": [...]}}
            val greeting = readBoundedLine(r)
            if (greeting == null || !greeting.contains("\"QMP\"")) {
                Log.e(TAG, "Unexpected QMP greeting: $greeting")
                ls.close()
                return false
            }

            // Negotiate capabilities
            w.write(RedBoxQmpProtocol.buildCapabilitiesJson())
            w.write("\r\n")
            w.flush()

            val capReply = readCommandReply(r)
            if (capReply == null || capReply.has("error")) {
                Log.e(TAG, "QMP qmp_capabilities failed: $capReply")
                ls.close()
                return false
            }

            socket = ls
            reader = r
            writer = w
            Log.i(TAG, "Connected to QEMU QMP socket: $socketPath")
            true
        } catch (error: Throwable) {
            Log.e(TAG, "Could not connect to QMP socket $socketPath", error)
            close()
            false
        }
    }

    @Synchronized
    fun executeRawJson(
        commandJson: String,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
        fdToSend: FileDescriptor? = null
    ): QmpCommandResult {
        if (!ensureConnected(timeoutMs)) {
            return QmpCommandResult(false, "", "QEMU control socket is not ready yet")
        }

        return try {
            val ls = socket ?: return QmpCommandResult(false, "", "QMP socket closed")
            val w = writer ?: return QmpCommandResult(false, "", "QMP writer closed")
            val r = reader ?: return QmpCommandResult(false, "", "QMP reader closed")

            if (fdToSend != null) {
                ls.setFileDescriptorsForSend(arrayOf(fdToSend))
            }
            w.write(commandJson)
            w.write("\r\n")
            w.flush()
            if (fdToSend != null) {
                ls.setFileDescriptorsForSend(null)
            }

            val reply = readCommandReply(r)
                ?: run {
                    close()
                    return QmpCommandResult(false, "", "QEMU closed the QMP connection")
                }

            if (reply.has("error")) {
                val errObj = reply.optJSONObject("error")
                val desc = errObj?.optString("desc").orEmpty().ifBlank { reply.toString() }
                QmpCommandResult(false, "", desc)
            } else {
                val ret = reply.opt("return")
                val outText = when (ret) {
                    is String -> ret
                    is JSONObject -> if (ret.length() == 0) "OK" else ret.toString()
                    null -> "OK"
                    else -> ret.toString()
                }
                QmpCommandResult(true, outText)
            }
        } catch (error: Throwable) {
            Log.e(TAG, "QMP command failed: $commandJson", error)
            close()
            QmpCommandResult(false, "", error.message ?: error.javaClass.simpleName)
        }
    }

    fun pauseVm(): QmpCommandResult =
        executeRawJson(RedBoxQmpProtocol.buildSimpleCommandJson("stop"))

    fun resumeVm(): QmpCommandResult =
        executeRawJson(RedBoxQmpProtocol.buildSimpleCommandJson("cont"))

    fun acpiPowerdown(): QmpCommandResult =
        executeRawJson(RedBoxQmpProtocol.buildSimpleCommandJson("system_powerdown"))

    fun hardReset(): QmpCommandResult =
        executeRawJson(RedBoxQmpProtocol.buildSimpleCommandJson("system_reset"))

    fun runHmp(commandLine: String, longOperation: Boolean = false): QmpCommandResult {
        val trimmed = commandLine.trim()
        if (trimmed.isEmpty()) return QmpCommandResult(false, "", "Empty command")
        val timeout = if (longOperation) SNAPSHOT_TIMEOUT_MS else DEFAULT_TIMEOUT_MS
        val res = executeRawJson(RedBoxQmpProtocol.buildHmpCommandJson(trimmed), timeoutMs = timeout)
        if (!res.ok) return res
        val lower = res.output.lowercase()
        val looksLikeError = lower.startsWith("error:") ||
            lower.contains("does not support snapshots") ||
            lower.contains("no block device can accept snapshots") ||
            lower.contains("could not find snapshot") ||
            lower.contains("can't find snapshot")
        return if (looksLikeError) {
            QmpCommandResult(false, res.output.trim(), res.output.trim())
        } else {
            QmpCommandResult(true, res.output.trim())
        }
    }

    fun listSnapshots(): Pair<QmpCommandResult, List<VmSnapshotEntry>> {
        val res = runHmp("info snapshots")
        if (!res.ok) return Pair(res, emptyList())
        return Pair(res, RedBoxQmpProtocol.parseSnapshotsTable(res.output))
    }

    fun saveSnapshot(tag: String): QmpCommandResult {
        val safe = RedBoxQmpProtocol.sanitizeSnapshotTag(tag)
        return runHmp("savevm $safe", longOperation = true)
    }

    fun loadSnapshot(tag: String): QmpCommandResult {
        val safe = RedBoxQmpProtocol.sanitizeSnapshotTag(tag)
        return runHmp("loadvm $safe", longOperation = true)
    }

    fun deleteSnapshot(tag: String): QmpCommandResult {
        val safe = RedBoxQmpProtocol.sanitizeSnapshotTag(tag)
        return runHmp("delvm $safe", longOperation = true)
    }

    /**
     * Live hot-swaps a CD-ROM or Floppy medium inside a running VM by sending the Android SAF
     * FileDescriptor over Unix socket `SCM_RIGHTS` via QMP `add-fd` + `blockdev-change-medium`.
     */
    fun hotSwapMedium(deviceId: String, fd: FileDescriptor, format: String = "raw"): QmpCommandResult {
        val fdsetId = nextHotSwapFdsetId.getAndIncrement()
        val addRes = executeRawJson(
            commandJson = RedBoxQmpProtocol.buildAddFdJson(fdsetId),
            fdToSend = fd
        )
        if (!addRes.ok) {
            return QmpCommandResult(false, "", "Could not pass disc FD to QEMU: ${addRes.errorMessage}")
        }
        return executeRawJson(RedBoxQmpProtocol.buildChangeMediumJson(deviceId, fdsetId, format))
    }

    fun ejectMedium(deviceId: String): QmpCommandResult {
        val openRes = executeRawJson(RedBoxQmpProtocol.buildOpenTrayJson(deviceId))
        if (!openRes.ok) return openRes
        return executeRawJson(RedBoxQmpProtocol.buildRemoveMediumJson(deviceId))
    }

    private fun readCommandReply(r: BufferedReader): JSONObject? {
        for (attempt in 0 until 64) {
            val line = readBoundedLine(r) ?: return null
            if (line.isBlank()) continue
            val obj = try {
                JSONObject(line)
            } catch (_: Throwable) {
                continue
            }
            // Skip asynchronous QEMU QMP events (e.g. STOP, RESUME, RTC_CHANGE, NIC_RX_FILTER_CHANGED)
            if (obj.has("event") && !obj.has("return") && !obj.has("error")) {
                continue
            }
            return obj
        }
        return null
    }

    private fun readBoundedLine(r: BufferedReader): String? {
        val sb = StringBuilder(256)
        while (true) {
            val ch = r.read()
            if (ch == -1) return if (sb.isEmpty()) null else sb.toString()
            if (ch == '\n'.code) break
            if (ch != '\r'.code && sb.length < MAX_QMP_RESPONSE_CHARS) {
                sb.append(ch.toChar())
            }
        }
        return sb.toString()
    }
}
