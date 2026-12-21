package com.rimvydop.redboxpcemulator.download

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxCardBg
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxCardBorder
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxCrimson
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxCyan
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxDivider
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxIsDark
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxStatusOnline
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxSurface
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxSurfaceElevated
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxTextMuted
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxTextPrimary
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxTextSecondary
import java.io.File

/**
 * RedBox v2.0 Turbo Download Manager Dialog.
 *
 * Manages active, paused, failed, and completed downloads across Marketplace and
 * custom URLs with multi-connection speed tuning, Pause/Resume/Retry, and quick
 * export to VM Shared Folder or Android Downloads.
 */
@Composable
fun RedBoxDownloadManagerDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        RedBoxDownloadManager.ensureInitialized(context)
    }

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Active/Queue, 1 = Completed/Files
    var showAddUrlForm by remember { mutableStateOf(false) }
    var customUrlInput by remember { mutableStateOf("") }
    var customNameInput by remember { mutableStateOf("") }
    var localRefreshTick by remember { mutableIntStateOf(0) }

    val allTasks = RedBoxDownloadManager.tasks.values.sortedByDescending { it.createdAtMs }
    val activeOrPausedTasks = allTasks.filter {
        it.state != DownloadState.COMPLETED && it.state != DownloadState.CANCELLED
    }
    val completedTasks = allTasks.filter { it.state == DownloadState.COMPLETED }

    val filesTick = RedBoxDownloadManager.filesVersion + localRefreshTick
    val localDownloadedFiles = remember(filesTick) {
        val dirs = listOf(
            RedBoxDownloadManager.marketplaceDownloadsDir(context),
            RedBoxDownloadManager.customDownloadsDir(context)
        )
        dirs.flatMap { dir ->
            dir.listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".chunks") && it.length() > 0L }
                .orEmpty()
        }.sortedByDescending { it.lastModified() }
    }

    val totalSpeed = RedBoxDownloadManager.totalSpeedBytesPerSec
    val activeCount = RedBoxDownloadManager.activeDownloadCount
    val turboThreads = RedBoxDownloadManager.turboConnections
    val playGreen = if (RedBoxIsDark) Color(0xFF00C875) else Color(0xFF01875F)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RedBoxSurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Filled.Download,
                    contentDescription = null,
                    tint = RedBoxCyan,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Download Manager",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp,
                        color = RedBoxTextPrimary
                    )
                    Text(
                        text = if (activeCount > 0) {
                            "$activeCount active · ${DownloadChunkPlanner.formatSpeed(totalSpeed)} · ${turboThreads}× Turbo"
                        } else {
                            "${localDownloadedFiles.size} files saved · ${turboThreads}× Turbo engine"
                        },
                        fontSize = 11.sp,
                        color = if (activeCount > 0) playGreen else RedBoxTextSecondary
                    )
                }
                IconButton(onClick = { showAddUrlForm = !showAddUrlForm }) {
                    Icon(
                        imageVector = Icons.Filled.AddLink,
                        contentDescription = "Add URL Download",
                        tint = RedBoxCyan
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Multi-connection Turbo Speed selector
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = RedBoxCardBg,
                    border = BorderStroke(1.dp, RedBoxCardBorder)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Bolt, null, tint = RedBoxCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "Turbo Multi-Connection Threads",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = RedBoxTextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${turboThreads}×",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = RedBoxCyan
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1 to "1× Safe", 2 to "2×", 4 to "4× Fast", 6 to "6× Max").forEach { (count, label) ->
                                FilterChip(
                                    selected = turboThreads == count,
                                    onClick = { RedBoxDownloadManager.setTurboConnectionsCount(context, count) },
                                    label = { Text(label, fontSize = 10.5.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Expandable Direct URL Downloader
                if (showAddUrlForm) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = RedBoxSurfaceElevated,
                        border = BorderStroke(1.dp, RedBoxCyan.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Fast Direct URL Download",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = RedBoxTextPrimary
                            )
                            OutlinedTextField(
                                value = customUrlInput,
                                onValueChange = { customUrlInput = it },
                                label = { Text("Direct HTTP/HTTPS link (.iso, .zip, .img…)", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = customNameInput,
                                onValueChange = { customNameInput = it },
                                label = { Text("Custom file name (optional)", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { showAddUrlForm = false }) {
                                    Text("Cancel")
                                }
                                Spacer(Modifier.width(6.dp))
                                Button(
                                    onClick = {
                                        val started = RedBoxDownloadManager.enqueueCustomUrl(
                                            context = context,
                                            rawUrl = customUrlInput,
                                            customFileName = customNameInput
                                        )
                                        if (started) {
                                            customUrlInput = ""
                                            customNameInput = ""
                                            showAddUrlForm = false
                                            selectedTab = 0
                                            Toast.makeText(context, "Turbo download started!", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(context, "Enter a valid http:// or https:// URL", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = playGreen)
                                ) {
                                    Text("Download Fast", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // Active vs Completed Tabs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        label = {
                            Text(
                                text = "Active & Queue (${activeOrPausedTasks.size})",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        label = {
                            Text(
                                text = "Files (${localDownloadedFiles.size})",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (selectedTab == 0) {
                    if (activeOrPausedTasks.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = RedBoxCardBg,
                            border = BorderStroke(1.dp, RedBoxCardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Filled.Download, null, tint = RedBoxTextMuted, modifier = Modifier.size(32.dp))
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "No active downloads",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp,
                                    color = RedBoxTextPrimary
                                )
                                Text(
                                    text = "Start a Marketplace download or tap the link icon above to download any ISO/file with ${turboThreads}× Turbo speed.",
                                    fontSize = 11.5.sp,
                                    color = RedBoxTextSecondary
                                )
                            }
                        }
                    } else {
                        activeOrPausedTasks.forEach { task ->
                            DownloadTaskCard(
                                task = task,
                                playGreen = playGreen,
                                onPause = { RedBoxDownloadManager.pauseDownload(task.id) },
                                onResume = { RedBoxDownloadManager.resumeDownload(context, task.id) },
                                onCancel = { RedBoxDownloadManager.cancelDownload(context, task.id) }
                            )
                        }
                    }
                } else {
                    if (localDownloadedFiles.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = RedBoxCardBg,
                            border = BorderStroke(1.dp, RedBoxCardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "No downloaded files yet",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp,
                                    color = RedBoxTextPrimary
                                )
                                Text(
                                    text = "Completed Marketplace and custom URL files appear here.",
                                    fontSize = 11.5.sp,
                                    color = RedBoxTextSecondary
                                )
                            }
                        }
                    } else {
                        localDownloadedFiles.forEach { file ->
                            CompletedFileCard(
                                file = file,
                                onCopyShared = {
                                    RedBoxDownloadManager.copyFileToVmSharedFolder(context, file) { _, msg ->
                                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                    }
                                },
                                onExportDownloads = {
                                    RedBoxDownloadManager.exportFileToDeviceDownloads(context, file) { ok, info ->
                                        Toast.makeText(
                                            context,
                                            if (ok) "Saved to $info" else info,
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                },
                                onDelete = {
                                    val matchingTask = completedTasks.firstOrNull { it.destinationPath == file.absolutePath }
                                    if (matchingTask != null) {
                                        RedBoxDownloadManager.removeEntry(context, matchingTask.id, deleteFile = true)
                                    } else {
                                        file.delete()
                                    }
                                    localRefreshTick++
                                    Toast.makeText(context, "Deleted ${file.name}", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun DownloadTaskCard(
    task: DownloadTaskEntry,
    playGreen: Color,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = RedBoxCardBg,
        border = BorderStroke(
            1.dp,
            when (task.state) {
                DownloadState.DOWNLOADING -> playGreen.copy(alpha = 0.5f)
                DownloadState.FAILED -> RedBoxCrimson.copy(alpha = 0.5f)
                else -> RedBoxCardBorder
            }
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when (task.state) {
                        DownloadState.FAILED -> Icons.Filled.ErrorOutline
                        DownloadState.COMPLETED -> Icons.Filled.CheckCircle
                        else -> Icons.Filled.Download
                    },
                    contentDescription = null,
                    tint = when (task.state) {
                        DownloadState.FAILED -> RedBoxCrimson
                        DownloadState.DOWNLOADING -> playGreen
                        else -> RedBoxCyan
                    },
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.title,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = RedBoxTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = task.formattedStatusLine(),
                        fontSize = 11.sp,
                        color = if (task.state == DownloadState.FAILED) RedBoxCrimson else RedBoxTextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (task.isRunning || task.state == DownloadState.PAUSED) {
                Spacer(Modifier.height(8.dp))
                if (task.progress >= 0f) {
                    LinearProgressIndicator(
                        progress = { task.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50)),
                        color = if (task.state == DownloadState.PAUSED) RedBoxCyan else playGreen,
                        trackColor = RedBoxDivider
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50)),
                        color = playGreen,
                        trackColor = RedBoxDivider
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (task.isRunning) {
                    OutlinedButton(
                        onClick = onPause,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Filled.Pause, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pause", fontSize = 11.5.sp)
                    }
                } else {
                    Button(
                        onClick = onResume,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = playGreen)
                    ) {
                        Icon(
                            if (task.state == DownloadState.FAILED) Icons.Filled.Refresh else Icons.Filled.PlayArrow,
                            null,
                            tint = Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (task.state == DownloadState.FAILED) "Retry" else "Resume",
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                OutlinedButton(
                    onClick = onCancel,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, RedBoxCrimson.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Filled.Close, null, tint = RedBoxCrimson, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Cancel", color = RedBoxCrimson, fontSize = 11.5.sp)
                }
            }
        }
    }
}

@Composable
private fun CompletedFileCard(
    file: File,
    onCopyShared: () -> Unit,
    onExportDownloads: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = RedBoxCardBg,
        border = BorderStroke(1.dp, RedBoxCardBorder)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CheckCircle, null, tint = RedBoxStatusOnline, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.name,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = RedBoxTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = DownloadChunkPlanner.formatSize(file.length()),
                        fontSize = 11.sp,
                        color = RedBoxTextSecondary
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = RedBoxCrimson, modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onCopyShared,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Filled.FolderShared, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Shared Folder", fontSize = 10.5.sp)
                }
                OutlinedButton(
                    onClick = onExportDownloads,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Filled.SaveAlt, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Save Downloads", fontSize = 10.5.sp)
                }
            }
        }
    }
}
