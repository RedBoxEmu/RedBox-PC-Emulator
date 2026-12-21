package com.rimvydop.redboxpcemulator

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.system.Os
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rimvydop.redboxpcemulator.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditVMScreen(
    vm: VMModel,
    onBack: () -> Unit,
    onSave: (VMModel) -> Unit
) {
    val context = LocalContext.current
    val ioScope = rememberCoroutineScope()
    var storageBusyMessage by remember { mutableStateOf<String?>(null) }

    // Core Identity
    var name by remember(vm) { mutableStateOf(vm.name) }
    var architecture by remember(vm) { mutableStateOf(vm.architecture) }

    // Compute & CPU
    var ram by remember(vm) { mutableStateOf(vm.ram) }
    var cpuCores by remember(vm) { mutableStateOf(vm.cpuCores) }
    var performancePreset by remember(vm) { mutableStateOf(vm.performancePreset) }
    var cpuModel by remember(vm) { mutableStateOf(vm.cpuModel) }
    var cpuFlags by remember(vm) { mutableStateOf(vm.cpuFlags) }
    var tcgCache by remember(vm) { mutableStateOf(vm.tcgCache) }
    var multiThreadedTcg by remember(vm) { mutableStateOf(vm.multiThreadedTcg) }
    var machineType by remember(vm) { mutableStateOf(vm.machineType) }
    var highPriority by remember(vm) { mutableStateOf(vm.highPriority) }

    // Storage & Media
    var diskInterface by remember(vm) { mutableStateOf(vm.diskInterface) }
    var diskImage by remember(vm) { mutableStateOf(vm.diskImage) }
    var diskImageName by remember(vm) { mutableStateOf(vm.diskImageName) }
    var isoImage by remember(vm) { mutableStateOf(vm.isoImage) }
    var isoImageName by remember(vm) { mutableStateOf(vm.isoImageName) }
    var driverIsoImage by remember(vm) { mutableStateOf(vm.driverIsoImage) }
    var driverIsoImageName by remember(vm) { mutableStateOf(vm.driverIsoImageName) }
    var sharedDiskImage by remember(vm) { mutableStateOf(vm.sharedDiskImage) }
    var sharedDiskImageName by remember(vm) { mutableStateOf(vm.sharedDiskImageName) }
    var sharedFolderEnabled by remember(vm) { mutableStateOf(vm.sharedFolderEnabled) }
    var sharedFolderLastFileName by remember(vm) { mutableStateOf(vm.sharedFolderLastFileName) }

    // Display & Audio
    var displayAdapter by remember(vm) { mutableStateOf(vm.displayAdapter) }
    var graphicsEngine by remember(vm) { mutableStateOf(vm.graphicsEngine) }
    var threeDAcceleration by remember(vm) { mutableStateOf(vm.threeDAcceleration) }
    var soundCard by remember(vm) { mutableStateOf(vm.soundCard) }

    // System & Network
    var bootPriority by remember(vm) { mutableStateOf(vm.bootPriority) }
    var firmwareMode by remember(vm) { mutableStateOf(vm.firmwareMode) }
    var networkEnabled by remember(vm) { mutableStateOf(vm.networkEnabled) }
    var networkAdapter by remember(vm) { mutableStateOf(vm.networkAdapter) }
    var networkMode by remember(vm) { mutableStateOf(vm.networkMode) }
    var qemuParams by remember(vm) { mutableStateOf(vm.qemuParams) }
    var biosDate by remember(vm) { mutableStateOf(vm.biosDate) }

    // v1.4.0 Performance & Control options
    var usbController by remember(vm) { mutableStateOf(vm.usbController) }
    var pointerMode by remember(vm) { mutableStateOf(vm.pointerMode) }
    var disableHpet by remember(vm) { mutableStateOf(vm.disableHpet) }
    var virtioIoThread by remember(vm) { mutableStateOf(vm.virtioIoThread) }
    var bigCorePinning by remember(vm) { mutableStateOf(vm.bigCorePinning) }
    var portForwards by remember(vm) { mutableStateOf(vm.portForwards) }

    // v1.5.0 Hardware & Optimization options
    var displayResolution by remember(vm) { mutableStateOf(vm.displayResolution) }
    var vramMb by remember(vm) { mutableIntStateOf(vm.vramMb) }
    var diskCacheMode by remember(vm) { mutableStateOf(vm.diskCacheMode) }
    var bootMenu by remember(vm) { mutableStateOf(vm.bootMenu) }
    var virtioBalloon by remember(vm) { mutableStateOf(vm.virtioBalloon) }
    var usbDriveImage by remember(vm) { mutableStateOf(vm.usbDriveImage) }
    var usbDriveImageName by remember(vm) { mutableStateOf(vm.usbDriveImageName) }

    // v2.0.0 Core Engine options
    var floppyImage by remember(vm) { mutableStateOf(vm.floppyImage) }
    var floppyImageName by remember(vm) { mutableStateOf(vm.floppyImageName) }
    var sandboxMode by remember(vm) { mutableStateOf(vm.sandboxMode) }
    var sharedFolderMode by remember(vm) { mutableStateOf(vm.sharedFolderMode) }
    var enableKvm by remember(vm) { mutableStateOf(vm.enableKvm) }

    // Active Category Tab
    var selectedCategory by remember { mutableIntStateOf(0) }
    val categories = listOf(
        "Compute" to Icons.Filled.Memory,
        "Storage" to Icons.Filled.Storage,
        "Display & Sound" to Icons.Filled.Computer,
        "System" to Icons.Filled.Tune
    )

    // New Disk Dialog State (v2.0 QCOW2 v3 + Raw Studio)
    var showCreateDiskDialog by remember { mutableStateOf(false) }
    var newDiskFormat by remember { mutableStateOf(RedBoxDiskFormat.QCOW2) }
    var newDiskName by remember { mutableStateOf("RedBoxDisk.qcow2") }
    var newDiskSizeGb by remember { mutableIntStateOf(32) }

    // Custom RAM & CPU Modal Option Dialogs
    var showCustomRamDialog by remember { mutableStateOf(false) }

    // Document Name & Permission Helpers (invoked inside Dispatchers.IO)
    fun displayName(uri: Uri): String =
        RedBoxSafeIo.queryDocumentMeta(context, uri, fallbackName = uri.lastPathSegment.orEmpty()).displayName

    fun persistUri(uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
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
                        persistUri(uri)
                        null
                    } catch (error: Throwable) {
                        error.message ?: "unknown error"
                    }
                }
                storageBusyMessage = null
                if (errorMsg == null) {
                    diskImage = uri.toString()
                    diskImageName = finalName
                    val formatNote = if (chosenFormat == RedBoxDiskFormat.QCOW2) {
                        "QCOW2 v3 · ~256 KB · Snapshots Ready"
                    } else {
                        "Sparse Raw"
                    }
                    Toast.makeText(context, "Created $finalName ($requestedSizeGb GB $formatNote)", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(context, "Could not create disk: $errorMsg", Toast.LENGTH_LONG).show()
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
                    persistUri(uri)
                    displayName(uri)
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
                    persistUri(uri)
                    displayName(uri)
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
                    persistUri(uri)
                    displayName(uri)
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
                    persistUri(uri)
                    displayName(uri)
                }
                sharedDiskImageName = resolvedName
                storageBusyMessage = null
            }
        }
    }

    fun importFileToSharedFolder(uri: Uri) {
        storageBusyMessage = "Importing file to Shared Folder..."
        ioScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                var tempFile: File? = null
                try {
                    val safeName = File(displayName(uri)).name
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
                sharedDiskImage = ""
                sharedDiskImageName = ""
                Toast.makeText(context, "Added $safeName to Shared Folder", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Could not add file: ${errorMsg ?: "unknown error"}", Toast.LENGTH_LONG).show()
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
                    persistUri(uri)
                    displayName(uri)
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
                    persistUri(uri)
                    displayName(uri)
                }
                floppyImageName = resolvedName
                storageBusyMessage = null
            }
        }
    }

    fun saveCurrentModel() {
        val cleanName = name.trim()
        if (cleanName.isNotEmpty()) {
            onSave(
                VMModel(
                    name = cleanName,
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
                    graphicsEngine = graphicsEngine,
                    threeDAcceleration = threeDAcceleration &&
                        (displayAdapter == "VirtIO VGA" || displayAdapter == "VirtIO GPU (PCI)"),
                    networkEnabled = networkEnabled,
                    networkAdapter = networkAdapter,
                    networkMode = networkMode,
                    qemuParams = qemuParams.trim(),
                    biosDate = biosDate.trim().ifBlank { "Default" },
                    soundCard = soundCard,
                    audioBackend = "Default",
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
                    enableKvm = enableKvm,
                    notes = vm.notes,
                    isFavorite = vm.isFavorite,
                    lastRunEpochMs = vm.lastRunEpochMs,
                    totalRuntimeSeconds = vm.totalRuntimeSeconds
                )
            )
        }
    }

    // New Disk Dialog (v2.0 QCOW2 v3 + Raw Disk Studio)
    if (showCreateDiskDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDiskDialog = false },
            shape = RoundedCornerShape(22.dp),
            containerColor = RedBoxSurfaceElevated,
            title = {
                Text("Create Virtual Disk (v2.0 Studio)", fontWeight = FontWeight.Black, color = RedBoxTextPrimary, fontSize = 18.sp)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = newDiskName,
                        onValueChange = { newDiskName = it },
                        label = { Text("Disk Name (.qcow2 / .img)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = RedBoxTextPrimary,
                            unfocusedTextColor = RedBoxTextPrimary,
                            focusedBorderColor = RedBoxCrimson,
                            unfocusedBorderColor = RedBoxCardBorder
                        )
                    )

                    Text("Disk Format", fontWeight = FontWeight.Bold, color = RedBoxTextSecondary, fontSize = 12.sp)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SelectChip(
                            label = "QCOW2 (Snapshots)",
                            selected = newDiskFormat == RedBoxDiskFormat.QCOW2,
                            modifier = Modifier.weight(1f),
                            accent = RedBoxCyan
                        ) {
                            newDiskFormat = RedBoxDiskFormat.QCOW2
                            newDiskName = RedBoxDiskStudio.normalizeDiskFileName(newDiskName, RedBoxDiskFormat.QCOW2)
                        }
                        SelectChip(
                            label = "Raw (.img)",
                            selected = newDiskFormat == RedBoxDiskFormat.RAW,
                            modifier = Modifier.weight(1f),
                            accent = RedBoxCrimson
                        ) {
                            newDiskFormat = RedBoxDiskFormat.RAW
                            newDiskName = RedBoxDiskStudio.normalizeDiskFileName(newDiskName, RedBoxDiskFormat.RAW)
                        }
                    }

                    Text("Storage Capacity", fontWeight = FontWeight.Bold, color = RedBoxTextSecondary, fontSize = 12.sp)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(16, 32, 64, 128).forEach { size ->
                            val selected = newDiskSizeGb == size
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { newDiskSizeGb = size },
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) RedBoxCrimson else RedBoxChipBg,
                                border = BorderStroke(1.dp, if (selected) RedBoxCrimson else RedBoxChipBorder)
                            ) {
                                Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "$size GB",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        color = if (selected) Color.White else RedBoxTextSecondary
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        if (newDiskFormat == RedBoxDiskFormat.QCOW2)
                            "QCOW2 v3 starts at ~256 KB on any storage, grows dynamically, and supports Live Save/Restore Snapshots."
                        else
                            "Sparse Raw (.img) grows dynamically on ext4/f2fs storage (no internal VM snapshots).",
                        fontSize = 11.sp,
                        color = RedBoxTextMuted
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
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = RedBoxCrimson)
                ) {
                    Text("CREATE DISK", fontWeight = FontWeight.Black, fontSize = 11.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDiskDialog = false }) {
                    Text("CANCEL", color = RedBoxTextSecondary, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
            }
        )
    }

    // Custom RAM Dialog
    if (showCustomRamDialog) {
        AlertDialog(
            onDismissRequest = { showCustomRamDialog = false },
            shape = RoundedCornerShape(22.dp),
            containerColor = RedBoxSurfaceElevated,
            title = {
                Text("Select System Memory", fontWeight = FontWeight.Black, color = RedBoxTextPrimary, fontSize = 18.sp)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        listOf("128 MB", "256 MB", "512 MB"),
                        listOf("1024 MB", "1536 MB", "2048 MB"),
                        listOf("3072 MB", "4096 MB", "6144 MB"),
                        listOf("8192 MB", "12288 MB", "16384 MB")
                    ).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            row.forEach { size ->
                                val selected = ram == size
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable {
                                            ram = size
                                            showCustomRamDialog = false
                                        },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) RedBoxCyan else RedBoxChipBg,
                                    border = BorderStroke(1.dp, if (selected) RedBoxCyan else RedBoxChipBorder)
                                ) {
                                    Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = size,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            color = if (selected) Color.White else RedBoxTextPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCustomRamDialog = false }) {
                    Text("CLOSE", color = RedBoxTextSecondary, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // OS Avatar Logic
    val vmNameLower = name.lowercase()
    val osDrawableId = when {
        "win" in vmNameLower -> R.drawable.redbox_windows_logo
        "linux" in vmNameLower || "ubuntu" in vmNameLower -> R.drawable.redbox_linux_logo
        "android" in vmNameLower -> R.drawable.redbox_android_logo
        else -> null
    }

    Scaffold(
        containerColor = RedBoxBackground,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "EDIT",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 2.sp,
                                color = RedBoxTextPrimary
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "VM",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 2.sp,
                                color = RedBoxCrimson
                            )
                        }
                        Text(
                            text = "${name.ifBlank { vm.name }} · Hardware Tuning",
                            fontSize = 11.sp,
                            color = RedBoxTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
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
                    // Quick Save Button right in the TopAppBar!
                    Button(
                        onClick = { saveCurrentModel() },
                        enabled = name.trim().isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = RedBoxCrimson),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Icon(Icons.Filled.Check, null, modifier = Modifier.size(16.dp), tint = Color.White)
                        Spacer(Modifier.width(6.dp))
                        Text("SAVE", fontWeight = FontWeight.Black, fontSize = 11.sp, letterSpacing = 1.sp)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = RedBoxBackground
                )
            )
        },
        bottomBar = {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                color = RedBoxSurface,
                border = BorderStroke(1.dp, RedBoxCardBorder),
                shadowElevation = 16.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onBack,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, RedBoxCardBorder)
                    ) {
                        Text("CANCEL", color = RedBoxTextSecondary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }

                    Button(
                        onClick = { saveCurrentModel() },
                        enabled = name.trim().isNotEmpty() && storageBusyMessage == null,
                        modifier = Modifier
                            .weight(1.5f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = RedBoxCrimson)
                    ) {
                        Icon(Icons.Filled.Check, null, modifier = Modifier.size(16.dp), tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (storageBusyMessage != null) "FINISHING STORAGE..." else "SAVE CHANGES",
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp,
                            letterSpacing = 1.sp
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            storageBusyMessage?.let { statusMsg ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = RedBoxSurfaceElevated,
                    border = BorderStroke(1.dp, RedBoxCrimson.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = RedBoxCrimson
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
            // ================================================================
            // HERO IDENTITY CARD (NAME & ARCHITECTURE)
            // ================================================================
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = RedBoxSurface,
                border = BorderStroke(1.dp, RedBoxGlassBorderGradient)
            ) {
                Box(
                    modifier = Modifier.background(RedBoxHeroGradient)
                ) {
                    Column(Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(RedBoxIconBoxBg)
                                    .border(1.dp, RedBoxCardBorder, RoundedCornerShape(14.dp))
                            ) {
                                if (osDrawableId != null) {
                                    Image(
                                        painter = painterResource(id = osDrawableId),
                                        contentDescription = "OS",
                                        colorFilter = redBoxOsLogoColorFilter(osDrawableId),
                                        modifier = Modifier.size(24.dp),
                                        contentScale = ContentScale.Fit
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.Computer,
                                        contentDescription = null,
                                        tint = RedBoxCrimson,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }

                            Spacer(Modifier.width(14.dp))

                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "VIRTUAL MACHINE PROFILE",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 2.sp,
                                    color = RedBoxTextSecondary
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "$ram RAM • $cpuCores • $diskInterface",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = RedBoxCyan
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        // VM Name TextField
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Machine Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = RedBoxSurface.copy(alpha = 0.75f),
                                unfocusedContainerColor = RedBoxSurface.copy(alpha = 0.6f),
                                focusedTextColor = RedBoxTextPrimary,
                                unfocusedTextColor = RedBoxTextPrimary,
                                focusedBorderColor = RedBoxCrimson,
                                unfocusedBorderColor = RedBoxCardBorder
                            )
                        )

                        Spacer(Modifier.height(14.dp))

                        // Target Architecture Selector
                        Text("Guest Architecture", fontWeight = FontWeight.Bold, fontSize = 11.sp, color = RedBoxTextSecondary)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf("x86_64", "x86").forEach { arch ->
                                val isSelected = architecture == arch
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { architecture = arch },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isSelected) RedBoxCrimson else RedBoxChipBg,
                                    border = BorderStroke(1.dp, if (isSelected) RedBoxCrimson else RedBoxChipBorder)
                                ) {
                                    Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = arch,
                                            fontWeight = if (isSelected) FontWeight.Black else FontWeight.Bold,
                                            fontSize = 11.sp,
                                            color = if (isSelected) Color.White else RedBoxTextSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ================================================================
            // CATEGORY TABS BAR (Makes editing easy and uncluttered!)
            // ================================================================
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = RedBoxSurface,
                border = BorderStroke(1.dp, RedBoxCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    categories.forEachIndexed { index, (label, icon) ->
                        val selected = selectedCategory == index
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { selectedCategory = index },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) RedBoxCrimson else Color.Transparent
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = label,
                                    tint = if (selected) Color.White else RedBoxTextSecondary,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = label,
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold,
                                    color = if (selected) Color.White else RedBoxTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // ================================================================
            // TAB CONTENT PAGES
            // ================================================================
            AnimatedContent(
                targetState = selectedCategory,
                transitionSpec = {
                    if (targetState > initialState) {
                        (slideInHorizontally(tween(200)) { it / 4 } + fadeIn()).togetherWith(
                            slideOutHorizontally(tween(160)) { -it / 4 } + fadeOut()
                        )
                    } else {
                        (slideInHorizontally(tween(200)) { -it / 4 } + fadeIn()).togetherWith(
                            slideOutHorizontally(tween(160)) { it / 4 } + fadeOut()
                        )
                    }
                },
                label = "EditVMTabs"
            ) { tabIndex ->
                when (tabIndex) {
                    // --------------------------------------------------------
                    // 0. COMPUTE & CPU
                    // --------------------------------------------------------
                    0 -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        // CPU Cores Quick Selector
                        EditSectionCard(title = "CPU Core Allocation", icon = Icons.Filled.Tune, accent = RedBoxCyan) {
                            Text(
                                "Single-socket multi-core topology enabled (6 & 8 cores fully recognized by Windows + auto MTTCG boost):",
                                fontSize = 11.sp,
                                color = RedBoxTextSecondary
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                listOf("1", "2", "4", "6", "8").forEach { count ->
                                    val countText = "$count core${if (count == "1") "" else "s"}"
                                    val isSelected = cpuCores == count || cpuCores == countText
                                    SelectChip(
                                        label = "$count Cores",
                                        selected = isSelected,
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxCyan
                                    ) {
                                        cpuCores = countText
                                        if (count == "6" || count == "8") {
                                            multiThreadedTcg = true
                                            if (tcgCache == "128 MB" || tcgCache == "256 MB") {
                                                tcgCache = "512 MB"
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Memory Allocation Card
                        EditSectionCard(title = "RAM (Guest Memory)", icon = Icons.Filled.Memory, accent = RedBoxPurple) {
                            Text("Allocated memory: $ram", fontSize = 11.sp, color = RedBoxTextSecondary)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                listOf("512 MB", "1024 MB", "2048 MB", "4096 MB").forEach { size ->
                                    SelectChip(
                                        label = size.replace(" MB", "M"),
                                        selected = ram == size,
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxPurple
                                    ) {
                                        ram = size
                                    }
                                }
                                SelectChip(
                                    label = "More...",
                                    selected = ram !in listOf("512 MB", "1024 MB", "2048 MB", "4096 MB"),
                                    modifier = Modifier.weight(1f),
                                    accent = RedBoxPurple
                                ) {
                                    showCustomRamDialog = true
                                }
                            }
                        }

                        // Performance Preset
                        EditSectionCard(title = "Performance Preset", icon = Icons.Filled.Speed, accent = RedBoxCrimson) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                listOf("Compat", "Balanced", "Perf", "Turbo", "Custom").forEach { chipLabel ->
                                    val preset = when (chipLabel) {
                                        "Compat" -> "Compatibility"
                                        "Perf" -> "Performance"
                                        else -> chipLabel
                                    }
                                    SelectChip(
                                        label = chipLabel,
                                        selected = performancePreset == preset,
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxCrimson
                                    ) {
                                        performancePreset = preset
                                        when (preset) {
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
                                                graphicsEngine = "RGE"
                                                usbController = "XHCI"
                                                pointerMode = "Tablet"
                                                disableHpet = false
                                                virtioIoThread = false
                                                bigCorePinning = true
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // CPU Model & Emulated Chipset
                        EditSectionCard(title = "Emulated CPU Model (N270 & Above)", icon = Icons.Filled.Memory, accent = RedBoxCyan) {
                            val selectedCpuSpec = RedBoxCpuCatalog.models.firstOrNull { it.id == cpuModel }
                            Text(
                                text = selectedCpuSpec?.summary ?: "Selected model: $cpuModel",
                                fontSize = 11.sp,
                                color = RedBoxTextSecondary
                            )
                            Spacer(Modifier.height(8.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                RedBoxCpuCatalog.models.chunked(3).forEach { row ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                        row.forEach { spec ->
                                            SelectChip(
                                                label = spec.label,
                                                selected = cpuModel == spec.id,
                                                modifier = Modifier.weight(1f),
                                                accent = RedBoxCyan
                                            ) {
                                                cpuModel = spec.id
                                                performancePreset = "Custom"
                                            }
                                        }
                                        repeat(3 - row.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }

                        // Emulated PC Motherboard Chipset
                        EditSectionCard(title = "PC Chipset Architecture", icon = Icons.Filled.Computer, accent = RedBoxAmber) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                SelectChip(
                                    label = "PC (i440FX)",
                                    selected = machineType == "pc",
                                    modifier = Modifier.weight(1f),
                                    accent = RedBoxAmber
                                ) {
                                    machineType = "pc"
                                    performancePreset = "Custom"
                                }
                                SelectChip(
                                    label = "Q35 (PCIe)",
                                    selected = machineType == "q35",
                                    modifier = Modifier.weight(1f),
                                    accent = RedBoxAmber
                                ) {
                                    machineType = "q35"
                                    if (diskInterface == "IDE") diskInterface = "AHCI"
                                    performancePreset = "Custom"
                                }
                                SelectChip(
                                    label = "ISA PC (Legacy)",
                                    selected = machineType == "isapc",
                                    modifier = Modifier.weight(1f),
                                    accent = RedBoxAmber
                                ) {
                                    machineType = "isapc"
                                    diskInterface = "IDE"
                                    performancePreset = "Custom"
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = when (machineType) {
                                    "q35" -> "Q35: Modern PCIe chipset. Best for Windows 10/11 & Linux."
                                    "isapc" -> "ISA PC: Ancient ISA bus for Windows 95, 3.1 & DOS."
                                    else -> "i440FX: Classic PCI chipset with maximum compatibility."
                                },
                                fontSize = 11.sp,
                                color = RedBoxTextMuted
                            )
                        }

                        // TCG Engine Tuning
                        EditSectionCard(title = "TCG Engine Tuning", icon = Icons.Filled.Terminal, accent = RedBoxStatusOnline) {
                            ToggleRow(
                                title = "Multi-threaded TCG",
                                subtitle = "Distribute emulation across Android CPU threads",
                                checked = multiThreadedTcg,
                                onCheckedChange = {
                                    multiThreadedTcg = it
                                    performancePreset = "Custom"
                                }
                            )

                            HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 8.dp))

                            ToggleRow(
                                title = "Enable KVM Acceleration (Optional)",
                                subtitle = "Uses /dev/kvm if supported; safely falls back to Turbo TCG on standard ARM64 devices",
                                checked = enableKvm,
                                onCheckedChange = {
                                    enableKvm = it
                                    performancePreset = "Custom"
                                }
                            )

                            HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 8.dp))

                            Text("TCG Translation Cache Size:", fontSize = 11.sp, color = RedBoxTextSecondary)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                listOf("128 MB", "256 MB", "512 MB", "1024 MB", "2048 MB").forEach { cache ->
                                    SelectChip(
                                        label = cache.replace(" MB", "M"),
                                        selected = tcgCache == cache,
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxStatusOnline
                                    ) {
                                        tcgCache = cache
                                        performancePreset = "Custom"
                                    }
                                }
                            }

                            HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 8.dp))

                            ToggleRow(
                                title = "Urgent Thread Priority",
                                subtitle = "Prioritize QEMU CPU thread over background Android tasks",
                                checked = highPriority,
                                onCheckedChange = { highPriority = it }
                            )

                            HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 8.dp))

                            ToggleRow(
                                title = "Disable HPET Timer (Faster TCG)",
                                subtitle = "Removes costly HPET MMIO exits on Windows guests (-machine ...,hpet=off)",
                                checked = disableHpet,
                                onCheckedChange = { disableHpet = it; performancePreset = "Custom" }
                            )

                            HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 8.dp))

                            ToggleRow(
                                title = "Big.LITTLE Core Pinning + ADPF",
                                subtitle = "Pins QEMU onto Snapdragon/ARM64 performance cores & keeps clocks boosted",
                                checked = bigCorePinning,
                                onCheckedChange = { bigCorePinning = it; performancePreset = "Custom" }
                            )

                            HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 8.dp))

                            ToggleRow(
                                title = "Dedicated VirtIO Disk IOThread",
                                subtitle = "Offloads VirtIO Block & VirtIO SCSI disk I/O off the main QEMU loop",
                                checked = virtioIoThread,
                                onCheckedChange = { virtioIoThread = it; performancePreset = "Custom" }
                            )
                        }
                    }

                    // --------------------------------------------------------
                    // 1. STORAGE & MEDIA
                    // --------------------------------------------------------
                    1 -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        // Main Hard Disk Card
                        EditSectionCard(title = "Primary Virtual Disk", icon = Icons.Filled.Storage, accent = RedBoxAmber) {
                            if (diskImageName.isNotBlank()) {
                                Surface(
                                    color = Color(0x22FFA000),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, Color(0x44FFA000)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.Storage, null, tint = RedBoxAmber, modifier = Modifier.size(24.dp))
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(diskImageName, color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                            Text("Attached Hard Drive", color = RedBoxTextSecondary, fontSize = 11.sp)
                                        }
                                        IconButton(onClick = {
                                            diskImage = ""
                                            diskImageName = ""
                                        }) {
                                            Icon(Icons.Filled.Close, "Eject", tint = RedBoxTextPrimary, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = { diskPicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = RedBoxAmber)
                                ) {
                                    Icon(Icons.Filled.Folder, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("SELECT DISK", fontSize = 11.sp, fontWeight = FontWeight.Black)
                                }

                                OutlinedButton(
                                    onClick = { showCreateDiskDialog = true },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, RedBoxCardBorder)
                                ) {
                                    Icon(Icons.Filled.Add, null, modifier = Modifier.size(16.dp), tint = RedBoxTextPrimary)
                                    Spacer(Modifier.width(6.dp))
                                    Text("NEW DISK", fontSize = 11.sp, fontWeight = FontWeight.Black, color = RedBoxTextPrimary)
                                }
                            }
                        }

                        // Disk Interface Controller
                        EditSectionCard(title = "Disk Controller Interface", icon = Icons.Filled.Tune, accent = RedBoxCyan) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    SelectChip(
                                        label = "AHCI (SATA)",
                                        selected = diskInterface == "AHCI",
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxCyan
                                    ) { diskInterface = "AHCI" }

                                    SelectChip(
                                        label = "IDE (Legacy)",
                                        selected = diskInterface == "IDE",
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxCyan
                                    ) {
                                        diskInterface = "IDE"
                                        if (machineType == "q35") machineType = "pc"
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    SelectChip(
                                        label = "VirtIO Block",
                                        selected = diskInterface == "VirtIO Block",
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxCyan
                                    ) { diskInterface = "VirtIO Block" }

                                    SelectChip(
                                        label = "VirtIO SCSI (Turbo)",
                                        selected = diskInterface == "VirtIO SCSI",
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxCyan
                                    ) { diskInterface = "VirtIO SCSI" }
                                }
                                SelectChip(
                                    label = "NVMe PCIe SSD (v2.0 · Auto Q35 · Win 10/11 & Linux)",
                                    selected = diskInterface == "NVMe",
                                    modifier = Modifier.fillMaxWidth(),
                                    accent = RedBoxStatusOnline
                                ) {
                                    diskInterface = "NVMe"
                                    machineType = "q35"
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = when (diskInterface) {
                                    "NVMe" -> "NVMe (v2.0): Native PCIe NVMe SSD controller built into Windows 10/11 & modern Linux (no extra driver needed)."
                                    "VirtIO SCSI" -> "VirtIO SCSI: Ultra-fast paravirtualized SCSI bus."
                                    "VirtIO Block" -> "VirtIO Block: High-speed paravirtualized disk."
                                    "IDE" -> "IDE: Native compatibility for Windows 95, 98, XP."
                                    else -> "AHCI: Standard SATA controller for Windows 7, 10, 11 & Linux (aio=threads)."
                                },
                                fontSize = 11.sp,
                                color = RedBoxTextMuted
                            )

                            HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 10.dp))

                            Text("Disk Cache Mode (v1.5):", fontSize = 11.sp, color = RedBoxTextSecondary)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                SelectChip(
                                    label = "Writeback (Safe)",
                                    selected = diskCacheMode == "Writeback",
                                    modifier = Modifier.weight(1f),
                                    accent = RedBoxCyan
                                ) { diskCacheMode = "Writeback" }
                                SelectChip(
                                    label = "Turbo (No-Flush)",
                                    selected = diskCacheMode == "Turbo (No-Flush)",
                                    modifier = Modifier.weight(1f),
                                    accent = RedBoxStatusOnline
                                ) { diskCacheMode = "Turbo (No-Flush)" }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (diskCacheMode == "Turbo (No-Flush)")
                                    "Turbo (No-Flush): 2x–4x faster Windows/Linux installation & boot by skipping host fsync."
                                else
                                    "Writeback: Balanced disk speed with standard flush safety.",
                                fontSize = 10.sp,
                                color = RedBoxTextMuted
                            )
                        }

                        // Installation ISO Media (CD-ROM 1)
                        EditSectionCard(title = "Installation ISO (CD-ROM 1)", icon = Icons.Filled.Album, accent = RedBoxPurple) {
                            if (isoImageName.isNotBlank()) {
                                Surface(
                                    color = Color(0x22B388FF),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, Color(0x44B388FF)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.Album, null, tint = RedBoxPurple, modifier = Modifier.size(24.dp))
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(isoImageName, color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                            Text("Mounted Optical Disc", color = RedBoxTextSecondary, fontSize = 11.sp)
                                        }
                                        IconButton(onClick = {
                                            isoImage = ""
                                            isoImageName = ""
                                        }) {
                                            Icon(Icons.Filled.Close, "Eject", tint = RedBoxTextPrimary, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                            }

                            Button(
                                onClick = { isoPicker.launch(arrayOf("*/*")) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = RedBoxPurple)
                            ) {
                                Icon(Icons.Filled.Folder, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (isoImageName.isNotBlank()) "CHANGE ISO IMAGE" else "MOUNT ISO IMAGE", fontSize = 11.sp, fontWeight = FontWeight.Black)
                            }
                        }

                        // Driver ISO (CD-ROM 2 / VirtIO Drivers)
                        EditSectionCard(title = "VirtIO Driver ISO (CD-ROM 2)", icon = Icons.Filled.DeveloperBoard, accent = RedBoxCyan) {
                            if (driverIsoImageName.isNotBlank()) {
                                Surface(
                                    color = RedBoxCyanGlow,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, RedBoxCyan.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.DeveloperBoard, null, tint = RedBoxCyan, modifier = Modifier.size(24.dp))
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(driverIsoImageName, color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                            Text("VirtIO Driver Disc", color = RedBoxTextSecondary, fontSize = 11.sp)
                                        }
                                        IconButton(onClick = {
                                            driverIsoImage = ""
                                            driverIsoImageName = ""
                                        }) {
                                            Icon(Icons.Filled.Close, "Eject", tint = RedBoxTextPrimary, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                            }

                            Button(
                                onClick = { driverIsoPicker.launch(arrayOf("*/*")) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF007585))
                            ) {
                                Icon(Icons.Filled.Folder, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (driverIsoImageName.isNotBlank()) "CHANGE DRIVER ISO" else "SELECT VIRTIO DRIVERS ISO", fontSize = 11.sp, fontWeight = FontWeight.Black)
                            }
                        }

                        // Shared Storage Options
                        EditSectionCard(title = "Host File Sharing & Second Drive", icon = Icons.Filled.Share, accent = RedBoxStatusOnline) {
                            ToggleRow(
                                title = "RedBox Shared Folder (FAT)",
                                subtitle = "Exports files from Android to a virtual FAT drive inside Windows",
                                checked = sharedFolderEnabled,
                                onCheckedChange = { sharedFolderEnabled = it }
                            )

                            if (sharedFolderEnabled) {
                                Spacer(Modifier.height(8.dp))
                                Text("Shared Folder Transport (v2.0):", fontSize = 11.sp, color = RedBoxTextSecondary)
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    SelectChip(
                                        label = "VVFAT (Win/DOS)",
                                        selected = sharedFolderMode != "VirtIO-9P",
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxStatusOnline
                                    ) { sharedFolderMode = "VVFAT" }
                                    SelectChip(
                                        label = "VirtIO-9P (Linux Live)",
                                        selected = sharedFolderMode == "VirtIO-9P",
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxCyan
                                    ) { sharedFolderMode = "VirtIO-9P" }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = if (sharedFolderMode == "VirtIO-9P")
                                        "Live read/write folder for Linux guests: mount -t 9p -o trans=virtio redbox_share /mnt"
                                    else
                                        "Virtual FAT drive visible inside Windows & MS-DOS without extra drivers.",
                                    fontSize = 10.sp,
                                    color = RedBoxTextMuted
                                )
                                Spacer(Modifier.height(8.dp))
                                Button(
                                    onClick = { sharedFolderFilePicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF144D31))
                                ) {
                                    Icon(Icons.Filled.Add, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("IMPORT FILE TO SHARED FOLDER", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 10.dp))

                            Text("Secondary Hard Disk Image:", fontSize = 11.sp, color = RedBoxTextSecondary)
                            Spacer(Modifier.height(6.dp))
                            if (sharedDiskImageName.isNotBlank()) {
                                Text(sharedDiskImageName, color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                Spacer(Modifier.height(6.dp))
                            }
                            Button(
                                onClick = { sharedDiskPicker.launch(arrayOf("*/*")) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF233045))
                            ) {
                                Icon(Icons.Filled.Storage, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (sharedDiskImageName.isNotBlank()) "CHANGE SECONDARY DRIVE" else "ATTACH SECONDARY DRIVE", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }

                            HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 10.dp))

                            Text("Virtual USB Flash Drive (v1.5):", fontSize = 11.sp, color = RedBoxTextSecondary)
                            Spacer(Modifier.height(6.dp))
                            if (usbDriveImageName.isNotBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Text(usbDriveImageName, color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { usbDriveImage = ""; usbDriveImageName = "" }) {
                                        Icon(Icons.Filled.Close, "Eject USB", tint = RedBoxTextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                            Button(
                                onClick = { usbDrivePicker.launch(arrayOf("*/*")) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F3B4D))
                            ) {
                                Icon(Icons.Filled.Usb, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (usbDriveImageName.isNotBlank()) "CHANGE USB FLASH DRIVE" else "ATTACH VIRTUAL USB DRIVE", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }

                            HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 10.dp))

                            Text("Virtual Floppy Drive A: (v2.0):", fontSize = 11.sp, color = RedBoxTextSecondary)
                            Spacer(Modifier.height(6.dp))
                            if (floppyImageName.isNotBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Text(floppyImageName, color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { floppyImage = ""; floppyImageName = "" }) {
                                        Icon(Icons.Filled.Close, "Eject Floppy", tint = RedBoxTextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                            Button(
                                onClick = { floppyPicker.launch(arrayOf("*/*")) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3E2D4C))
                            ) {
                                Icon(Icons.Filled.Save, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (floppyImageName.isNotBlank()) "CHANGE FLOPPY IMAGE (A:)" else "ATTACH FLOPPY IMAGE (A:)", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // --------------------------------------------------------
                    // 2. DISPLAY & AUDIO
                    // --------------------------------------------------------
                    2 -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        // Display Adapter Card
                        EditSectionCard(title = "Emulated Graphics Adapter", icon = Icons.Filled.Tv, accent = RedBoxPurple) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(
                                    listOf("Standard VGA", "Bochs Display"),
                                    listOf("VirtIO VGA", "VirtIO GPU (PCI)"),
                                    listOf("VMware SVGA-II", "QXL VGA"),
                                    listOf("Cirrus VGA")
                                ).forEach { row ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        row.forEach { adapter ->
                                            SelectChip(
                                                label = adapter,
                                                selected = displayAdapter == adapter,
                                                modifier = Modifier.weight(1f),
                                                accent = RedBoxPurple
                                            ) {
                                                displayAdapter = adapter
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = when (displayAdapter) {
                                    "VirtIO VGA" -> "VirtIO VGA: High performance GPU adapter. Supports VirGL 3D & VirtIO-Win WDDM driver."
                                    "VirtIO GPU (PCI)" -> "VirtIO GPU (PCI): Pure PCIe VirtIO GPU for UEFI/Q35 Windows 10/11 & Linux with VirGL 3D support."
                                    "VMware SVGA-II" -> "VMware SVGA-II: Crisp SVGA-II adapter with fast 2D blitting and broad driver support."
                                    "QXL VGA" -> "QXL VGA: High-res SPICE paravirtualized display adapter."
                                    "Bochs Display" -> "Bochs: Lightweight VBE adapter supporting arbitrary screen resolutions."
                                    "Cirrus VGA" -> "Cirrus: Recommended for older Windows 95, 98, and NT."
                                    else -> "Standard VGA: Default VESA graphics device compatible with all operating systems."
                                },
                                fontSize = 11.sp,
                                color = RedBoxTextMuted
                            )

                            HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 10.dp))

                            Text("EDID Display Resolution (v1.5):", fontSize = 11.sp, color = RedBoxTextSecondary)
                            Spacer(Modifier.height(6.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(
                                    listOf("Auto", "800x600", "1024x768"),
                                    listOf("1280x720", "1366x768", "1920x1080")
                                ).forEach { row ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                        row.forEach { res ->
                                            SelectChip(
                                                label = res,
                                                selected = displayResolution == res,
                                                modifier = Modifier.weight(1f),
                                                accent = RedBoxCyan
                                            ) { displayResolution = res }
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            Text("Video RAM (VRAM):", fontSize = 11.sp, color = RedBoxTextSecondary)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                listOf(16, 32, 64).forEach { mb ->
                                    SelectChip(
                                        label = "$mb MB",
                                        selected = vramMb == mb,
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxPurple
                                    ) { vramMb = mb }
                                }
                            }

                            if (displayAdapter == "VirtIO VGA" || displayAdapter == "VirtIO GPU (PCI)") {
                                HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 10.dp))
                                ToggleRow(
                                    title = "VirGL 3D Hardware Acceleration",
                                    subtitle = "Routes OpenGL guest calls to Android GPU via libvirglrenderer. Mount VirtIO-Win ISO for Windows GPU drivers.",
                                    checked = threeDAcceleration,
                                    onCheckedChange = { threeDAcceleration = it }
                                )
                            }
                        }

                        // Graphics Engine (Display Backend)
                        EditSectionCard(title = "Graphics Engine (Display Backend)", icon = Icons.Filled.Tv, accent = RedBoxPurple) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                SelectChip(
                                    label = "RGE v3.0 GPU (GLES 3.0)",
                                    selected = graphicsEngine == "RGE",
                                    modifier = Modifier.weight(1f),
                                    accent = RedBoxPurple
                                ) { graphicsEngine = "RGE" }

                                SelectChip(
                                    label = "SDL (Legacy)",
                                    selected = graphicsEngine == "SDL",
                                    modifier = Modifier.weight(1f),
                                    accent = RedBoxPurple
                                ) { graphicsEngine = "SDL" }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = if (graphicsEngine == "RGE")
                                    "RGE v3.0 GPU: Native OpenGL ES 3.0 dirty-rect upload, zero-CPU BGRX swizzle & live GLSL shaders (with NEON fallback)."
                                else
                                    "SDL: Standard SDL2 surface display backend for legacy compatibility (also auto-used for VirGL 3D).",
                                fontSize = 11.sp,
                                color = RedBoxTextMuted
                            )
                        }

                        // Sound Card Card
                        EditSectionCard(title = "Emulated Sound Card", icon = Icons.Filled.VolumeUp, accent = RedBoxCyan) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    SelectChip(
                                        label = "Intel HDA",
                                        selected = soundCard == "Intel HDA",
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxCyan
                                    ) { soundCard = "Intel HDA" }

                                    SelectChip(
                                        label = "VirtIO Sound (v1.5)",
                                        selected = soundCard == "VirtIO Sound",
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxCyan
                                    ) { soundCard = "VirtIO Sound" }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    SelectChip(
                                        label = "AC97",
                                        selected = soundCard == "AC97",
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxCyan
                                    ) { soundCard = "AC97" }

                                    SelectChip(
                                        label = "Sound Blaster 16",
                                        selected = soundCard == "Sound Blaster 16",
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxCyan
                                    ) { soundCard = "Sound Blaster 16" }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    SelectChip(
                                        label = "Ensoniq ES1370 (v2.0)",
                                        selected = soundCard == "Ensoniq ES1370",
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxCyan
                                    ) { soundCard = "Ensoniq ES1370" }

                                    SelectChip(
                                        label = "USB Audio (v2.0)",
                                        selected = soundCard == "USB Audio",
                                        modifier = Modifier.weight(1f),
                                        accent = RedBoxCyan
                                    ) { soundCard = "USB Audio" }
                                }
                                SelectChip(
                                    label = "None (Max Speed)",
                                    selected = soundCard == "None (Max Speed)",
                                    modifier = Modifier.fillMaxWidth(),
                                    accent = RedBoxStatusOnline
                                ) { soundCard = "None (Max Speed)" }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = when (soundCard) {
                                    "None (Max Speed)" -> "No audio hardware: eliminates audio DMA overhead for max FPS."
                                    "VirtIO Sound" -> "VirtIO Sound (v1.5): Ultra-low overhead paravirtualized audio for Linux & Win+VirtIO."
                                    "Ensoniq ES1370" -> "Ensoniq ES1370 (v2.0): Classic PCI sound card built into Windows 98, 2000 & XP."
                                    "USB Audio" -> "USB Audio (v2.0): Plug-and-play USB audio speaker device for modern Windows/Linux."
                                    "AC97" -> "AC97: Broad legacy audio support for Windows XP & 2000."
                                    "Sound Blaster 16" -> "SB16: Essential for classic DOS games & Windows 95/98."
                                    else -> "Intel HDA (Playback-Only hda-output in v1.5): Clean HD audio with zero mic capture overhead."
                                },
                                fontSize = 11.sp,
                                color = RedBoxTextMuted
                            )
                        }
                    }

                    // --------------------------------------------------------
                    // 3. SYSTEM, NETWORK & ADVANCED
                    // --------------------------------------------------------
                    3 -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        // Boot & Firmware
                        EditSectionCard(title = "Firmware & Boot Priority", icon = Icons.Filled.SettingsSuggest, accent = RedBoxAmber) {
                            Text("Boot Priority Order:", fontSize = 11.sp, color = RedBoxTextSecondary)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                SelectChip(
                                    label = "Hard Disk First",
                                    selected = bootPriority == "Hard Disk First",
                                    modifier = Modifier.weight(1f),
                                    accent = RedBoxAmber
                                ) { bootPriority = "Hard Disk First" }

                                SelectChip(
                                    label = "CD/DVD ISO First",
                                    selected = bootPriority == "CD/DVD ISO First",
                                    modifier = Modifier.weight(1f),
                                    accent = RedBoxAmber
                                ) { bootPriority = "CD/DVD ISO First" }
                            }

                            HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 10.dp))

                            Text("Firmware Mode:", fontSize = 11.sp, color = RedBoxTextSecondary)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                SelectChip(
                                    label = "Legacy BIOS (SeaBIOS)",
                                    selected = firmwareMode == "Legacy BIOS",
                                    modifier = Modifier.weight(1f),
                                    accent = RedBoxAmber
                                ) { firmwareMode = "Legacy BIOS" }

                                SelectChip(
                                    label = "UEFI (EDK2)",
                                    selected = firmwareMode == "UEFI (EDK2)",
                                    modifier = Modifier.weight(1f),
                                    accent = RedBoxAmber
                                ) { firmwareMode = "UEFI (EDK2)" }
                            }

                            HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 10.dp))

                            ToggleRow(
                                title = "BIOS Boot Menu (v1.5)",
                                subtitle = "Shows SeaBIOS Esc boot picker (-boot menu=on) to choose Disk, CD-ROM, or USB",
                                checked = bootMenu,
                                onCheckedChange = { bootMenu = it }
                            )

                            HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 8.dp))

                            ToggleRow(
                                title = "VirtIO Memory Balloon (v1.5)",
                                subtitle = "Allows Linux/VirtIO guests to return unused RAM pages back to Android",
                                checked = virtioBalloon,
                                onCheckedChange = { virtioBalloon = it }
                            )

                            HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 8.dp))

                            ToggleRow(
                                title = "Sandbox Mode · Throwaway Boot (v2.0)",
                                subtitle = "Boots with QEMU -snapshot: all disk writes are discarded automatically on shutdown",
                                checked = sandboxMode,
                                onCheckedChange = { sandboxMode = it }
                            )
                        }

                        // Network Interface Card
                        EditSectionCard(title = "Virtual Networking (NAT)", icon = Icons.Filled.Wifi, accent = RedBoxStatusOnline) {
                            ToggleRow(
                                title = "Enable Network Adapter",
                                subtitle = "User-mode SLIRP NAT connection sharing your device internet",
                                checked = networkEnabled,
                                onCheckedChange = { networkEnabled = it }
                            )

                            if (networkEnabled) {
                                Spacer(Modifier.height(10.dp))
                                Text("Virtual NIC Device:", fontSize = 11.sp, color = RedBoxTextSecondary)
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                        listOf("Realtek RTL8139", "Intel E1000", "Intel E1000E").forEach { nic ->
                                            SelectChip(
                                                label = nic.replace("Realtek ", "").replace("Intel ", ""),
                                                selected = networkAdapter == nic,
                                                modifier = Modifier.weight(1f),
                                                accent = RedBoxStatusOnline
                                            ) { networkAdapter = nic }
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                        listOf("AMD PCnet", "VirtIO Network", "NE2000 (PCI)").forEach { nic ->
                                            SelectChip(
                                                label = when (nic) {
                                                    "VirtIO Network" -> "VirtIO"
                                                    "NE2000 (PCI)" -> "NE2000"
                                                    else -> nic
                                                },
                                                selected = networkAdapter == nic,
                                                modifier = Modifier.weight(1f),
                                                accent = RedBoxStatusOnline
                                            ) { networkAdapter = nic }
                                        }
                                    }
                                }

                                HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 10.dp))
                                Text("SLIRP Port Forwarding (hostfwd):", fontSize = 11.sp, color = RedBoxTextSecondary)
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = portForwards,
                                    onValueChange = { portForwards = it },
                                    label = { Text("e.g. tcp:2222-22,tcp:8080-80") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = RedBoxTextPrimary,
                                        unfocusedTextColor = RedBoxTextPrimary,
                                        focusedBorderColor = RedBoxStatusOnline,
                                        unfocusedBorderColor = RedBoxCardBorder
                                    )
                                )
                                Spacer(Modifier.height(4.dp))
                                Text("Format: proto:hostPort-guestPort (hostPort ≥ 1024). Comma-separated.", fontSize = 10.sp, color = RedBoxTextMuted)
                            }
                        }

                        // USB Controller & Touch Input
                        EditSectionCard(title = "USB Controller & Touch Input", icon = Icons.Filled.TouchApp, accent = RedBoxPurple) {
                            Text("USB Host Controller:", fontSize = 11.sp, color = RedBoxTextSecondary)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                SelectChip(
                                    label = "XHCI USB 3.0 (Fast)",
                                    selected = usbController == "XHCI",
                                    modifier = Modifier.weight(1f),
                                    accent = RedBoxPurple
                                ) { usbController = "XHCI" }
                                SelectChip(
                                    label = "UHCI Legacy (Win98/7)",
                                    selected = usbController == "UHCI",
                                    modifier = Modifier.weight(1f),
                                    accent = RedBoxPurple
                                ) { usbController = "UHCI" }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (usbController == "XHCI")
                                    "Event-driven USB 3.0 removes 1,000 Hz polling overhead (best for Win 8/10/11 & Linux)."
                                else
                                    "Classic USB 1.1 UHCI for Windows 98, 2000, XP & Windows 7 SP1 compatibility.",
                                fontSize = 10.sp,
                                color = RedBoxTextMuted
                            )

                            HorizontalDivider(color = RedBoxDivider, modifier = Modifier.padding(vertical = 10.dp))

                            Text("Pointer Device:", fontSize = 11.sp, color = RedBoxTextSecondary)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                SelectChip(
                                    label = "Direct Touch + Trackpad",
                                    selected = pointerMode == "Tablet",
                                    modifier = Modifier.weight(1f),
                                    accent = RedBoxPurple
                                ) { pointerMode = "Tablet" }
                                SelectChip(
                                    label = "Trackpad Only",
                                    selected = pointerMode == "Mouse",
                                    modifier = Modifier.weight(1f),
                                    accent = RedBoxPurple
                                ) { pointerMode = "Mouse" }
                            }
                        }

                        // Guest Date / RTC
                        EditSectionCard(title = "Guest RTC / BIOS Date", icon = Icons.Filled.Schedule, accent = RedBoxCyan) {
                            OutlinedTextField(
                                value = biosDate,
                                onValueChange = { biosDate = it },
                                label = { Text("Date (e.g. 2005-01-01 or Default)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = RedBoxTextPrimary,
                                    unfocusedTextColor = RedBoxTextPrimary,
                                    focusedBorderColor = RedBoxCyan,
                                    unfocusedBorderColor = RedBoxCardBorder
                                )
                            )
                            Spacer(Modifier.height(4.dp))
                            Text("Overrides the virtual clock. Helpful for installing legacy Windows versions.", fontSize = 10.sp, color = RedBoxTextMuted)
                        }

                        // Advanced QEMU Parameters
                        EditSectionCard(title = "Custom QEMU Parameters", icon = Icons.Filled.Code, accent = RedBoxCrimson) {
                            OutlinedTextField(
                                value = qemuParams,
                                onValueChange = { qemuParams = it },
                                label = { Text("Extra command line arguments (e.g. -usb -device ...)") },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = RedBoxTextPrimary,
                                    unfocusedTextColor = RedBoxTextPrimary,
                                    focusedBorderColor = RedBoxCrimson,
                                    unfocusedBorderColor = RedBoxCardBorder
                                )
                            )
                            if (qemuParams.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                TextButton(onClick = { qemuParams = "" }) {
                                    Text("CLEAR ARGUMENTS", color = RedBoxCrimson, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

// ============================================================================
// MODULAR REUSABLE UI COMPONENTS FOR EDIT VM
// ============================================================================

@Composable
private fun EditSectionCard(
    title: String,
    icon: ImageVector,
    accent: Color,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = RedBoxSurface,
        border = BorderStroke(1.dp, RedBoxCardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Black,
                    color = RedBoxTextPrimary,
                    letterSpacing = 0.5.sp
                )
            }
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
private fun SelectChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    accent: Color = RedBoxCrimson,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) accent else RedBoxChipBg,
        border = BorderStroke(1.dp, if (selected) accent else RedBoxChipBorder)
    ) {
        Box(
            modifier = Modifier.padding(vertical = 9.dp, horizontal = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold,
                color = if (selected) Color.White else RedBoxTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = RedBoxTextPrimary)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, fontSize = 11.sp, color = RedBoxTextSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = RedBoxCrimson,
                uncheckedThumbColor = RedBoxTextSecondary,
                uncheckedTrackColor = RedBoxChipBg
            )
        )
    }
}
