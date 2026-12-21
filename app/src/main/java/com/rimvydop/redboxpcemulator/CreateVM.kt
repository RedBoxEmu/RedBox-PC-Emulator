package com.rimvydop.redboxpcemulator

import android.content.Intent
import android.provider.OpenableColumns
import android.system.Os
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Slider
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import com.rimvydop.redboxpcemulator.ui.theme.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.PaddingValues
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateVMScreen(
    onBack: () -> Unit,
    onVMCreated: (VMModel) -> Unit
) {
    var vmName by remember { mutableStateOf("") }
    var architecture by remember { mutableStateOf("x86_64") }
    var ram by remember { mutableStateOf("4096 MB") }
    var cpuCores by remember { mutableStateOf("4 cores") }

    // Performance tuning
    var performancePreset by remember { mutableStateOf("Balanced") }
    var cpuModel by remember { mutableStateOf("Default") }
    var cpuFlags by remember { mutableStateOf("") }
    var tcgCache by remember { mutableStateOf("256 MB") }
    var multiThreadedTcg by remember { mutableStateOf(true) }
    var machineType by remember { mutableStateOf("pc") }
    var diskInterface by remember { mutableStateOf("AHCI") }
    var displayAdapter by remember { mutableStateOf("Standard VGA") }
    var threeDAcceleration by remember { mutableStateOf(false) }
    var graphicsEngine by remember { mutableStateOf("RGE") }

    // v1.5.0 Hardware & Optimization options
    var displayResolution by remember { mutableStateOf("Auto") }
    var vramMb by remember { mutableStateOf(32) }
    var diskCacheMode by remember { mutableStateOf("Writeback") }
    var bootMenu by remember { mutableStateOf(false) }
    var virtioBalloon by remember { mutableStateOf(false) }
    var usbDriveImage by remember { mutableStateOf("") }
    var usbDriveImageName by remember { mutableStateOf("") }

    // v2.0.0 Core Engine options
    var floppyImage by remember { mutableStateOf("") }
    var floppyImageName by remember { mutableStateOf("") }
    var sandboxMode by remember { mutableStateOf(false) }
    var sharedFolderMode by remember { mutableStateOf("VVFAT") }
    var enableKvm by remember { mutableStateOf(false) }

    // RedBox blank disk creator (Native QCOW2 v3 + Raw).
    var showCreateDiskDialog by remember { mutableStateOf(false) }
    var showCpuOptions by remember { mutableStateOf(false) }
    var showRamOptions by remember { mutableStateOf(false) }
    var showMachineOptions by remember { mutableStateOf(false) }
    var newDiskFormat by remember { mutableStateOf(RedBoxDiskFormat.QCOW2) }
    var newDiskName by remember { mutableStateOf("RedBoxDisk.qcow2") }
    var newDiskSizeGb by remember { mutableStateOf(32) }

    // Network
    var networkEnabled by remember { mutableStateOf(true) }
    var networkAdapter by remember { mutableStateOf("Realtek RTL8139") }
    var networkMode by remember { mutableStateOf("User (NAT)") }
    var qemuParams by remember { mutableStateOf("") }
    var biosDate by remember { mutableStateOf("Default") }
    var soundCard by remember { mutableStateOf("Intel HDA") }
    var audioBackend by remember { mutableStateOf("Default") }
    var bootPriority by remember { mutableStateOf("Hard Disk First") }
    var firmwareMode by remember { mutableStateOf("Legacy BIOS") }
    var highPriority by remember { mutableStateOf(true) }

    // v1.4.2 Performance & Control options (safe crash-free defaults)
    var usbController by remember { mutableStateOf("XHCI") }
    var pointerMode by remember { mutableStateOf("Tablet") }
    var disableHpet by remember { mutableStateOf(false) }
    var virtioIoThread by remember { mutableStateOf(false) }
    var bigCorePinning by remember { mutableStateOf(true) }
    var portForwards by remember { mutableStateOf("") }

    var diskImage by remember { mutableStateOf("") }
    var diskImageName by remember { mutableStateOf("") }
    var isoImage by remember { mutableStateOf("") }
    var isoImageName by remember { mutableStateOf("") }
    var driverIsoImage by remember { mutableStateOf("") }
    var driverIsoImageName by remember { mutableStateOf("") }
    var sharedDiskImage by remember { mutableStateOf("") }
    var sharedDiskImageName by remember { mutableStateOf("") }
    var sharedFolderEnabled by remember { mutableStateOf(false) }
    var sharedFolderLastFileName by remember { mutableStateOf("") }

    var architectureMenu by remember { mutableStateOf(false) }
    var ramMenu by remember { mutableStateOf(false) }
    var cpuMenu by remember { mutableStateOf(false) }
    var performancePresetMenu by remember { mutableStateOf(false) }
    var cpuModelMenu by remember { mutableStateOf(false) }
    var tcgCacheMenu by remember { mutableStateOf(false) }
    var machineTypeMenu by remember { mutableStateOf(false) }
    var diskInterfaceMenu by remember { mutableStateOf(false) }
    var displayAdapterMenu by remember { mutableStateOf(false) }
    var graphicsEngineMenu by remember { mutableStateOf(false) }
    var networkAdapterMenu by remember { mutableStateOf(false) }
    var networkModeMenu by remember { mutableStateOf(false) }

    val context = androidx.compose.ui.platform.LocalContext.current
    val ioScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    var createStep by remember { mutableStateOf(0) }
    var selectedOs by remember { mutableStateOf("Windows") }
    var storageBusyMessage by remember { mutableStateOf<String?>(null) }

    fun persistSafUriReadWrite(uri: android.net.Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
        } catch (_: Exception) {
        }
    }

    fun persistSafUriReadOnly(uri: android.net.Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {
        }
    }

    val createDiskLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            val chosenFormat = newDiskFormat
            val finalName = RedBoxDiskStudio.normalizeDiskFileName(newDiskName, chosenFormat)
            val requestedSizeGb = newDiskSizeGb

            storageBusyMessage = "Creating $finalName ($requestedSizeGb GB ${chosenFormat.id.uppercase()})..."
            ioScope.launch {
                val errorMsg = withContext(Dispatchers.IO) {
                    try {
                        RedBoxDiskStudio.createBlankDiskAtUri(
                            context = context,
                            uri = uri,
                            sizeGb = requestedSizeGb,
                            format = chosenFormat
                        )
                        persistSafUriReadWrite(uri)
                        null
                    } catch (error: Throwable) {
                        error.message ?: error.javaClass.simpleName
                    }
                }
                storageBusyMessage = null
                if (errorMsg == null) {
                    diskImage = uri.toString()
                    diskImageName = finalName
                    val formatNote = if (chosenFormat == RedBoxDiskFormat.QCOW2) {
                        "QCOW2 v3 · ~256 KB on disk · Snapshots Ready"
                    } else {
                        "Sparse Raw"
                    }
                    Toast.makeText(
                        context,
                        "Created $finalName ($requestedSizeGb GB $formatNote)",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    Toast.makeText(
                        context,
                        "Could not create disk: $errorMsg",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    val diskPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            diskImage = uri.toString()
            storageBusyMessage = "Reading disk file details..."
            ioScope.launch {
                val resolvedName = withContext(Dispatchers.IO) {
                    persistSafUriReadWrite(uri)
                    RedBoxSafeIo.queryDocumentMeta(context, uri, fallbackName = "Selected disk").displayName
                }
                diskImageName = resolvedName
                storageBusyMessage = null
            }
        }
    }

    val isoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            isoImage = uri.toString()
            storageBusyMessage = "Reading ISO file details..."
            ioScope.launch {
                val resolvedName = withContext(Dispatchers.IO) {
                    persistSafUriReadOnly(uri)
                    RedBoxSafeIo.queryDocumentMeta(context, uri, fallbackName = "Selected ISO").displayName
                }
                isoImageName = resolvedName
                storageBusyMessage = null
            }
        }
    }

    val driverIsoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            driverIsoImage = uri.toString()
            storageBusyMessage = "Reading driver ISO details..."
            ioScope.launch {
                val resolvedName = withContext(Dispatchers.IO) {
                    persistSafUriReadOnly(uri)
                    RedBoxSafeIo.queryDocumentMeta(context, uri, fallbackName = "Driver ISO").displayName
                }
                driverIsoImageName = resolvedName
                storageBusyMessage = null
            }
        }
    }

    val sharedDiskPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            sharedDiskImage = uri.toString()
            storageBusyMessage = "Reading shared drive details..."
            ioScope.launch {
                val resolvedName = withContext(Dispatchers.IO) {
                    persistSafUriReadWrite(uri)
                    RedBoxSafeIo.queryDocumentMeta(context, uri, fallbackName = "Shared disk").displayName
                }
                sharedDiskImageName = resolvedName
                storageBusyMessage = null
            }
        }
    }

    fun importFileToSharedFolder(uri: android.net.Uri) {
        storageBusyMessage = "Importing file to RedBox Shared Folder..."
        ioScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                var tempFile: File? = null
                try {
                    val meta = RedBoxSafeIo.queryDocumentMeta(
                        context = context,
                        uri = uri,
                        fallbackName = uri.lastPathSegment ?: "shared_file"
                    )
                    val safeName = File(meta.displayName).name
                        .replace(Regex("""[\\/:*?"<>|]"""), "_")
                        .ifBlank { "shared_file" }
                    val sharedFolder = File(context.filesDir, "redbox_shared")
                    sharedFolder.mkdirs()

                    val destination = File(sharedFolder, safeName)
                    tempFile = File(sharedFolder, ".${safeName}.tmp")

                    context.contentResolver.openInputStream(uri)?.use { input ->
                        tempFile.outputStream().use { output ->
                            RedBoxSafeIo.copyStreamBuffered(input, output)
                        }
                    } ?: throw IllegalStateException("Could not open selected file")

                    if (destination.exists()) {
                        destination.delete()
                    }
                    if (!tempFile.renameTo(destination)) {
                        tempFile.copyTo(destination, overwrite = true)
                        tempFile.delete()
                    }
                    tempFile = null
                    Pair(safeName, null as String?)
                } catch (error: Throwable) {
                    try { tempFile?.delete() } catch (_: Throwable) {}
                    Pair(null as String?, error.message ?: "unknown error")
                }
            }
            storageBusyMessage = null
            val (safeName, errorMsg) = outcome
            if (safeName != null) {
                sharedFolderEnabled = true
                sharedFolderLastFileName = safeName

                // Part 2 uses either a selected second disk OR the VVFAT shared folder.
                sharedDiskImage = ""
                sharedDiskImageName = ""

                Toast.makeText(
                    context,
                    "Added $safeName to RedBox Shared Folder",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(
                    context,
                    "Could not add file: ${errorMsg ?: "unknown error"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val sharedFolderFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            importFileToSharedFolder(uri)
        }
    }

    val usbDrivePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            usbDriveImage = uri.toString()
            storageBusyMessage = "Reading USB drive image details..."
            ioScope.launch {
                val resolvedName = withContext(Dispatchers.IO) {
                    persistSafUriReadWrite(uri)
                    RedBoxSafeIo.queryDocumentMeta(context, uri, fallbackName = "USB drive").displayName
                }
                usbDriveImageName = resolvedName
                storageBusyMessage = null
            }
        }
    }

    val floppyPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            floppyImage = uri.toString()
            storageBusyMessage = "Reading floppy image details..."
            ioScope.launch {
                val resolvedName = withContext(Dispatchers.IO) {
                    persistSafUriReadWrite(uri)
                    RedBoxSafeIo.queryDocumentMeta(context, uri, fallbackName = "Floppy A:").displayName
                }
                floppyImageName = resolvedName
                storageBusyMessage = null
            }
        }
    }

    val red = RedBoxCrimson
    val background = RedBoxBackground
    val surface = RedBoxSurface
    val surfaceVariant = RedBoxSurfaceElevated
    val secondaryText = RedBoxTextSecondary

    if (showCpuOptions) {
        AlertDialog(
            onDismissRequest = { showCpuOptions = false },
            title = { Text("CPU Options", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("CPU Cores (1-Socket Multi-Core Optimized)", fontWeight = FontWeight.SemiBold)
                    listOf(
                        listOf("1 core", "2 cores", "4 cores"),
                        listOf("6 cores", "8 cores")
                    ).forEach { options ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            options.forEach { option ->
                                FilterChip(
                                    selected = cpuCores == option,
                                    onClick = {
                                        cpuCores = option
                                        if (option == "6 cores" || option == "8 cores") {
                                            multiThreadedTcg = true
                                            if (tcgCache == "128 MB" || tcgCache == "256 MB") {
                                                tcgCache = "512 MB"
                                            }
                                        }
                                    },
                                    label = { Text(option) }
                                )
                            }
                        }
                    }

                    Text("Performance Preset", fontWeight = FontWeight.SemiBold)
                    listOf("Compatibility", "Balanced", "Performance", "Turbo", "Custom").forEach { option ->
                        FilterChip(
                            selected = performancePreset == option,
                            onClick = {
                                performancePreset = option
                                when (option) {
                                    "Compatibility" -> {
                                        cpuModel = "Default"
                                        tcgCache = "128 MB"
                                        multiThreadedTcg = false
                                        machineType = "pc"
                                        usbController = "UHCI"
                                        disableHpet = false
                                    }
                                    "Balanced" -> {
                                        cpuModel = "Default"
                                        tcgCache = "256 MB"
                                        multiThreadedTcg = true
                                        machineType = "pc"
                                        usbController = "XHCI"
                                        disableHpet = false
                                    }
                                    "Performance" -> {
                                        cpuModel = "Haswell"
                                        cpuCores = "4 cores"
                                        tcgCache = "256 MB"
                                        multiThreadedTcg = true
                                        highPriority = true
                                        machineType = "pc"
                                        diskInterface = "AHCI"
                                        displayAdapter = "Standard VGA"
                                        usbController = "XHCI"
                                        disableHpet = false
                                        virtioIoThread = false
                                        bigCorePinning = true
                                    }
                                    "Turbo" -> {
                                        cpuModel = "Haswell"
                                        cpuCores = "4 cores"
                                        tcgCache = "256 MB"
                                        multiThreadedTcg = true
                                        highPriority = true
                                        machineType = "q35"
                                        diskInterface = "AHCI"
                                        displayAdapter = "Standard VGA"
                                        graphicsEngine = "RGE"
                                        usbController = "XHCI"
                                        pointerMode = "Tablet"
                                        disableHpet = false
                                        virtioIoThread = false
                                        bigCorePinning = true
                                    }
                                }
                            },
                            label = { Text(option) }
                        )
                    }

                    Text("CPU Model (Atom N270 & Above)", fontWeight = FontWeight.SemiBold)
                    val cpuModelRows = remember { RedBoxCpuCatalog.models.chunked(3) }
                    cpuModelRows.forEach { rowModels ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            rowModels.forEach { spec ->
                                FilterChip(
                                    selected = cpuModel == spec.id,
                                    onClick = {
                                        cpuModel = spec.id
                                        performancePreset = "Custom"
                                    },
                                    label = { Text(spec.label, fontSize = 11.sp, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    Text("CPU Flags", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Optional CPU features. If CPU Model is Default, RedBox uses qemu64 when flags are enabled.",
                        color = secondaryText,
                        fontSize = 12.sp
                    )
                    val selectedCpuFlags =
                        cpuFlags.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                    listOf(
                        "SSE3" to "sse3",
                        "SSSE3" to "ssse3",
                        "SSE4.1" to "sse4.1",
                        "SSE4.2" to "sse4.2",
                        "POPCNT" to "popcnt",
                        "AES" to "aes",
                        "AVX" to "avx"
                    ).forEach { (label, flag) ->
                        FilterChip(
                            selected = flag in selectedCpuFlags,
                            onClick = {
                                val updated = selectedCpuFlags.toMutableSet()
                                if (flag in updated) updated.remove(flag) else updated.add(flag)
                                cpuFlags = updated.joinToString(",")
                                performancePreset = "Custom"
                            },
                            label = { Text(label) }
                        )
                    }

                    Text("TCG Cache", fontWeight = FontWeight.SemiBold)
                    listOf(
                        listOf("128 MB", "256 MB", "512 MB"),
                        listOf("1024 MB", "2048 MB")
                    ).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { option ->
                                FilterChip(
                                    selected = tcgCache == option,
                                    onClick = {
                                        tcgCache = option
                                        performancePreset = "Custom"
                                    },
                                    label = { Text(option) }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Multi-threaded TCG", fontWeight = FontWeight.SemiBold)
                            Text(
                                if (multiThreadedTcg) "Enabled" else "Disabled",
                                color = secondaryText,
                                fontSize = 12.sp
                            )
                        }
                        Switch(
                            checked = multiThreadedTcg,
                            onCheckedChange = {
                                multiThreadedTcg = it
                                performancePreset = "Custom"
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCpuOptions = false }) { Text("Done") }
            }
        )
    }

    if (showRamOptions) {
        AlertDialog(
            onDismissRequest = { showRamOptions = false },
            title = { Text("RAM Options", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Choose how much memory the virtual machine can use.",
                        color = secondaryText,
                        fontSize = 12.sp
                    )
                    listOf(
                        listOf("128 MB", "256 MB", "384 MB"),
                        listOf("512 MB", "640 MB", "768 MB"),
                        listOf("1024 MB", "2048 MB"),
                        listOf("4096 MB", "6144 MB", "8192 MB")
                    ).forEach { options ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            options.forEach { option ->
                                FilterChip(
                                    selected = ram == option,
                                    onClick = { ram = option },
                                    label = { Text(option) }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRamOptions = false }) { Text("Done") }
            }
        )
    }

    if (showMachineOptions) {
        AlertDialog(
            onDismissRequest = { showMachineOptions = false },
            title = { Text("Machine Options", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Choose the emulated PC chipset used by this virtual machine.",
                        color = secondaryText,
                        fontSize = 12.sp
                    )
                    FilterChip(
                        selected = machineType == "pc",
                        onClick = {
                            machineType = "pc"
                            performancePreset = "Custom"
                        },
                        label = { Text("PC (i440FX)") }
                    )
                    FilterChip(
                        selected = machineType == "q35",
                        onClick = {
                            machineType = "q35"
                            if (diskInterface == "IDE") diskInterface = "AHCI"
                            performancePreset = "Custom"
                        },
                        label = { Text("Q35") }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showMachineOptions = false }) { Text("Done") }
            }
        )
    }

    if (showCreateDiskDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDiskDialog = false },
            title = { Text("Create New Disk (v2.0 Studio)") },
            text = {
                Column {
                    OutlinedTextField(
                        value = newDiskName,
                        onValueChange = { newDiskName = it },
                        label = { Text("Disk name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "Disk format",
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        listOf(
                            RedBoxDiskFormat.QCOW2 to "QCOW2 (Snapshots)",
                            RedBoxDiskFormat.RAW to "Raw (.img)"
                        ).forEach { (fmt, label) ->
                            FilterChip(
                                selected = newDiskFormat == fmt,
                                onClick = {
                                    newDiskFormat = fmt
                                    newDiskName = RedBoxDiskStudio.normalizeDiskFileName(newDiskName, fmt)
                                },
                                label = { Text(label, fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "Disk size",
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        listOf(16, 32).forEach { size ->
                            OutlinedButton(
                                onClick = { newDiskSizeGb = size },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (newDiskSizeGb == size) "✓ $size GB" else "$size GB")
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        listOf(64, 128).forEach { size ->
                            OutlinedButton(
                                onClick = { newDiskSizeGb = size },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (newDiskSizeGb == size) "✓ $size GB" else "$size GB")
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = if (newDiskFormat == RedBoxDiskFormat.QCOW2)
                            "QCOW2 v3 starts at only ~256 KB on any storage, grows dynamically, and supports Live Save/Restore Snapshots!"
                        else
                            "Sparse Raw (.img) starts mostly empty and grows as the guest writes data (no internal snapshots).",
                        fontSize = 12.sp
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val safeName = RedBoxDiskStudio.normalizeDiskFileName(newDiskName, newDiskFormat)
                        newDiskName = safeName
                        showCreateDiskDialog = false
                        createDiskLauncher.launch(safeName)
                    }
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCreateDiskDialog = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    val stepTitles = listOf("Machine", "Storage", "Devices", "Advanced")
    LaunchedEffect(createStep) { scrollState.scrollTo(0) }

    Scaffold(
        containerColor = background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Create your PC",
                            color = RedBoxTextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 19.sp
                        )
                        Text(
                            text = "REDBOX  /  STEP ${createStep + 1} OF ${stepTitles.size}",
                            color = secondaryText,
                            fontSize = 11.sp
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (createStep > 0) createStep-- else onBack()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = RedBoxTextPrimary
                        )
                    }
                },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = background,
                    titleContentColor = RedBoxTextPrimary,
                    navigationIconContentColor = RedBoxTextPrimary
                )
            )
        },
        bottomBar = {
            Surface(
                color = surface,
                shadowElevation = 12.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        stepTitles.forEachIndexed { index, title ->
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(4.dp),
                                shape = RoundedCornerShape(99.dp),
                                color = if (index <= createStep) red else RedBoxDivider
                            ) {}
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (createStep > 0) {
                            OutlinedButton(
                                onClick = { createStep-- },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Back")
                            }
                        }

                        if (createStep < stepTitles.lastIndex) {
                            Button(
                                onClick = { createStep++ },
                                enabled = if (createStep == 0) vmName.isNotBlank() else true,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp),
                                shape = RoundedCornerShape(15.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = red,
                                    contentColor = Color.White,
                                    disabledContainerColor = red.copy(alpha = 0.25f),
                                    disabledContentColor = RedBoxTextMuted
                                )
                            ) {
                                Text("Continue  →", fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Button(
                                onClick = {
                                    val newVM = VMModel(
                                        name = vmName,
                                        architecture = architecture,
                                        ram = ram,
                                        cpuCores = cpuCores,
                                        diskImage = diskImage,
                                        diskImageName = diskImageName,
                                        isoImage = isoImage,
                                        isoImageName = isoImageName,
                                        driverIsoImage = driverIsoImage,
                                        driverIsoImageName = driverIsoImageName,
                                        sharedDiskImage = sharedDiskImage,
                                        sharedDiskImageName = sharedDiskImageName,
                                        sharedFolderEnabled = sharedFolderEnabled,
                                        sharedFolderLastFileName = sharedFolderLastFileName,
                                        performancePreset = performancePreset,
                                        cpuModel = cpuModel,
                                        cpuFlags = cpuFlags,
                                        tcgCache = tcgCache,
                                        multiThreadedTcg = multiThreadedTcg,
                                        machineType = machineType,
                                        diskInterface = diskInterface,
                                        displayAdapter = displayAdapter,
                                        threeDAcceleration = threeDAcceleration &&
                                            (displayAdapter == "VirtIO VGA" || displayAdapter == "VirtIO GPU (PCI)"),
                                        graphicsEngine = graphicsEngine,
                                        networkEnabled = networkEnabled,
                                        networkAdapter = networkAdapter,
                                        networkMode = networkMode,
                                        qemuParams = qemuParams.trim(),
                                        biosDate = biosDate.trim().ifBlank { "Default" },
                                        soundCard = soundCard,
                                        audioBackend = audioBackend,
                                        bootPriority = bootPriority,
                                        firmwareMode = firmwareMode,
                                        highPriority = highPriority,
                                        usbController = usbController,
                                        pointerMode = pointerMode,
                                        disableHpet = disableHpet,
                                        virtioIoThread = virtioIoThread,
                                        bigCorePinning = bigCorePinning,
                                        portForwards = portForwards.trim(),
                                        displayResolution = displayResolution,
                                        vramMb = vramMb,
                                        diskCacheMode = diskCacheMode,
                                        bootMenu = bootMenu,
                                        virtioBalloon = virtioBalloon,
                                        usbDriveImage = usbDriveImage,
                                        usbDriveImageName = usbDriveImageName,
                                        floppyImage = floppyImage,
                                        floppyImageName = floppyImageName,
                                        sandboxMode = sandboxMode,
                                        sharedFolderMode = sharedFolderMode,
                                        enableKvm = enableKvm
                                    )
                                    onVMCreated(newVM)
                                },
                                enabled = vmName.isNotBlank() && storageBusyMessage == null,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp),
                                shape = RoundedCornerShape(15.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = red,
                                    contentColor = Color.White,
                                    disabledContainerColor = red.copy(alpha = 0.25f),
                                    disabledContentColor = RedBoxTextMuted
                                )
                            ) {
                                Text(
                                    if (storageBusyMessage != null) "Finishing storage..." else "Create VM",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(background)
                .verticalScroll(scrollState)
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            storageBusyMessage?.let { statusMsg ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = surfaceVariant,
                    border = androidx.compose.foundation.BorderStroke(1.dp, red.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = red
                        )
                        Text(
                            text = statusMsg,
                            color = RedBoxTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, RedBoxCardBorder)
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.drawable.redbox_logo),
                            contentDescription = "RedBox logo",
                            modifier = Modifier.size(54.dp).clip(RoundedCornerShape(14.dp))
                        )
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text("BUILD YOUR MACHINE", color = red, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(stepTitles[createStep], color = RedBoxTextPrimary, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                            Text("Step ${createStep + 1} of 4 · RedBox VM Studio", color = secondaryText, fontSize = 12.sp)
                        }
                    }
                    LinearProgressIndicator(
                        progress = { (createStep + 1) / 4f },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(9.dp)),
                        color = red,
                        trackColor = RedBoxDivider
                    )
                }
            }

            AnimatedContent(
                targetState = createStep,
                transitionSpec = {
                    (fadeIn(tween(240)) + slideInHorizontally(tween(260)) { it / 5 }) togetherWith
                        (fadeOut(tween(120)) + slideOutHorizontally(tween(180)) { -it / 6 })
                },
                label = "RedBox setup steps"
            ) { animatedStep ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (animatedStep) {
                0 -> {
                    Text("CHOOSE YOUR SYSTEM", color = secondaryText, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Windows", "Linux").forEach { os ->
                            RedBoxOsTile(os, selectedOs == os, red, Modifier.weight(1f)) { selectedOs = os }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Android", "Other").forEach { os ->
                            RedBoxOsTile(os, selectedOs == os, red, Modifier.weight(1f)) { selectedOs = os }
                        }
                    }
                    Text("OS selection labels this setup only. Architecture and devices remain your choice.", color = secondaryText, fontSize = 11.sp)

                    SectionCard("MACHINE IDENTITY", "Give your virtual PC a name and architecture.", surface) {
                        OutlinedTextField(
                            value = vmName,
                            onValueChange = { vmName = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = {
                                Text(
                                    "Virtual machine name",
                                    color = RedBoxTextSecondary
                                )
                            },
                            placeholder = {
                                Text(
                                    "My ${selectedOs} PC",
                                    color = RedBoxTextMuted
                                )
                            },
                            textStyle = androidx.compose.ui.text.TextStyle(
                                color = RedBoxTextPrimary
                            ),
                            singleLine = true,
                            shape = RoundedCornerShape(18.dp),
                            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                focusedTextColor = RedBoxTextPrimary,
                                unfocusedTextColor = RedBoxTextPrimary,
                                disabledTextColor = RedBoxTextPrimary,
                                cursorColor = red,
                                focusedLabelColor = red,
                                unfocusedLabelColor = RedBoxTextSecondary,
                                focusedBorderColor = red,
                                unfocusedBorderColor = RedBoxCardBorder,
                                focusedPlaceholderColor = RedBoxTextMuted,
                                unfocusedPlaceholderColor = RedBoxTextMuted
                            )
                        )
                        Spacer(Modifier.height(12.dp))
                        Text("Processor architecture", color = secondaryText, fontSize = 12.sp)
                        Spacer(Modifier.height(6.dp))
                        BoxSelector(architecture, architectureMenu, { architectureMenu = true }, surfaceVariant, red)
                        DropdownMenu(expanded = architectureMenu, onDismissRequest = { architectureMenu = false }) {
                            listOf("x86_64", "x86").forEach { option ->
                                DropdownMenuItem(text = { Text(option) }, onClick = {
                                    architecture = option
                                    if (option == "x86") {
                                        if (usbController == "XHCI") usbController = "UHCI"
                                        if (ram == "4096 MB") ram = "2048 MB"
                                        if (cpuModel == "Default") cpuModel = "coreduo"
                                    }
                                    architectureMenu = false
                                })
                            }
                        }
                    }

                    SectionCard("PERFORMANCE LAB", "Tune CPU and memory live. 6 & 8 core multi-core topology + N270+ CPUs supported.", surface) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Computer, contentDescription = null, tint = red)
                            Spacer(Modifier.width(10.dp))
                            Text("CPU CORES", color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(cpuCores, color = red, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = (cpuCores.substringBefore(' ').toFloatOrNull() ?: 4f),
                            onValueChange = { value ->
                                val options = listOf(1, 2, 4, 6, 8)
                                val nearest = options.minByOrNull { kotlin.math.abs(it - value) } ?: 4
                                cpuCores = "$nearest ${if (nearest == 1) "core" else "cores"}"
                            },
                            valueRange = 1f..8f,
                            steps = 6
                        )
                        OutlinedButton(onClick = { showCpuOptions = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Advanced CPU · ${RedBoxCpuCatalog.labelFor(cpuModel)} · $performancePreset")
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Memory, contentDescription = null, tint = red)
                            Spacer(Modifier.width(10.dp))
                            Text("MEMORY", color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(ram, color = red, fontWeight = FontWeight.Bold)
                        }
                        val ramChoices = listOf(128, 256, 384, 512, 640, 768, 1024, 2048, 4096, 6144, 8192)
                        val ramIndex = ramChoices.indexOf(ram.substringBefore(' ').toIntOrNull() ?: 4096).coerceAtLeast(0)
                        Slider(
                            value = ramIndex.toFloat(),
                            onValueChange = { ram = "${ramChoices[it.roundToInt().coerceIn(0, ramChoices.lastIndex)]} MB" },
                            valueRange = 0f..ramChoices.lastIndex.toFloat(),
                            steps = ramChoices.size - 2
                        )
                        OutlinedButton(onClick = { showRamOptions = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("All memory options")
                        }
                    }
                    SectionCard("CHIPSET", "Choose the emulated PC motherboard.", surface) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf("pc" to "i440FX", "q35" to "Q35").forEach { (value, title) ->
                                OutlinedButton(
                                    onClick = {
                                        machineType = value
                                        if (value == "q35" && diskInterface == "IDE") diskInterface = "AHCI"
                                        performancePreset = "Custom"
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (machineType == value) red.copy(alpha = .18f) else Color.Transparent,
                                        contentColor = if (machineType == value) red else secondaryText
                                    )
                                ) { Text(if (machineType == value) "✓ $title" else title) }
                            }
                        }
                    }
                }

                1 -> {
                    SectionCard(
                        title = "Disk Interface",
                        subtitle = when (diskInterface) {
                            "IDE" -> "Legacy-compatible storage on PC (i440FX)."
                            "NVMe" -> "Native PCIe NVMe SSD (Windows 10/11 & modern Linux, no driver needed)."
                            "VirtIO Block" -> "Fast paravirtualized storage with dedicated iothread."
                            "VirtIO SCSI" -> "Ultra-fast modern paravirtualized SCSI with dedicated iothread."
                            else -> "SATA-style AHCI storage for supported guests."
                        },
                        surfaceColor = surface
                    ) {
                        BoxSelector(
                            value = diskInterface,
                            expanded = diskInterfaceMenu,
                            onClick = { diskInterfaceMenu = true },
                            surfaceColor = surfaceVariant,
                            accent = red
                        )
                        DropdownMenu(
                            expanded = diskInterfaceMenu,
                            onDismissRequest = { diskInterfaceMenu = false }
                        ) {
                            listOf("AHCI", "NVMe", "IDE", "VirtIO Block", "VirtIO SCSI").forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option) },
                                    onClick = {
                                        diskInterface = option
                                        if (diskInterface == "IDE") {
                                            machineType = "pc"
                                            performancePreset = "Custom"
                                        } else if (diskInterface == "NVMe") {
                                            machineType = "q35"
                                            performancePreset = "Custom"
                                        }
                                        diskInterfaceMenu = false
                                    }
                                )
                            }
                        }
                    }

                    SectionCard(
                        title = "Firmware",
                        subtitle = "Choose the firmware used to start this virtual machine.",
                        surfaceColor = surface
                    ) {
                        listOf("Legacy BIOS", "UEFI (EDK2)").forEach { option ->
                            FilterChip(
                                selected = firmwareMode == option,
                                onClick = { firmwareMode = option },
                                label = { Text(option) }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }

                        Text(
                            text = if (firmwareMode == "UEFI (EDK2)")
                                "Uses RedBox's bundled EDK2 x86_64 UEFI firmware. Choose this for UEFI-capable operating systems."
                            else
                                "Uses the existing SeaBIOS-compatible legacy firmware. Recommended for existing RedBox VMs.",
                            color = secondaryText,
                            fontSize = 12.sp
                        )
                    }

                    SectionCard(
                        title = "High Priority",
                        subtitle = "Give the QEMU VM worker a higher Android scheduling priority.",
                        surfaceColor = surface
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (highPriority) "Enabled" else "Disabled",
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "May help RedBox stay responsive under load. Android can still limit CPU scheduling and background execution.",
                                    color = secondaryText,
                                    fontSize = 12.sp
                                )
                            }
                            Switch(
                                checked = highPriority,
                                onCheckedChange = { highPriority = it }
                            )
                        }
                    }

                    SectionCard(
                        title = "Boot Priority",
                        subtitle = "Choose which bootable device RedBox tries first.",
                        surfaceColor = surface
                    ) {
                        listOf("Hard Disk First", "CD/DVD ISO First").forEach { option ->
                            FilterChip(
                                selected = bootPriority == option,
                                onClick = { bootPriority = option },
                                label = { Text(option) }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }

                        Text(
                            text = if (bootPriority == "CD/DVD ISO First")
                                "Useful while installing an operating system from the Install ISO."
                            else
                                "Recommended after installation so the virtual hard disk boots first.",
                            color = secondaryText,
                            fontSize = 12.sp
                        )
                    }

                    FileSection(
                        title = "System Disk",
                        description = "Existing disk image used by the guest.",
                        fileName = diskImageName,
                        selected = diskImage.isNotEmpty(),
                        buttonText = if (diskImage.isEmpty()) "Select Disk" else "Change Disk",
                        surfaceColor = surface,
                        accent = red,
                        onSelect = {
                            diskPicker.launch(
                                arrayOf("application/octet-stream", "application/x-qcow2", "*/*")
                            )
                        }
                    )

                    OutlinedButton(
                        onClick = { showCreateDiskDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("＋ Create Blank Disk")
                    }

                    FileSection(
                        title = "Install ISO",
                        description = "Optional boot or operating-system installation media.",
                        fileName = isoImageName,
                        selected = isoImage.isNotEmpty(),
                        buttonText = if (isoImage.isEmpty()) "Select ISO" else "Change ISO",
                        surfaceColor = surface,
                        accent = red,
                        onSelect = {
                            isoPicker.launch(
                                arrayOf("application/x-iso9660-image", "application/octet-stream", "*/*")
                            )
                        }
                    )

                    FileSection(
                        title = "Driver ISO",
                        description = "Optional second CD-ROM, useful for VirtIO drivers.",
                        fileName = driverIsoImageName,
                        selected = driverIsoImage.isNotEmpty(),
                        buttonText = if (driverIsoImage.isEmpty()) "Select Driver ISO" else "Change Driver ISO",
                        surfaceColor = surface,
                        accent = red,
                        onSelect = {
                            driverIsoPicker.launch(
                                arrayOf("application/x-iso9660-image", "application/octet-stream", "*/*")
                            )
                        }
                    )

                    FileSection(
                        title = "Shared Hard Drive",
                        description = "Optional second virtual disk for guest file transfer.",
                        fileName = sharedDiskImageName,
                        selected = sharedDiskImage.isNotEmpty(),
                        buttonText = if (sharedDiskImage.isEmpty()) "Select Shared Drive" else "Change Shared Drive",
                        surfaceColor = surface,
                        accent = red,
                        onSelect = {
                            sharedDiskPicker.launch(
                                arrayOf("application/octet-stream", "application/x-qcow2", "*/*")
                            )
                        }
                    )

                    FileSection(
                        title = "Virtual USB Flash Drive (v1.5)",
                        description = "Optional removable USB thumb drive (.img/.raw/.qcow2) attached over USB.",
                        fileName = usbDriveImageName,
                        selected = usbDriveImage.isNotEmpty(),
                        buttonText = if (usbDriveImage.isEmpty()) "Select USB Drive Image" else "Change USB Drive",
                        surfaceColor = surface,
                        accent = red,
                        onSelect = {
                            usbDrivePicker.launch(
                                arrayOf("application/octet-stream", "application/x-qcow2", "*/*")
                            )
                        }
                    )

                    FileSection(
                        title = "Virtual Floppy Drive A: (v2.0)",
                        description = "Optional 1.44 MB floppy disk (.img/.ima/.flp) for MS-DOS, Win95/98, or XP F6 drivers.",
                        fileName = floppyImageName,
                        selected = floppyImage.isNotEmpty(),
                        buttonText = if (floppyImage.isEmpty()) "Select Floppy Image" else "Change Floppy Image",
                        surfaceColor = surface,
                        accent = red,
                        onSelect = {
                            floppyPicker.launch(
                                arrayOf("application/octet-stream", "*/*")
                            )
                        }
                    )

                    SectionCard(
                        title = "Disk Cache Mode (v1.5)",
                        subtitle = if (diskCacheMode == "Turbo (No-Flush)")
                            "2x–4x faster Windows/Linux setup & boot by skipping host fsync."
                        else
                            "Writeback (balanced safety & speed).",
                        surfaceColor = surface
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf("Writeback", "Turbo (No-Flush)").forEach { mode ->
                                FilterChip(
                                    selected = diskCacheMode == mode,
                                    onClick = { diskCacheMode = mode },
                                    label = { Text(mode, fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    SectionCard(
                        title = "Shared Folder",
                        subtitle = "Import Android files into a Windows-readable QEMU VVFAT drive.",
                        surfaceColor = surface
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (sharedFolderEnabled) "Enabled" else "Disabled",
                                    color = RedBoxTextPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    if (sharedFolderLastFileName.isNotEmpty())
                                        "Last added: $sharedFolderLastFileName"
                                    else
                                        "No imported file yet",
                                    color = secondaryText,
                                    fontSize = 12.sp
                                )
                            }
                            Switch(
                                checked = sharedFolderEnabled,
                                onCheckedChange = {
                                    sharedFolderEnabled = it
                                    if (it) {
                                        sharedDiskImage = ""
                                        sharedDiskImageName = ""
                                    }
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        if (sharedFolderEnabled) {
                            Text(
                                text = "Shared Folder Transport (v2.0)",
                                color = secondaryText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                listOf(
                                    "VVFAT" to "VVFAT (Win/DOS)",
                                    "VirtIO-9P" to "VirtIO-9P (Linux Live)"
                                ).forEach { (mode, label) ->
                                    FilterChip(
                                        selected = sharedFolderMode == mode,
                                        onClick = { sharedFolderMode = mode },
                                        label = { Text(label, fontSize = 11.sp) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            Text(
                                text = if (sharedFolderMode == "VirtIO-9P")
                                    "Mount live in Linux: mount -t 9p -o trans=virtio redbox_share /mnt"
                                else
                                    "Appears as a read-only virtual FAT drive inside Windows & DOS.",
                                color = secondaryText,
                                fontSize = 11.sp
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                        }

                        Button(
                            onClick = { sharedFolderFilePicker.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = red,
                                contentColor = Color.White
                            )
                        ) {
                            Text("Add File")
                        }
                    }
                }

                2 -> {
                    SectionCard(
                        title = "Display",
                        subtitle = when (displayAdapter) {
                            "Bochs Display" -> "Modern software framebuffer."
                            "VirtIO VGA" -> "Paravirtualized VGA/GPU (supports VirGL 3D & VirtIO-Win WDDM driver)."
                            "VirtIO GPU (PCI)" -> "Pure PCIe VirtIO GPU (ideal for UEFI/Q35 Windows 10/11 & Linux)."
                            "VMware SVGA-II" -> "Fast SVGA-II adapter with broad Linux/Windows driver support."
                            "QXL VGA" -> "SPICE QXL high-res paravirtualized display adapter."
                            "Cirrus VGA" -> "Legacy adapter for older operating systems."
                            else -> "Standard VGA for broad compatibility."
                        },
                        surfaceColor = surface
                    ) {
                        BoxSelector(
                            value = displayAdapter,
                            expanded = displayAdapterMenu,
                            onClick = { displayAdapterMenu = true },
                            surfaceColor = surfaceVariant,
                            accent = red
                        )
                        DropdownMenu(
                            expanded = displayAdapterMenu,
                            onDismissRequest = { displayAdapterMenu = false }
                        ) {
                            listOf("Standard VGA", "Bochs Display", "VirtIO VGA", "VirtIO GPU (PCI)", "VMware SVGA-II", "QXL VGA", "Cirrus VGA").forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option) },
                                    onClick = {
                                        displayAdapter = option
                                        displayAdapterMenu = false
                                    }
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Text("EDID Display Resolution (v1.5)", color = secondaryText, fontSize = 11.sp)
                        Spacer(Modifier.height(6.dp))
                        listOf(
                            listOf("Auto", "800x600", "1024x768"),
                            listOf("1280x720", "1366x768", "1920x1080")
                        ).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                row.forEach { res ->
                                    FilterChip(
                                        selected = displayResolution == res,
                                        onClick = { displayResolution = res },
                                        label = { Text(res, fontSize = 10.sp) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Text("Video RAM (VRAM)", color = secondaryText, fontSize = 11.sp)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(16, 32, 64).forEach { mb ->
                                FilterChip(
                                    selected = vramMb == mb,
                                    onClick = { vramMb = mb },
                                    label = { Text("$mb MB", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    SectionCard(
                        title = "Graphics Engine",
                        subtitle = when (graphicsEngine) {
                            "RGE" -> "RGE v3.0 GPU · Native OpenGL ES 3.0 dirty-rect presentation with live GLSL shaders & automatic NEON fallback."
                            else -> "SDL2 · Legacy compatibility backend."
                        },
                        surfaceColor = surface
                    ) {
                        BoxSelector(
                            value = if (graphicsEngine == "RGE") "RGE v3.0 GPU (GLES 3.0)" else "SDL (Legacy)",
                            expanded = graphicsEngineMenu,
                            onClick = { graphicsEngineMenu = true },
                            surfaceColor = surfaceVariant,
                            accent = red
                        )
                        DropdownMenu(
                            expanded = graphicsEngineMenu,
                            onDismissRequest = { graphicsEngineMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("RGE v3.0 GPU (GLES 3.0)") },
                                onClick = {
                                    graphicsEngine = "RGE"
                                    graphicsEngineMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("SDL (Legacy)") },
                                onClick = {
                                    graphicsEngine = "SDL"
                                    graphicsEngineMenu = false
                                }
                            )
                        }
                    }

                    val supportsVirgl3D = displayAdapter == "VirtIO VGA" || displayAdapter == "VirtIO GPU (PCI)"
                    SectionCard(
                        title = "3D Acceleration (VirGL GPU)",
                        subtitle = if (supportsVirgl3D) {
                            if (threeDAcceleration)
                                "Enabled · VirGL/OpenGL ES host GPU acceleration"
                            else
                                "Disabled · standard 2D VirtIO display (RGE v3.0 GPU)"
                        } else {
                            "Available with VirtIO VGA or VirtIO GPU (PCI)."
                        },
                        surfaceColor = surface
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (threeDAcceleration && supportsVirgl3D) "Enabled" else "Disabled",
                                    color = RedBoxTextPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (supportsVirgl3D)
                                        "Routes guest OpenGL 3D to Android's GPU via libvirglrenderer. For Windows Device Manager GPU recognition, mount VirtIO-Win Drivers ISO from VM Market."
                                    else
                                        "Select VirtIO VGA or VirtIO GPU (PCI) above to enable this option.",
                                    color = RedBoxTextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            Switch(
                                checked = threeDAcceleration && supportsVirgl3D,
                                onCheckedChange = { threeDAcceleration = it },
                                enabled = supportsVirgl3D
                            )
                        }
                    }

                    SectionCard(
                        title = "Network",
                        subtitle = if (networkEnabled) "$networkAdapter · $networkMode" else "No virtual network adapter.",
                        surfaceColor = surface
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (networkEnabled) "Enabled" else "Disabled",
                                modifier = Modifier.weight(1f),
                                color = RedBoxTextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Switch(
                                checked = networkEnabled,
                                onCheckedChange = { networkEnabled = it }
                            )
                        }

                        if (networkEnabled) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("Adapter", color = secondaryText, fontSize = 11.sp)
                            Spacer(modifier = Modifier.height(5.dp))
                            BoxSelector(
                                value = networkAdapter,
                                expanded = networkAdapterMenu,
                                onClick = { networkAdapterMenu = true },
                                surfaceColor = surfaceVariant,
                                accent = red
                            )
                            DropdownMenu(
                                expanded = networkAdapterMenu,
                                onDismissRequest = { networkAdapterMenu = false }
                            ) {
                                listOf(
                                    "Realtek RTL8139",
                                    "Intel E1000",
                                    "Intel E1000E",
                                    "AMD PCnet",
                                    "VirtIO Network",
                                    "NE2000 (PCI)"
                                ).forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option) },
                                        onClick = {
                                            networkAdapter = option
                                            networkAdapterMenu = false
                                        }
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            Text("Mode", color = secondaryText, fontSize = 11.sp)
                            Spacer(modifier = Modifier.height(5.dp))
                            BoxSelector(
                                value = networkMode,
                                expanded = networkModeMenu,
                                onClick = { networkModeMenu = true },
                                surfaceColor = surfaceVariant,
                                accent = red
                            )
                            DropdownMenu(
                                expanded = networkModeMenu,
                                onDismissRequest = { networkModeMenu = false }
                            ) {
                                listOf("User (NAT)").forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option) },
                                        onClick = {
                                            networkMode = option
                                            networkModeMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    SectionCard(
                        title = "Sound Card",
                        subtitle = "Intel HDA, VirtIO Sound, AC97, Ensoniq ES1370 (Win98/2000/XP), USB Audio & SB16.",
                        surfaceColor = surface
                    ) {
                        listOf(
                            "Intel HDA",
                            "VirtIO Sound",
                            "AC97",
                            "Ensoniq ES1370",
                            "USB Audio",
                            "Sound Blaster 16",
                            "None (Max Speed)"
                        ).forEach { option ->
                            FilterChip(
                                selected = soundCard == option,
                                onClick = { soundCard = option },
                                label = { Text(option) }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }

                    SectionCard(
                        title = "Audio Backend",
                        subtitle = if (audioBackend == "AAudio")
                            "Experimental low-latency Android output."
                        else
                            "Default SDL Android audio output.",
                        surfaceColor = surface
                    ) {
                        listOf("Default", "AAudio").forEach { option ->
                            FilterChip(
                                selected = audioBackend == option,
                                onClick = { audioBackend = option },
                                label = { Text(option) }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }
                }

                else -> {
                    SectionCard(
                        title = "BIOS / Guest Date",
                        subtitle = "Optional RTC date for Windows beta builds.",
                        surfaceColor = surface
                    ) {
                        listOf("Default", "2001-07-01", "2003-10-01", "2005-04-01").forEach { option ->
                            FilterChip(
                                selected = biosDate == option,
                                onClick = { biosDate = option },
                                label = {
                                    Text(
                                        when (option) {
                                            "Default" -> "Default"
                                            "2001-07-01" -> "2001 (Whistler)"
                                            "2003-10-01" -> "2003 (Longhorn)"
                                            else -> "2005 (Longhorn)"
                                        }
                                    )
                                }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }

                        OutlinedTextField(
                            value = if (biosDate == "Default") "" else biosDate,
                            onValueChange = { biosDate = it.trim().ifBlank { "Default" } },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Custom date") },
                            placeholder = { Text("YYYY-MM-DD", color = secondaryText) },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(color = RedBoxTextPrimary)
                        )
                    }

                    SectionCard(
                        title = "v2.0.0 Engine Optimizations & Sandbox",
                        subtitle = "Event-driven XHCI USB, Direct Touch tablet, BIOS Boot Menu, VirtIO Balloon & Throwaway Sandbox.",
                        surfaceColor = surface
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf("XHCI" to "USB 3.0 (Fast)", "UHCI" to "USB 1.1 (Win98/7)").forEach { (id, label) ->
                                FilterChip(
                                    selected = usbController == id,
                                    onClick = { usbController = id },
                                    label = { Text(label, fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf("Tablet" to "Direct Touch + Pad", "Mouse" to "Trackpad Only").forEach { (id, label) ->
                                FilterChip(
                                    selected = pointerMode == id,
                                    onClick = { pointerMode = id },
                                    label = { Text(label, fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Enable KVM Acceleration (Optional)", color = RedBoxTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text("Uses /dev/kvm when supported on x86_64/KVM hosts; safely falls back to Turbo TCG on standard ARM64 Android.", color = secondaryText, fontSize = 11.sp)
                            }
                            Switch(checked = enableKvm, onCheckedChange = { enableKvm = it })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Sandbox Mode (Discard Changes on Exit)", color = RedBoxTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text("Boots with QEMU -snapshot so your disk image stays untouched.", color = secondaryText, fontSize = 11.sp)
                            }
                            Switch(checked = sandboxMode, onCheckedChange = { sandboxMode = it })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("BIOS Boot Menu (Press Esc at Boot)", color = RedBoxTextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Switch(checked = bootMenu, onCheckedChange = { bootMenu = it })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("VirtIO Memory Balloon (Linux/VirtIO)", color = RedBoxTextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Switch(checked = virtioBalloon, onCheckedChange = { virtioBalloon = it })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Disable HPET (Best for Linux)", color = RedBoxTextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Switch(checked = disableHpet, onCheckedChange = { disableHpet = it })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Dedicated VirtIO Disk IOThread", color = RedBoxTextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Switch(checked = virtioIoThread, onCheckedChange = { virtioIoThread = it })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Performance Tuning + ADPF Boost", color = RedBoxTextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Switch(checked = bigCorePinning, onCheckedChange = { bigCorePinning = it })
                        }
                    }

                    SectionCard(
                        title = "SLIRP Port Forwarding",
                        subtitle = "Optional host->guest rules (e.g. tcp:2222-22,tcp:8080-80).",
                        surfaceColor = surface
                    ) {
                        OutlinedTextField(
                            value = portForwards,
                            onValueChange = { portForwards = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("tcp:2222-22,tcp:8080-80", color = secondaryText) },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(color = RedBoxTextPrimary)
                        )
                    }

                    SectionCard(
                        title = "QEMU Parameters",
                        subtitle = "Extra command-line arguments. Invalid or conflicting parameters can prevent startup.",
                        surfaceColor = surface
                    ) {
                        OutlinedTextField(
                            value = qemuParams,
                            onValueChange = { qemuParams = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("-rtc base=localtime", color = secondaryText) },
                            minLines = 3,
                            maxLines = 6,
                            textStyle = androidx.compose.ui.text.TextStyle(color = RedBoxTextPrimary)
                        )
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = surface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, RedBoxCardBorder)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                "Ready to create",
                                color = RedBoxTextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                "${vmName.ifBlank { "Unnamed VM" }} · $architecture · $ram · $cpuCores",
                                color = secondaryText,
                                fontSize = 12.sp
                            )
                            Text(
                                "${if (diskImageName.isBlank()) "No disk selected" else diskImageName} · $displayAdapter",
                                color = secondaryText,
                                fontSize = 12.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                "You can change VM settings later.",
                                color = secondaryText,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    subtitle: String,
    surfaceColor: Color,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(containerColor = surfaceColor)
    ) {
        Column(
            modifier = Modifier.padding(18.dp)
        ) {
            Text(
                text = title,
                color = RedBoxTextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = subtitle,
                color = RedBoxTextSecondary,
                fontSize = 12.sp
            )

            Spacer(modifier = Modifier.height(12.dp))

            content()
        }
    }
}

@Composable
private fun BoxSelector(
    value: String,
    expanded: Boolean,
    onClick: () -> Unit,
    surfaceColor: Color,
    accent: Color
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = surfaceColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = value,
                color = RedBoxTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = if (expanded) "▲" else "▼",
                color = accent,
                fontSize = 14.sp
            )
        }
    }
}

@Composable
private fun FileSection(
    title: String,
    description: String,
    fileName: String,
    selected: Boolean,
    buttonText: String,
    surfaceColor: Color,
    accent: Color,
    onSelect: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = surfaceColor)
    ) {
        Column(
            modifier = Modifier.padding(18.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = RedBoxIconBoxBg
                ) {
                    BoxedFileIcon(accent = accent)
                }

                Spacer(modifier = Modifier.padding(horizontal = 6.dp))

                Column(
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = title,
                        color = RedBoxTextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        text = description,
                        color = RedBoxTextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Button(
                onClick = onSelect,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = accent,
                    contentColor = Color.White
                )
            ) {
                Text(
                    text = buttonText,
                    fontWeight = FontWeight.Bold
                )
            }

            if (selected && fileName.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = RedBoxChipBg
                ) {
                    Text(
                        text = "✓  $fileName",
                        modifier = Modifier.padding(12.dp),
                        color = RedBoxTextPrimary,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxedFileIcon(accent: Color) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "▣",
            color = accent,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Consistent theme-safe tint for monochrome OS logo assets:
 * - Windows: vibrant Windows Blue (#00A4EF) in both Dark & Light modes
 * - Linux: crisp White in Dark Mode (and deep charcoal in Light Mode for contrast)
 * - Android: keeps its native green artwork
 */
@Composable
fun redBoxOsLogoColorFilter(drawableId: Int): ColorFilter? = when (drawableId) {
    R.drawable.redbox_windows_logo -> ColorFilter.tint(Color(0xFF00A4EF))
    R.drawable.redbox_linux_logo -> ColorFilter.tint(if (RedBoxIsDark) Color.White else Color(0xFF1F242D))
    else -> null
}

@Composable
private fun RedBoxOsTile(
    name: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val borderColor = if (selected) accent else RedBoxCardBorder
    Surface(
        modifier = modifier.height(90.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = if (selected) accent.copy(alpha = 0.14f) else RedBoxSurface,
        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            when (name) {
                "Windows" -> Image(
                    painter = painterResource(id = R.drawable.redbox_windows_logo),
                    contentDescription = "Windows logo",
                    colorFilter = redBoxOsLogoColorFilter(R.drawable.redbox_windows_logo),
                    modifier = Modifier.size(30.dp)
                )
                "Linux" -> Image(
                    painter = painterResource(id = R.drawable.redbox_linux_logo),
                    contentDescription = "Linux logo",
                    colorFilter = redBoxOsLogoColorFilter(R.drawable.redbox_linux_logo),
                    modifier = Modifier.size(30.dp)
                )
                "Android" -> Image(
                    painter = painterResource(id = R.drawable.redbox_android_logo),
                    contentDescription = "Android logo",
                    modifier = Modifier.size(30.dp)
                )
                else -> Icon(
                    imageVector = Icons.Filled.Storage,
                    contentDescription = "Other operating system",
                    tint = if (selected) accent else RedBoxTextSecondary,
                    modifier = Modifier.size(30.dp)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (selected) Icon(Icons.Filled.CheckCircle, null, tint = accent, modifier = Modifier.size(16.dp))
            }
        }
    }
}
