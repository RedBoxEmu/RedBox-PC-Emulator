package com.rimvydop.redboxpcemulator.download

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import com.rimvydop.redboxpcemulator.MarketplaceItem
import com.rimvydop.redboxpcemulator.MarketplaceStorePrefs
import com.rimvydop.redboxpcemulator.RedBoxMarketplaceCatalog
import com.rimvydop.redboxpcemulator.RedBoxSupportLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt

enum class DownloadState {
    QUEUED,
    CONNECTING,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class DownloadTaskEntry(
    val id: String,
    val title: String,
    val url: String,
    val fileName: String,
    val destinationPath: String,
    val categoryLabel: String,
    val marketplaceItemId: String? = null,
    val isIso: Boolean = false,
    val state: DownloadState = DownloadState.QUEUED,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val activeConnections: Int = 1,
    val supportsResume: Boolean = false,
    val errorMessage: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val completedAtMs: Long = 0L
) {
    val isRunning: Boolean
        get() = state == DownloadState.QUEUED ||
            state == DownloadState.CONNECTING ||
            state == DownloadState.DOWNLOADING

    val progress: Float
        get() = when {
            state == DownloadState.COMPLETED -> 1f
            totalBytes > 0L -> (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> -1f
        }

    fun formattedStatusLine(): String {
        return when (state) {
            DownloadState.QUEUED -> "Queued…"
            DownloadState.CONNECTING -> "Probing fast mirrors…"
            DownloadState.DOWNLOADING -> {
                val pctPart = if (totalBytes > 0L) {
                    "${(progress * 100f).roundToInt()}% · ${DownloadChunkPlanner.formatSize(downloadedBytes)} / ${DownloadChunkPlanner.formatSize(totalBytes)}"
                } else {
                    DownloadChunkPlanner.formatSize(downloadedBytes)
                }
                val speedPart = if (speedBytesPerSec > 0L) " · ${DownloadChunkPlanner.formatSpeed(speedBytesPerSec)}" else ""
                val turboPart = if (activeConnections > 1) " · ${activeConnections}× Turbo" else ""
                val etaPart = if (etaSeconds in 1L..86400L) " · ${DownloadChunkPlanner.formatEta(etaSeconds)}" else ""
                "$pctPart$speedPart$turboPart$etaPart"
            }
            DownloadState.PAUSED -> {
                val pct = if (totalBytes > 0L) " (${(progress * 100f).roundToInt()}%)" else ""
                "Paused$pct · ${DownloadChunkPlanner.formatSize(downloadedBytes)}"
            }
            DownloadState.COMPLETED -> "Completed · ${DownloadChunkPlanner.formatSize(if (totalBytes > 0L) totalBytes else downloadedBytes)}"
            DownloadState.FAILED -> "Failed: ${errorMessage ?: "Network error"}"
            DownloadState.CANCELLED -> "Cancelled"
        }
    }
}

/**
 * Pure-Kotlin multi-connection chunk planner and formatting helper (unit-testable).
 */
object DownloadChunkPlanner {
    const val MIN_MULTI_CHUNK_BYTES: Long = 2L * 1024L * 1024L // 2 MB
    const val DEFAULT_CONNECTIONS: Int = 4
    const val MIN_CONNECTIONS: Int = 1
    const val MAX_CONNECTIONS: Int = 6
    const val IO_BUFFER_BYTES: Int = 256 * 1024 // 256 KB buffered reads for fast throughput

    fun clampConnections(requested: Int): Int = requested.coerceIn(MIN_CONNECTIONS, MAX_CONNECTIONS)

    /**
     * Splits [totalBytes] into contiguous, non-overlapping inclusive byte ranges
     * suitable for parallel HTTP Range requests (`bytes=first-last`).
     */
    fun planByteRanges(
        totalBytes: Long,
        desiredConnections: Int,
        supportsRanges: Boolean
    ): List<LongRange> {
        if (totalBytes <= 0L) return emptyList()
        val count = clampConnections(desiredConnections)
        if (!supportsRanges || count <= 1 || totalBytes < MIN_MULTI_CHUNK_BYTES) {
            return listOf(0L until totalBytes)
        }
        val chunkSize = totalBytes / count
        if (chunkSize <= 0L) return listOf(0L until totalBytes)

        val ranges = ArrayList<LongRange>(count)
        var start = 0L
        for (index in 0 until count) {
            val end = if (index == count - 1) totalBytes - 1L else (start + chunkSize - 1L)
            ranges.add(start..end)
            start = end + 1L
        }
        return ranges
    }

    fun formatSize(bytes: Long): String {
        if (bytes < 0L) return "Unknown"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 KB/s"
        val kb = 1024.0
        val mb = kb * 1024.0
        return when {
            bytesPerSec >= mb -> String.format(Locale.US, "%.1f MB/s", bytesPerSec / mb)
            bytesPerSec >= kb -> String.format(Locale.US, "%.0f KB/s", bytesPerSec / kb)
            else -> "$bytesPerSec B/s"
        }
    }

    fun formatEta(seconds: Long): String {
        if (seconds <= 0L) return "0s"
        val h = seconds / 3600L
        val m = (seconds % 3600L) / 60L
        val s = seconds % 60L
        return when {
            h > 0L -> String.format(Locale.US, "%dh %02dm", h, m)
            m > 0L -> String.format(Locale.US, "%dm %02ds", m, s)
            else -> "${s}s"
        }
    }

    fun deriveSafeFileNameFromUrl(url: String): String {
        val cleaned = url.trim().substringBefore('?').substringBefore('#')
        val candidate = cleaned.substringAfterLast('/', "").trim()
        val sanitized = candidate
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .replace("..", "_")
            .trim('_')
            .take(80)
        return if (sanitized.isNotBlank() && sanitized.contains('.')) {
            sanitized
        } else {
            "redbox_download_${abs(url.hashCode())}.bin"
        }
    }
}

private data class ProbeResult(
    val finalUrl: String,
    val totalBytes: Long,
    val supportsRanges: Boolean
)

/**
 * RedBox v2.0 Turbo Multi-Connection Download Manager.
 *
 * Key upgrades over legacy Marketplace downloads:
 * - Persists across Compose tab navigation (own SupervisorJob IO scope).
 * - Multi-connection parallel HTTP Range chunking (up to 6× connections, 256 KB buffers)
 *   for 2x–5x faster ISO, driver, and app downloads when servers support byte ranges.
 * - True Pause / Resume / Retry via per-chunk checkpoint metadata (`.part.chunks`).
 * - Live speed (MB/s), ETA, and custom direct URL download support.
 * - Cleanly exposes `hasActiveDownloads` so AdMob restrictions stay 100% enforced.
 */
object RedBoxDownloadManager {
    private const val TAG = "RedBoxDownloadMgr"
    private const val PREFS_NAME = "redbox_download_manager_prefs"
    private const val KEY_TURBO_THREADS = "turbo_connections"
    private const val KEY_HISTORY_JSON = "download_tasks_history_json"
    private const val MAX_PERSISTED_TASKS = 40

    private val mainHandler = Handler(Looper.getMainLooper())
    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val pauseRequestedIds = ConcurrentHashMap.newKeySet<String>()
    private val cancelRequestedIds = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var initialized = false

    val tasks = mutableStateMapOf<String, DownloadTaskEntry>()

    var turboConnections by mutableIntStateOf(DownloadChunkPlanner.DEFAULT_CONNECTIONS)
        private set

    var filesVersion by mutableIntStateOf(0)
        private set

    val activeDownloadCount: Int
        get() = tasks.values.count { it.isRunning }

    val hasActiveDownloads: Boolean
        get() = activeDownloadCount > 0

    val totalSpeedBytesPerSec: Long
        get() = tasks.values.filter { it.state == DownloadState.DOWNLOADING }.sumOf { it.speedBytesPerSec }

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            initialized = true
            val appCtx = context.applicationContext
            val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            turboConnections = DownloadChunkPlanner.clampConnections(
                prefs.getInt(KEY_TURBO_THREADS, DownloadChunkPlanner.DEFAULT_CONNECTIONS)
            )
            loadPersistedTasks(prefs)
        }
    }

    fun setTurboConnectionsCount(context: Context, count: Int) {
        val clamped = DownloadChunkPlanner.clampConnections(count)
        runOnMain { turboConnections = clamped }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_TURBO_THREADS, clamped)
            .apply()
    }

    fun marketplaceDownloadsDir(context: Context): File =
        File(context.applicationContext.filesDir, "marketplace_downloads").apply { mkdirs() }

    fun customDownloadsDir(context: Context): File =
        File(context.applicationContext.filesDir, "redbox_downloads").apply { mkdirs() }

    fun enqueueMarketplaceItem(context: Context, item: MarketplaceItem) {
        ensureInitialized(context)
        val appCtx = context.applicationContext
        val destFile = File(marketplaceDownloadsDir(appCtx), item.fileName)
        val entry = DownloadTaskEntry(
            id = item.id,
            title = item.name,
            url = item.downloadUrl,
            fileName = item.fileName,
            destinationPath = destFile.absolutePath,
            categoryLabel = item.category.title,
            marketplaceItemId = item.id,
            isIso = item.isIso,
            state = DownloadState.QUEUED,
            createdAtMs = System.currentTimeMillis()
        )
        startOrResumeTask(appCtx, entry)
    }

    fun enqueueCustomUrl(context: Context, rawUrl: String, customFileName: String? = null): Boolean {
        ensureInitialized(context)
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true) &&
            !trimmed.startsWith("http://", ignoreCase = true)
        ) {
            return false
        }
        val appCtx = context.applicationContext
        val fileName = customFileName?.trim()?.takeIf { it.isNotBlank() }
            ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
            ?.replace("..", "_")
            ?: DownloadChunkPlanner.deriveSafeFileNameFromUrl(trimmed)
        val destFile = File(customDownloadsDir(appCtx), fileName)
        val id = "url_${abs(trimmed.hashCode())}_${abs(fileName.hashCode())}"
        val entry = DownloadTaskEntry(
            id = id,
            title = fileName,
            url = trimmed,
            fileName = fileName,
            destinationPath = destFile.absolutePath,
            categoryLabel = "Custom URL",
            marketplaceItemId = null,
            isIso = fileName.endsWith(".iso", ignoreCase = true),
            state = DownloadState.QUEUED,
            createdAtMs = System.currentTimeMillis()
        )
        startOrResumeTask(appCtx, entry)
        return true
    }

    fun pauseDownload(id: String) {
        pauseRequestedIds.add(id)
        activeJobs[id]?.cancel()
    }

    fun resumeDownload(context: Context, id: String) {
        ensureInitialized(context)
        val existing = tasks[id] ?: return
        if (existing.isRunning) return
        startOrResumeTask(context.applicationContext, existing)
    }

    fun cancelDownload(context: Context, id: String) {
        ensureInitialized(context)
        cancelRequestedIds.add(id)
        pauseRequestedIds.remove(id)
        activeJobs[id]?.cancel()
        val existing = tasks[id]
        if (existing != null) {
            cleanupPartialFiles(File(existing.destinationPath))
            updateTask(
                context.applicationContext,
                existing.copy(
                    state = DownloadState.CANCELLED,
                    speedBytesPerSec = 0L,
                    etaSeconds = -1L,
                    downloadedBytes = 0L
                ),
                persist = true
            )
        }
    }

    fun removeEntry(context: Context, id: String, deleteFile: Boolean = false) {
        ensureInitialized(context)
        val existing = tasks[id]
        if (existing != null) {
            if (existing.isRunning) {
                cancelRequestedIds.add(id)
                activeJobs[id]?.cancel()
            }
            val dest = File(existing.destinationPath)
            cleanupPartialFiles(dest)
            if (deleteFile && dest.exists()) {
                dest.delete()
            }
            runOnMain {
                tasks.remove(id)
                filesVersion++
            }
            persistTasksAsync(context.applicationContext)
        }
    }

    fun clearCompletedHistory(context: Context) {
        ensureInitialized(context)
        runOnMain {
            val toRemove = tasks.values
                .filter { it.state == DownloadState.COMPLETED || it.state == DownloadState.CANCELLED || it.state == DownloadState.FAILED }
                .map { it.id }
            toRemove.forEach { tasks.remove(it) }
        }
        persistTasksAsync(context.applicationContext)
    }

    private fun startOrResumeTask(appContext: Context, initialEntry: DownloadTaskEntry) {
        val id = initialEntry.id
        if (activeJobs[id]?.isActive == true) return
        pauseRequestedIds.remove(id)
        cancelRequestedIds.remove(id)

        updateTask(
            appContext,
            initialEntry.copy(
                state = DownloadState.CONNECTING,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                errorMessage = null
            ),
            persist = true
        )

        val job = managerScope.launch {
            val destFile = File(initialEntry.destinationPath)
            destFile.parentFile?.mkdirs()
            val partFile = File(destFile.parentFile, "${destFile.name}.part")
            val metaFile = File(destFile.parentFile, "${destFile.name}.part.chunks")

            try {
                val probe = probeRemoteFile(initialEntry.url)
                if (!isActive) throw CancellationException()

                if (probe.totalBytes > 0L) {
                    val freeBytes = destFile.parentFile?.usableSpace ?: 0L
                    val existingPartLen = if (partFile.exists()) partFile.length() else 0L
                    val additionalNeeded = (probe.totalBytes - existingPartLen).coerceAtLeast(0L)
                    if (freeBytes in 1L until (additionalNeeded + 16L * 1024L * 1024L)) {
                        val needMb = (probe.totalBytes / (1024L * 1024L)) + 16L
                        throw IllegalStateException("Not enough free storage (need ~${needMb} MB)")
                    }
                }

                val desiredConns = turboConnections
                val plannedRanges = DownloadChunkPlanner.planByteRanges(
                    totalBytes = probe.totalBytes,
                    desiredConnections = desiredConns,
                    supportsRanges = probe.supportsRanges
                )

                val useMultiChunk = plannedRanges.size > 1 && probe.totalBytes > 0L
                if (useMultiChunk) {
                    val multiSucceeded = runMultiChunkDownload(
                        appContext = appContext,
                        taskId = id,
                        probe = probe,
                        ranges = plannedRanges,
                        partFile = partFile,
                        metaFile = metaFile
                    )
                    if (!multiSucceeded) {
                        // Graceful fallback to fast 256 KB single stream
                        runSingleStreamDownload(
                            appContext = appContext,
                            taskId = id,
                            probe = probe,
                            partFile = partFile,
                            metaFile = metaFile
                        )
                    }
                } else {
                    runSingleStreamDownload(
                        appContext = appContext,
                        taskId = id,
                        probe = probe,
                        partFile = partFile,
                        metaFile = metaFile
                    )
                }

                if (!isActive) throw CancellationException()

                if (destFile.exists()) destFile.delete()
                if (!partFile.renameTo(destFile)) {
                    partFile.copyTo(destFile, overwrite = true)
                    partFile.delete()
                }
                if (metaFile.exists()) metaFile.delete()

                val finalSize = destFile.length()
                initialEntry.marketplaceItemId?.let { mpId ->
                    MarketplaceStorePrefs.incrementDownloads(appContext, mpId)
                }
                val completed = (tasks[id] ?: initialEntry).copy(
                    state = DownloadState.COMPLETED,
                    downloadedBytes = finalSize,
                    totalBytes = finalSize,
                    speedBytesPerSec = 0L,
                    etaSeconds = 0L,
                    errorMessage = null,
                    completedAtMs = System.currentTimeMillis()
                )
                updateTask(appContext, completed, persist = true)
                runOnMain { filesVersion++ }
                RedBoxSupportLog.add("Download Manager completed '${initialEntry.title}' (${DownloadChunkPlanner.formatSize(finalSize)})")
                showToast(appContext, "Downloaded ${initialEntry.title}")
            } catch (_: CancellationException) {
                val isPause = pauseRequestedIds.remove(id)
                val isCancel = cancelRequestedIds.remove(id)
                if (isPause && !isCancel) {
                    val cur = tasks[id] ?: initialEntry
                    updateTask(
                        appContext,
                        cur.copy(
                            state = DownloadState.PAUSED,
                            speedBytesPerSec = 0L,
                            etaSeconds = -1L
                        ),
                        persist = true
                    )
                    showToast(appContext, "Paused ${initialEntry.title}")
                } else {
                    cleanupPartialFiles(destFile)
                    val cur = tasks[id] ?: initialEntry
                    updateTask(
                        appContext,
                        cur.copy(
                            state = DownloadState.CANCELLED,
                            speedBytesPerSec = 0L,
                            etaSeconds = -1L,
                            downloadedBytes = 0L
                        ),
                        persist = true
                    )
                }
            } catch (error: Throwable) {
                val cur = tasks[id] ?: initialEntry
                Log.w(TAG, "Download failed for '${initialEntry.title}': ${error.message}")
                RedBoxSupportLog.add("Download Manager failed for '${initialEntry.title}': ${error.message}")
                updateTask(
                    appContext,
                    cur.copy(
                        state = DownloadState.FAILED,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        errorMessage = error.message ?: "Check internet connection"
                    ),
                    persist = true
                )
                showToast(appContext, "Download failed: ${error.message ?: "check internet"}")
            } finally {
                activeJobs.remove(id)
            }
        }
        activeJobs[id] = job
    }

    private fun openResolvedConnection(
        initialUrl: String,
        method: String,
        rangeHeader: String? = null,
        connectTimeoutMs: Int = 18_000,
        readTimeoutMs: Int = 45_000
    ): Pair<String, HttpURLConnection> {
        var currentUrl = initialUrl
        var redirects = 0
        while (redirects < 10) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", RedBoxMarketplaceCatalog.resolveUserAgentForUrl(currentUrl))
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Connection", "keep-alive")
                if (!rangeHeader.isNullOrBlank()) {
                    setRequestProperty("Range", rangeHeader)
                }
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect missing target URL")
                }
                currentUrl = RedBoxMarketplaceCatalog.resolveSafeRedirectUrl(currentUrl, location)
                redirects++
            } else {
                return currentUrl to conn
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    private fun probeRemoteFile(url: String): ProbeResult {
        // First try HEAD probe (fast, zero body download)
        try {
            val (finalUrl, conn) = openResolvedConnection(url, "HEAD", connectTimeoutMs = 12_000, readTimeoutMs = 15_000)
            try {
                val code = conn.responseCode
                if (code in 200..299) {
                    val length = conn.contentLengthLong
                    val acceptRanges = conn.getHeaderField("Accept-Ranges").orEmpty()
                    val rangesOk = acceptRanges.contains("bytes", ignoreCase = true)
                    if (length > 0L) {
                        return ProbeResult(finalUrl, length, rangesOk)
                    }
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Throwable) {
        }

        // Fallback probe with `Range: bytes=0-0` (handles servers that reject HEAD with 403/405)
        try {
            val (finalUrl, conn) = openResolvedConnection(
                url,
                "GET",
                rangeHeader = "bytes=0-0",
                connectTimeoutMs = 15_000,
                readTimeoutMs = 15_000
            )
            try {
                val code = conn.responseCode
                if (code == 206) {
                    val contentRange = conn.getHeaderField("Content-Range").orEmpty()
                    val total = contentRange.substringAfter('/', "").trim().toLongOrNull() ?: -1L
                    return ProbeResult(finalUrl, total, total > 0L)
                } else if (code in 200..299) {
                    val length = conn.contentLengthLong
                    return ProbeResult(finalUrl, length, false)
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Throwable) {
        }

        return ProbeResult(url, -1L, false)
    }

    /**
     * Parallel multi-connection HTTP Range download with resume checkpoints.
     * Returns false if the remote host rejects parallel range requests so caller
     * can seamlessly fall back to fast single-stream mode.
     */
    private suspend fun runMultiChunkDownload(
        appContext: Context,
        taskId: String,
        probe: ProbeResult,
        ranges: List<LongRange>,
        partFile: File,
        metaFile: File
    ): Boolean = coroutineScope {
        val totalBytes = probe.totalBytes
        val savedOffsets = loadChunkCheckpoint(metaFile, totalBytes, ranges)
        val chunkCurrent = Array(ranges.size) { idx ->
            AtomicLong(savedOffsets?.getOrNull(idx) ?: ranges[idx].first)
        }

        // Prepare pre-sized target file if fresh or size changed
        if (!partFile.exists() || partFile.length() != totalBytes || savedOffsets == null) {
            RandomAccessFile(partFile, "rw").use { raf ->
                raf.setLength(totalBytes)
            }
            for (i in ranges.indices) {
                chunkCurrent[i].set(ranges[i].first)
            }
        }

        val initialDone = ranges.indices.sumOf { i ->
            (chunkCurrent[i].get() - ranges[i].first).coerceAtLeast(0L)
        }
        val totalDownloaded = AtomicLong(initialDone)

        val curEntry = tasks[taskId]
        if (curEntry != null) {
            updateTask(
                appContext,
                curEntry.copy(
                    state = DownloadState.DOWNLOADING,
                    downloadedBytes = initialDone,
                    totalBytes = totalBytes,
                    activeConnections = ranges.size,
                    supportsResume = true
                ),
                persist = false
            )
        }

        // Telemetry & checkpoint reporter coroutine
        val reporterJob = launch {
            var lastBytes = totalDownloaded.get()
            var lastTime = System.currentTimeMillis()
            var smoothedSpeed = 0.0
            var tickCount = 0
            while (isActive) {
                delay(200L)
                val now = System.currentTimeMillis()
                val done = totalDownloaded.get()
                val dtMs = (now - lastTime).coerceAtLeast(1L)
                val instSpeed = ((done - lastBytes).coerceAtLeast(0L) * 1000.0) / dtMs.toDouble()
                smoothedSpeed = if (smoothedSpeed <= 0.0) instSpeed else (smoothedSpeed * 0.65 + instSpeed * 0.35)
                lastBytes = done
                lastTime = now

                val speedLong = smoothedSpeed.toLong().coerceAtLeast(0L)
                val remaining = (totalBytes - done).coerceAtLeast(0L)
                val eta = if (speedLong > 0L) remaining / speedLong else -1L

                val latest = tasks[taskId]
                if (latest != null && latest.isRunning) {
                    updateTask(
                        appContext,
                        latest.copy(
                            state = DownloadState.DOWNLOADING,
                            downloadedBytes = done,
                            totalBytes = totalBytes,
                            speedBytesPerSec = speedLong,
                            etaSeconds = eta,
                            activeConnections = ranges.size,
                            supportsResume = true
                        ),
                        persist = false
                    )
                }
                tickCount++
                if (tickCount % 5 == 0) {
                    saveChunkCheckpoint(metaFile, totalBytes, ranges, chunkCurrent)
                }
            }
        }

        try {
            val workerResults = ranges.indices.map { idx ->
                async(Dispatchers.IO) {
                    val range = ranges[idx]
                    val cursor = chunkCurrent[idx]
                    var attempts = 0
                    while (cursor.get() <= range.last && isActive) {
                        val from = cursor.get()
                        val to = range.last
                        try {
                            val (_, conn) = openResolvedConnection(
                                probe.finalUrl,
                                "GET",
                                rangeHeader = "bytes=$from-$to"
                            )
                            try {
                                val code = conn.responseCode
                                if (code == 200 && from == 0L) {
                                    // Server ignored Range header; signal fallback
                                    return@async false
                                }
                                if (code != 206) {
                                    throw IllegalStateException("HTTP $code on range $from-$to")
                                }
                                conn.inputStream.use { input ->
                                    RandomAccessFile(partFile, "rw").use { raf ->
                                        raf.seek(from)
                                        val buf = ByteArray(DownloadChunkPlanner.IO_BUFFER_BYTES)
                                        var pos = from
                                        while (isActive && pos <= to) {
                                            val maxRead = minOf(buf.size.toLong(), (to - pos) + 1L).toInt()
                                            val read = input.read(buf, 0, maxRead)
                                            if (read == -1) break
                                            raf.write(buf, 0, read)
                                            pos += read
                                            cursor.set(pos)
                                            totalDownloaded.addAndGet(read.toLong())
                                        }
                                    }
                                }
                            } finally {
                                conn.disconnect()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            attempts++
                            if (attempts >= 3) {
                                // If server rate-limits parallel ranges (429/503) at start, fall back cleanly
                                if (initialDone == 0L && totalDownloaded.get() < 512 * 1024L) {
                                    return@async false
                                }
                                throw e
                            }
                            delay(600L * attempts)
                        }
                    }
                    true
                }
            }.awaitAll()

            saveChunkCheckpoint(metaFile, totalBytes, ranges, chunkCurrent)
            workerResults.all { it }
        } finally {
            reporterJob.cancel()
            saveChunkCheckpoint(metaFile, totalBytes, ranges, chunkCurrent)
        }
    }

    private suspend fun runSingleStreamDownload(
        appContext: Context,
        taskId: String,
        probe: ProbeResult,
        partFile: File,
        metaFile: File
    ) = withContext(Dispatchers.IO) {
        if (metaFile.exists()) metaFile.delete()

        val existingBytes = if (probe.supportsRanges && partFile.exists() && partFile.length() > 0L &&
            (probe.totalBytes <= 0L || partFile.length() < probe.totalBytes)
        ) {
            partFile.length()
        } else {
            0L
        }

        val rangeHdr = if (existingBytes > 0L) "bytes=$existingBytes-" else null
        val (_, conn) = openResolvedConnection(probe.finalUrl, "GET", rangeHeader = rangeHdr)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Server returned HTTP $code")
            }
            val appendMode = (code == 206 && existingBytes > 0L)
            val contentLen = conn.contentLengthLong
            val totalBytes = when {
                probe.totalBytes > 0L -> probe.totalBytes
                appendMode && contentLen > 0L -> existingBytes + contentLen
                contentLen > 0L -> contentLen
                else -> -1L
            }

            var downloaded = if (appendMode) existingBytes else 0L
            var lastUiMs = System.currentTimeMillis()
            var lastUiBytes = downloaded
            var smoothedSpeed = 0.0

            val initial = tasks[taskId]
            if (initial != null) {
                updateTask(
                    appContext,
                    initial.copy(
                        state = DownloadState.DOWNLOADING,
                        downloadedBytes = downloaded,
                        totalBytes = totalBytes,
                        activeConnections = 1,
                        supportsResume = probe.supportsRanges
                    ),
                    persist = false
                )
            }

            conn.inputStream.use { input ->
                FileOutputStream(partFile, appendMode).use { output ->
                    val buffer = ByteArray(DownloadChunkPlanner.IO_BUFFER_BYTES)
                    while (isActive) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        val dtMs = now - lastUiMs
                        if (dtMs >= 160L) {
                            val instSpeed = ((downloaded - lastUiBytes).coerceAtLeast(0L) * 1000.0) / dtMs.toDouble()
                            smoothedSpeed = if (smoothedSpeed <= 0.0) instSpeed else (smoothedSpeed * 0.65 + instSpeed * 0.35)
                            lastUiMs = now
                            lastUiBytes = downloaded
                            val speedLong = smoothedSpeed.toLong().coerceAtLeast(0L)
                            val eta = if (totalBytes > 0L && speedLong > 0L) {
                                ((totalBytes - downloaded).coerceAtLeast(0L)) / speedLong
                            } else -1L
                            val cur = tasks[taskId]
                            if (cur != null && cur.isRunning) {
                                updateTask(
                                    appContext,
                                    cur.copy(
                                        state = DownloadState.DOWNLOADING,
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        speedBytesPerSec = speedLong,
                                        etaSeconds = eta,
                                        activeConnections = 1,
                                        supportsResume = probe.supportsRanges
                                    ),
                                    persist = false
                                )
                            }
                        }
                    }
                    if (!isActive) throw CancellationException()
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun saveChunkCheckpoint(
        metaFile: File,
        totalBytes: Long,
        ranges: List<LongRange>,
        chunkCurrent: Array<AtomicLong>
    ) {
        try {
            val payload = buildString {
                append(totalBytes).append('\n')
                for (i in ranges.indices) {
                    append(ranges[i].first).append(':')
                        .append(ranges[i].last).append(':')
                        .append(chunkCurrent[i].get()).append('\n')
                }
            }
            metaFile.writeText(payload)
        } catch (_: Throwable) {
        }
    }

    private fun loadChunkCheckpoint(
        metaFile: File,
        expectedTotalBytes: Long,
        ranges: List<LongRange>
    ): List<Long>? {
        if (!metaFile.exists()) return null
        return try {
            val lines = metaFile.readLines().filter { it.isNotBlank() }
            if (lines.size != ranges.size + 1) return null
            if (lines[0].trim().toLongOrNull() != expectedTotalBytes) return null
            val offsets = ArrayList<Long>(ranges.size)
            for (i in ranges.indices) {
                val parts = lines[i + 1].split(':')
                if (parts.size != 3) return null
                val start = parts[0].toLongOrNull() ?: return null
                val end = parts[1].toLongOrNull() ?: return null
                val cur = parts[2].toLongOrNull() ?: return null
                if (start != ranges[i].first || end != ranges[i].last) return null
                if (cur < start || cur > end + 1L) return null
                offsets.add(cur)
            }
            offsets
        } catch (_: Throwable) {
            null
        }
    }

    private fun cleanupPartialFiles(destFile: File) {
        try {
            File(destFile.parentFile, "${destFile.name}.part").delete()
            File(destFile.parentFile, "${destFile.name}.part.chunks").delete()
        } catch (_: Throwable) {
        }
    }

    fun copyFileToVmSharedFolder(context: Context, file: File, onResult: (Boolean, String) -> Unit) {
        managerScope.launch {
            val ok = try {
                if (!file.exists()) false
                else {
                    val sharedDir = File(context.applicationContext.filesDir, "redbox_shared").apply { mkdirs() }
                    file.copyTo(File(sharedDir, file.name), overwrite = true)
                    true
                }
            } catch (_: Throwable) {
                false
            }
            runOnMain {
                onResult(ok, if (ok) "Copied ${file.name} to RedBox Shared Folder" else "Could not copy file")
            }
        }
    }

    fun exportFileToDeviceDownloads(context: Context, file: File, onResult: (Boolean, String) -> Unit) {
        managerScope.launch {
            val savedPath = try {
                if (!file.exists()) null
                else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val mime = if (file.name.endsWith(".iso", ignoreCase = true)) {
                        "application/x-iso9660-image"
                    } else {
                        "application/octet-stream"
                    }
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                        put(MediaStore.Downloads.MIME_TYPE, mime)
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/RedBox")
                    }
                    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: return@launch runOnMain { onResult(false, "Could not create Downloads entry") }
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        file.inputStream().use { inp -> inp.copyTo(out, DownloadChunkPlanner.IO_BUFFER_BYTES) }
                    }
                    "Downloads/RedBox/${file.name}"
                } else {
                    val outDir = File(
                        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                        "RedBox"
                    ).apply { mkdirs() }
                    val dest = File(outDir, file.name)
                    file.copyTo(dest, overwrite = true)
                    dest.absolutePath
                }
            } catch (_: Throwable) {
                null
            }
            runOnMain {
                onResult(savedPath != null, savedPath ?: "Export failed")
            }
        }
    }

    private fun updateTask(appContext: Context, entry: DownloadTaskEntry, persist: Boolean) {
        runOnMain {
            tasks[entry.id] = entry
        }
        if (persist) {
            persistTasksAsync(appContext)
        }
    }

    private fun persistTasksAsync(appContext: Context) {
        managerScope.launch {
            try {
                val snapshot = tasks.values
                    .sortedByDescending { it.createdAtMs }
                    .take(MAX_PERSISTED_TASKS)
                val arr = JSONArray()
                snapshot.forEach { t ->
                    val persistedState = if (t.isRunning) DownloadState.PAUSED else t.state
                    arr.put(
                        JSONObject().apply {
                            put("id", t.id)
                            put("title", t.title)
                            put("url", t.url)
                            put("fileName", t.fileName)
                            put("destinationPath", t.destinationPath)
                            put("categoryLabel", t.categoryLabel)
                            put("marketplaceItemId", t.marketplaceItemId ?: "")
                            put("isIso", t.isIso)
                            put("state", persistedState.name)
                            put("downloadedBytes", t.downloadedBytes)
                            put("totalBytes", t.totalBytes)
                            put("supportsResume", t.supportsResume)
                            put("errorMessage", t.errorMessage ?: "")
                            put("createdAtMs", t.createdAtMs)
                            put("completedAtMs", t.completedAtMs)
                        }
                    )
                }
                appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_HISTORY_JSON, arr.toString())
                    .apply()
            } catch (_: Throwable) {
            }
        }
    }

    private fun loadPersistedTasks(prefs: android.content.SharedPreferences) {
        val raw = prefs.getString(KEY_HISTORY_JSON, null) ?: return
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "").ifBlank { continue }
                val destPath = o.optString("destinationPath", "")
                val stateName = o.optString("state", DownloadState.PAUSED.name)
                val parsedState = runCatching { DownloadState.valueOf(stateName) }
                    .getOrDefault(DownloadState.PAUSED)
                // If completed file was deleted externally, skip stale entry
                if (parsedState == DownloadState.COMPLETED && !File(destPath).exists()) continue
                val safeState = if (parsedState == DownloadState.DOWNLOADING ||
                    parsedState == DownloadState.CONNECTING ||
                    parsedState == DownloadState.QUEUED
                ) {
                    DownloadState.PAUSED
                } else {
                    parsedState
                }
                tasks[id] = DownloadTaskEntry(
                    id = id,
                    title = o.optString("title", "Download"),
                    url = o.optString("url", ""),
                    fileName = o.optString("fileName", "file.bin"),
                    destinationPath = destPath,
                    categoryLabel = o.optString("categoryLabel", "Marketplace"),
                    marketplaceItemId = o.optString("marketplaceItemId", "").ifBlank { null },
                    isIso = o.optBoolean("isIso", false),
                    state = safeState,
                    downloadedBytes = o.optLong("downloadedBytes", 0L),
                    totalBytes = o.optLong("totalBytes", -1L),
                    supportsResume = o.optBoolean("supportsResume", false),
                    errorMessage = o.optString("errorMessage", "").ifBlank { null },
                    createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
                    completedAtMs = o.optLong("completedAtMs", 0L)
                )
            }
        } catch (_: Throwable) {
        }
    }

    private fun showToast(context: Context, text: String) {
        runOnMain {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
