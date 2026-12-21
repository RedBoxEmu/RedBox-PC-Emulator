package com.rimvydop.redboxpcemulator

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rimvydop.redboxpcemulator.ui.theme.*

// ============================================================================
// RedBox v2.0.0 — Startup "What's New" Persistence & Dialog
// ============================================================================

object RedBoxWhatsNewPrefs {
    private const val PREFS_NAME = "redbox_whats_new_prefs"
    private const val KEY_HIDE_V200 = "hide_whats_new_v2_0_0"

    fun shouldShowOnStartup(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return !prefs.getBoolean(KEY_HIDE_V200, false)
    }

    fun setDontShowAgain(context: Context, hide: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_HIDE_V200, hide).apply()
    }
}

data class RedBoxChangelogItem(
    val badge: String,
    val title: String,
    val detail: String
)

object RedBoxWhatsNewCatalog {
    const val VERSION_TITLE = "What's New in RedBox v2.0.0"
    const val EDITION_SUBTITLE = "Master Edition · QEMU 11.1.1 · RGE v3.0 GPU · Liquid Glass UI"

    val highlights: List<RedBoxChangelogItem> = listOf(
        RedBoxChangelogItem(
            badge = "RAM FIX",
            title = "Full 4 GB+ Guest RAM Unlocked",
            detail = "Fixed MemoryGuard clamping that cut 4 GB Windows VMs down to 2 GB. 6–8 GB devices now pass full 4096 MB (and 12 GB+ pass 8192 MB) cleanly into Windows & Linux."
        ),
        RedBoxChangelogItem(
            badge = "GPU",
            title = "RGE v3.0 OpenGL ES GPU + VirGL 3D Fix",
            detail = "Hardened 4-tier EGL/GLES 3.0+2.0 host GPU init, fixed VirGL 3D SurfaceView routing, and added VirtIO GPU (PCI) + VirtIO-Win WDDM driver guidance."
        ),
        RedBoxChangelogItem(
            badge = "NVMe",
            title = "Native PCIe NVMe SSD Detection Fixed",
            detail = "NVMe now auto-enables Q35 PCIe chipset with compact 4-queue MSI-X so SeaBIOS, EDK2 UEFI, Windows 10/11 & Linux detect NVMe drives immediately."
        ),
        RedBoxChangelogItem(
            badge = "KVM / TCG",
            title = "Optional KVM + Turbo TCG Optimization",
            detail = "Added optional KVM toggle (/dev/kvm with safe automatic TCG fallback), -overcommit mem-lock=off, 16 MB QCOW2 L2 cache & larger JIT budgets."
        ),
        RedBoxChangelogItem(
            badge = "HUB",
            title = "News (NativeBox), Compatibility DB (RCD) & Preconfigured VM Market",
            detail = "Browse official News & NativeBox updates, check verified OS/game ratings in RCD, and add tuned Preconfigured VMs in 1 tap."
        ),
        RedBoxChangelogItem(
            badge = "UI / PACK 2",
            title = "Theme Pack 2 (New Themes + Icons), Upgraded Setup & Clean 7-Button Toolbar",
            detail = "4 new Theme Pack 2 themes with custom UI icons, redesigned 3-step Setup, upgraded Settings Control Center, and streamlined Keys/HUD/Settings/Logs/Rec/Stop/Hide toolbar."
        )
    )
}

@Composable
fun RedBoxWhatsNewDialog(
    showDontShowCheckbox: Boolean,
    initialDontShow: Boolean = false,
    onDismiss: (dontShowAgain: Boolean) -> Unit
) {
    var dontShowChecked by remember { mutableStateOf(initialDontShow) }
    val accent = RedBoxCrimson

    Dialog(
        onDismissRequest = { onDismiss(dontShowChecked) },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 24.dp)
                .widthIn(max = 520.dp),
            shape = RoundedCornerShape(28.dp),
            color = RedBoxSurface,
            border = BorderStroke(1.2.dp, RedBoxLiquidGlassRimBrush),
            shadowElevation = 24.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(RedBoxLiquidGlassSpecularBrush)
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Brush.linearGradient(listOf(accent, RedBoxCyan))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.NewReleases,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = RedBoxWhatsNewCatalog.VERSION_TITLE,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = RedBoxTextPrimary
                        )
                        Text(
                            text = RedBoxWhatsNewCatalog.EDITION_SUBTITLE,
                            fontSize = 11.sp,
                            color = RedBoxCyan,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    IconButton(onClick = { onDismiss(dontShowChecked) }) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = RedBoxTextSecondary)
                    }
                }

                Spacer(Modifier.height(14.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    RedBoxWhatsNewCatalog.highlights.forEach { item ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = RedBoxCardBg,
                            border = BorderStroke(1.dp, RedBoxCardBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = accent.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = item.badge,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = accent
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = RedBoxTextPrimary
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = item.detail,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp,
                                        color = RedBoxTextSecondary
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                if (showDontShowCheckbox) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { dontShowChecked = !dontShowChecked }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = dontShowChecked,
                            onCheckedChange = { dontShowChecked = it }
                        )
                        Text(
                            text = "Don't show again",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = RedBoxTextPrimary
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }

                Button(
                    onClick = { onDismiss(dontShowChecked) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White)
                ) {
                    Text("Awesome, Let's Go!", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }
    }
}

// ============================================================================
// RedBox v2.0.0 — News & Announcements Hub (Featuring NativeBox Promotion)
// ============================================================================

enum class RedBoxNewsCategory(val label: String) {
    ALL("All"),
    RELEASE("Release"),
    PARTNER("Partner"),
    ENGINE("Engine"),
    GUIDE("Guide")
}

data class RedBoxNewsArticle(
    val id: String,
    val title: String,
    val subtitle: String,
    val body: String,
    val date: String,
    val category: RedBoxNewsCategory,
    val badge: String,
    val isPinned: Boolean = false,
    val isPartnerPromo: Boolean = false,
    val ctaLabel: String? = null,
    val ctaUrl: String? = null
)

object RedBoxNewsCatalog {
    val articles: List<RedBoxNewsArticle> = listOf(
        RedBoxNewsArticle(
            id = "news_nativebox_promo",
            title = "Discover NativeBox — Partner Spotlight",
            subtitle = "Official Community Partner · High-Speed Android PC & Native App Runtime",
            body = "Looking for even more ways to run PC apps and games alongside RedBox PC Emulator? Check out NativeBox! Built for mobile power users who love desktop performance on Android, NativeBox complements RedBox's full QEMU x86_64 virtualization with lightweight native execution and streamlined PC workflows.",
            date = "Featured Partner",
            category = RedBoxNewsCategory.PARTNER,
            badge = "NATIVEBOX PROMO",
            isPinned = true,
            isPartnerPromo = true,
            ctaLabel = "Explore NativeBox",
            ctaUrl = "https://github.com/Rimvydop/RedBox-PC-Emulator"
        ),
        RedBoxNewsArticle(
            id = "news_v200_master_release",
            title = "RedBox v2.0.0 Master Edition is Here!",
            subtitle = "Full 4 GB+ RAM Fix · RGE v3.0 GPU · NVMe Q35 · Optional KVM · Theme Pack 2",
            body = "Our largest update ever fixes Windows 2 GB vs 4 GB RAM reporting, resolves NVMe SSD detection with automatic Q35 PCIe promotion, hardens RGE v3.0 OpenGL ES + VirGL 3D GPU activation, adds optional KVM acceleration with safe TCG fallback, introduces Theme Pack 2 with custom icon sets, and launches the RedBox Compatibility Database (RCD) & Preconfigured VM Market.",
            date = "v2.0.0 Release",
            category = RedBoxNewsCategory.RELEASE,
            badge = "MAJOR UPDATE",
            isPinned = true
        ),
        RedBoxNewsArticle(
            id = "news_gpu_windows_guide",
            title = "Getting the Most Out of RGE v3.0 GPU & VirtIO GPU Drivers",
            subtitle = "Host Adreno/Mali GPU acceleration + Windows VirtIO-Win WDDM drivers",
            body = "RGE v3.0 automatically renders your VM using your phone or tablet's Adreno/Mali OpenGL ES GPU with zero-CPU BGRX shaders and dirty-rectangle uploads. For Windows 10/11 guests to recognize a VirtIO GPU in Device Manager, choose VirtIO VGA or VirtIO GPU (PCI) and mount the VirtIO-Win Drivers ISO from VM Market.",
            date = "Graphics Engine",
            category = RedBoxNewsCategory.ENGINE,
            badge = "RGE v3.0 GPU"
        ),
        RedBoxNewsArticle(
            id = "news_rcd_launch",
            title = "Introducing RedBox Compatibility Database (RCD)",
            subtitle = "Community-verified settings for Windows, Linux, Retro OSes & classic PC apps",
            body = "Not sure whether to pick Q35 + NVMe, AHCI, or IDE for Windows 11, Windows 7, XP, Ubuntu, or ReactOS? Open the new RedBox Compatibility Database (RCD) from Home or Settings to browse tested Platinum/Playable profiles and create an optimal VM in one tap.",
            date = "Community Hub",
            category = RedBoxNewsCategory.GUIDE,
            badge = "NEW FEATURE"
        ),
        RedBoxNewsArticle(
            id = "news_qcow2_disk_studio",
            title = "Pro Tip: Use QCOW2 v3 for Live Snapshots & Instant Sparse Disks",
            subtitle = "256 KB on disk for a 64 GB drive + 16 MB L2 metadata cache",
            body = "Create disks in QCOW2 v3 inside RedBox Disk Studio so you can save/restore Live VM Snapshots anytime, boot in ephemeral Sandbox Mode (-snapshot), and benefit from v2.0.0's 16 MB L2 cache acceleration. Ask RedBox AI v3 for the full QCOW2/IMG import tutorial!",
            date = "Storage Guide",
            category = RedBoxNewsCategory.GUIDE,
            badge = "DISK STUDIO"
        )
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RedBoxNewsScreen(
    onBack: () -> Unit,
    onOpenRcd: () -> Unit = {},
    onOpenAiTutorial: () -> Unit = {}
) {
    val context = LocalContext.current
    var selectedCategory by remember { mutableStateOf(RedBoxNewsCategory.ALL) }

    val filtered = remember(selectedCategory) {
        if (selectedCategory == RedBoxNewsCategory.ALL) {
            RedBoxNewsCatalog.articles
        } else {
            RedBoxNewsCatalog.articles.filter { it.category == selectedCategory }
        }
    }

    Scaffold(
        containerColor = RedBoxBackground,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "News & Announcements",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp,
                            color = RedBoxTextPrimary
                        )
                        Text(
                            text = "RedBox v2.0.0 Updates & NativeBox Spotlight",
                            fontSize = 11.sp,
                            color = RedBoxTextSecondary
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = RedBoxTextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = RedBoxBackground)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RedBoxNewsCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                        )
                    }
                }
            }

            items(filtered, key = { it.id }) { article ->
                val isPromo = article.isPartnerPromo
                val accentColor = when {
                    isPromo -> RedBoxCyan
                    article.category == RedBoxNewsCategory.RELEASE -> RedBoxCrimson
                    article.category == RedBoxNewsCategory.ENGINE -> RedBoxPurple
                    else -> RedBoxStatusOnline
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = RedBoxCardBg,
                    border = BorderStroke(
                        width = if (isPromo) 1.5.dp else 1.dp,
                        color = if (isPromo) accentColor.copy(alpha = 0.65f) else RedBoxCardBorder
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (isPromo) {
                                    Brush.linearGradient(
                                        listOf(
                                            RedBoxCyan.copy(alpha = 0.14f),
                                            RedBoxPurple.copy(alpha = 0.10f),
                                            Color.Transparent
                                        )
                                    )
                                } else {
                                    Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                                }
                            )
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = accentColor.copy(alpha = 0.18f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (isPromo) Icons.Filled.RocketLaunch else Icons.Filled.Campaign,
                                        contentDescription = null,
                                        tint = accentColor,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = article.badge,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = accentColor
                                    )
                                }
                            }
                            Text(
                                text = article.date,
                                fontSize = 11.sp,
                                color = RedBoxTextMuted,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = article.title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = RedBoxTextPrimary
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = article.subtitle,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = accentColor
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = article.body,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = RedBoxTextSecondary
                        )

                        if (article.ctaLabel != null && article.ctaUrl != null) {
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    try {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(article.ctaUrl)))
                                    } catch (_: Throwable) {
                                        Toast.makeText(context, "Unable to open link on this device", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = Color.Black)
                            ) {
                                Icon(Icons.Filled.OpenInNew, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(article.ctaLabel, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        } else if (article.id == "news_rcd_launch") {
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = onOpenRcd,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Filled.Verified, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open Compatibility Database (RCD)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        } else if (article.id == "news_qcow2_disk_studio") {
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = onOpenAiTutorial,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open RedBox AI Disk Import Tutorial", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

// ============================================================================
// RedBox v2.0.0 — RedBox Compatibility Database (RCD)
// ============================================================================

enum class RcdRating(val label: String, val badgeColorHex: Long) {
    PLATINUM("Platinum", 0xFF00E676),
    PLAYABLE("Playable", 0xFF00E5FF),
    TWEAKS("Tweaks Needed", 0xFFFFB300)
}

enum class RcdCategory(val label: String) {
    ALL("All"),
    WINDOWS("Windows"),
    LINUX("Linux"),
    RETRO("Retro OS"),
    APPS_GAMES("Apps & Games")
}

data class RcdEntry(
    val id: String,
    val name: String,
    val category: RcdCategory,
    val rating: RcdRating,
    val minHostRamGb: Int,
    val recommendedRam: String,
    val recommendedCores: String,
    val cpuModel: String,
    val machineType: String,
    val diskInterface: String,
    val displayAdapter: String,
    val soundCard: String,
    val networkAdapter: String,
    val firmwareMode: String = "Legacy BIOS",
    val usbController: String = "XHCI",
    val notes: String
) {
    fun toOptimalVmModel(): VMModel {
        val isLegacy = diskInterface == "IDE"
        return VMModel(
            name = "$name (RCD)",
            architecture = if (recommendedRam == "128 MB" || recommendedRam == "256 MB" || name.contains("XP") || name.contains("98") || name.contains("95") || name.contains("DOS")) "x86" else "x86_64",
            ram = recommendedRam,
            cpuCores = recommendedCores,
            diskImage = "",
            diskImageName = "",
            isoImage = "",
            isoImageName = "",
            performancePreset = if (isLegacy) "Compatibility" else "Performance",
            cpuModel = cpuModel,
            tcgCache = if (minHostRamGb >= 6) "512 MB" else "256 MB",
            multiThreadedTcg = recommendedCores != "1 core",
            machineType = if (diskInterface == "NVMe") "q35" else machineType,
            diskInterface = diskInterface,
            displayAdapter = displayAdapter,
            graphicsEngine = "RGE",
            networkEnabled = true,
            networkAdapter = networkAdapter,
            soundCard = soundCard,
            firmwareMode = firmwareMode,
            usbController = usbController,
            pointerMode = if (isLegacy && !name.contains("XP")) "Mouse" else "Tablet",
            disableHpet = category == RcdCategory.LINUX || isLegacy,
            diskCacheMode = if (isLegacy) "Writeback" else "Turbo (No-Flush)",
            notes = "Created from RedBox Compatibility Database (RCD): $notes"
        )
    }
}

object RedBoxCompatibilityDb {
    val entries: List<RcdEntry> = listOf(
        RcdEntry(
            id = "rcd_win11",
            name = "Windows 11 Pro / LTSC (23H2–24H2)",
            category = RcdCategory.WINDOWS,
            rating = RcdRating.PLAYABLE,
            minHostRamGb = 8,
            recommendedRam = "4096 MB",
            recommendedCores = "4 cores",
            cpuModel = "Haswell",
            machineType = "q35",
            diskInterface = "NVMe",
            displayAdapter = "VirtIO VGA",
            soundCard = "Intel HDA",
            networkAdapter = "Intel E1000E",
            firmwareMode = "UEFI (EDK2)",
            notes = "Full 4096 MB RAM & native NVMe SSD on Q35. Use TPM-bypassed ISO & mount VirtIO-Win ISO for GPU/Balloon drivers."
        ),
        RcdEntry(
            id = "rcd_win10",
            name = "Windows 10 Pro / LTSC 2021",
            category = RcdCategory.WINDOWS,
            rating = RcdRating.PLATINUM,
            minHostRamGb = 6,
            recommendedRam = "4096 MB",
            recommendedCores = "4 cores",
            cpuModel = "Haswell",
            machineType = "q35",
            diskInterface = "NVMe",
            displayAdapter = "Standard VGA",
            soundCard = "Intel HDA",
            networkAdapter = "Intel E1000E",
            notes = "Excellent daily stability. NVMe + Turbo Disk Cache cuts boot time dramatically; switch to VirtIO VGA after installing VirtIO-Win drivers."
        ),
        RcdEntry(
            id = "rcd_win7",
            name = "Windows 7 Ultimate SP1 (x64)",
            category = RcdCategory.WINDOWS,
            rating = RcdRating.PLATINUM,
            minHostRamGb = 4,
            recommendedRam = "2048 MB",
            recommendedCores = "4 cores",
            cpuModel = "SandyBridge",
            machineType = "pc",
            diskInterface = "AHCI",
            displayAdapter = "Standard VGA",
            soundCard = "Intel HDA",
            networkAdapter = "Intel E1000",
            usbController = "UHCI",
            notes = "Super snappy on ARM64 phones & tablets. Keep UHCI for plug-and-play mouse/touch tablet without needing USB 3.0 drivers."
        ),
        RcdEntry(
            id = "rcd_vista",
            name = "Windows Vista SP2",
            category = RcdCategory.WINDOWS,
            rating = RcdRating.PLAYABLE,
            minHostRamGb = 4,
            recommendedRam = "2048 MB",
            recommendedCores = "2 cores",
            cpuModel = "core2duo",
            machineType = "pc",
            diskInterface = "AHCI",
            displayAdapter = "Standard VGA",
            soundCard = "AC97",
            networkAdapter = "Realtek RTL8139",
            usbController = "UHCI",
            notes = "Use PC (i440FX) + AHCI + Core 2 Duo for smooth Aero/Basic desktop performance."
        ),
        RcdEntry(
            id = "rcd_winxp",
            name = "Windows XP Professional SP3",
            category = RcdCategory.WINDOWS,
            rating = RcdRating.PLATINUM,
            minHostRamGb = 4,
            recommendedRam = "1024 MB",
            recommendedCores = "2 cores",
            cpuModel = "coreduo",
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Standard VGA",
            soundCard = "AC97",
            networkAdapter = "Realtek RTL8139",
            usbController = "UHCI",
            notes = "Blazing fast under QEMU TCG! IDE avoids F6 SATA driver prompts; Standard VGA, UHCI tablet, RTL8139 & AC97 work out of the box."
        ),
        RcdEntry(
            id = "rcd_win98",
            name = "Windows 98 Second Edition",
            category = RcdCategory.RETRO,
            rating = RcdRating.PLATINUM,
            minHostRamGb = 3,
            recommendedRam = "256 MB",
            recommendedCores = "1 core",
            cpuModel = "n270",
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Cirrus VGA",
            soundCard = "Sound Blaster 16",
            networkAdapter = "NE2000 (PCI)",
            usbController = "UHCI",
            notes = "Keep RAM <= 512 MB & 1 core for authentic Windows 98 SE retro software & gaming. Pair with RGE CRT Scanlines shader!"
        ),
        RcdEntry(
            id = "rcd_win95",
            name = "Windows 95 OSR2",
            category = RcdCategory.RETRO,
            rating = RcdRating.PLAYABLE,
            minHostRamGb = 3,
            recommendedRam = "128 MB",
            recommendedCores = "1 core",
            cpuModel = "n270",
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Cirrus VGA",
            soundCard = "Sound Blaster 16",
            networkAdapter = "NE2000 (PCI)",
            usbController = "UHCI",
            notes = "Attach a Win95 boot floppy image in Drive A: (v2.0.0) for clean FDISK & setup."
        ),
        RcdEntry(
            id = "rcd_dos",
            name = "MS-DOS 6.22 / FreeDOS 1.3",
            category = RcdCategory.RETRO,
            rating = RcdRating.PLATINUM,
            minHostRamGb = 2,
            recommendedRam = "128 MB",
            recommendedCores = "1 core",
            cpuModel = "n270",
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Standard VGA",
            soundCard = "Sound Blaster 16",
            networkAdapter = "NE2000 (PCI)",
            usbController = "UHCI",
            notes = "Full-speed DOS execution with Sound Blaster 16 audio and Warm Amber / Green CRT phosphor shaders."
        ),
        RcdEntry(
            id = "rcd_ubuntu",
            name = "Ubuntu / Xubuntu 24.04 LTS",
            category = RcdCategory.LINUX,
            rating = RcdRating.PLATINUM,
            minHostRamGb = 6,
            recommendedRam = "4096 MB",
            recommendedCores = "4 cores",
            cpuModel = "Skylake-Client",
            machineType = "q35",
            diskInterface = "NVMe",
            displayAdapter = "VirtIO GPU (PCI)",
            soundCard = "VirtIO Sound",
            networkAdapter = "VirtIO Network",
            notes = "Xubuntu/XFCE flies with VirtIO GPU, VirtIO Sound, VirtIO-9P live folder sharing, and HPET Off."
        ),
        RcdEntry(
            id = "rcd_debian",
            name = "Debian 12 Bookworm (XFCE / LXQt)",
            category = RcdCategory.LINUX,
            rating = RcdRating.PLATINUM,
            minHostRamGb = 4,
            recommendedRam = "2048 MB",
            recommendedCores = "4 cores",
            cpuModel = "Skylake-Client",
            machineType = "q35",
            diskInterface = "VirtIO SCSI",
            displayAdapter = "VirtIO VGA",
            soundCard = "VirtIO Sound",
            networkAdapter = "VirtIO Network",
            notes = "Rock-solid lightweight Linux workstation with native VirtIO drivers built right into the kernel."
        ),
        RcdEntry(
            id = "rcd_alpine",
            name = "Alpine Linux (Virt / Dev Server)",
            category = RcdCategory.LINUX,
            rating = RcdRating.PLATINUM,
            minHostRamGb = 3,
            recommendedRam = "1024 MB",
            recommendedCores = "4 cores",
            cpuModel = "Skylake-Client",
            machineType = "q35",
            diskInterface = "VirtIO Block",
            displayAdapter = "VirtIO VGA",
            soundCard = "None (Max Speed)",
            networkAdapter = "VirtIO Network",
            notes = "Boots in seconds! Ideal for SSH/Docker/coding with SLIRP port forwarding (tcp:2222-22)."
        ),
        RcdEntry(
            id = "rcd_tinycore",
            name = "TinyCore / SliTaz Linux",
            category = RcdCategory.LINUX,
            rating = RcdRating.PLATINUM,
            minHostRamGb = 2,
            recommendedRam = "512 MB",
            recommendedCores = "2 cores",
            cpuModel = "core2duo",
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Standard VGA",
            soundCard = "AC97",
            networkAdapter = "Realtek RTL8139",
            notes = "Ultra-light desktop LiveCD (~25–55 MB) that runs smoothly even on entry-level phones."
        ),
        RcdEntry(
            id = "rcd_reactos",
            name = "ReactOS 0.4.15 (Open-Source WinNT)",
            category = RcdCategory.RETRO,
            rating = RcdRating.PLAYABLE,
            minHostRamGb = 4,
            recommendedRam = "1024 MB",
            recommendedCores = "2 cores",
            cpuModel = "core2duo",
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Standard VGA",
            soundCard = "AC97",
            networkAdapter = "Realtek RTL8139",
            usbController = "UHCI",
            notes = "Free open-source Windows-compatible OS; works best with PC (i440FX) + IDE + AC97."
        ),
        RcdEntry(
            id = "rcd_haiku",
            name = "Haiku OS R1 (Beta 5)",
            category = RcdCategory.RETRO,
            rating = RcdRating.PLAYABLE,
            minHostRamGb = 4,
            recommendedRam = "2048 MB",
            recommendedCores = "2 cores",
            cpuModel = "SandyBridge",
            machineType = "q35",
            diskInterface = "AHCI",
            displayAdapter = "Bochs Display",
            soundCard = "Intel HDA",
            networkAdapter = "Intel E1000E",
            notes = "Ultra-responsive BeOS-inspired desktop with crisp Bochs VESA display support."
        ),
        RcdEntry(
            id = "rcd_office_dev",
            name = "Office Suites, VS Code & Desktop Tools",
            category = RcdCategory.APPS_GAMES,
            rating = RcdRating.PLATINUM,
            minHostRamGb = 6,
            recommendedRam = "4096 MB",
            recommendedCores = "4 cores",
            cpuModel = "Haswell",
            machineType = "q35",
            diskInterface = "NVMe",
            displayAdapter = "Standard VGA",
            soundCard = "Intel HDA",
            networkAdapter = "Intel E1000E",
            notes = "Office 2003/2007/2013, LibreOffice, Notepad++, 7-Zip, Python & Git run great on Win 7/10/Linux. Enable CAS Crisp Sharpen shader for razor-sharp text!"
        ),
        RcdEntry(
            id = "rcd_retro_games",
            name = "Classic PC Games (Half-Life, AoE II, DOOM, Fallout)",
            category = RcdCategory.APPS_GAMES,
            rating = RcdRating.TWEAKS,
            minHostRamGb = 4,
            recommendedRam = "1024 MB",
            recommendedCores = "2 cores",
            cpuModel = "core2duo",
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "VMware SVGA-II",
            soundCard = "AC97",
            networkAdapter = "Realtek RTL8139",
            usbController = "UHCI",
            notes = "Use software/DirectDraw renderer at 800x600 in Windows XP/98 SE with Virtual Touch Gamepad or USB/BT Mouse Capture (Lock Mouse)."
        )
    )

    fun search(query: String, category: RcdCategory, rating: RcdRating?): List<RcdEntry> {
        val q = query.trim().lowercase()
        return entries.filter { item ->
            (category == RcdCategory.ALL || item.category == category) &&
                (rating == null || item.rating == rating) &&
                (q.isBlank() ||
                    item.name.lowercase().contains(q) ||
                    item.notes.lowercase().contains(q) ||
                    item.diskInterface.lowercase().contains(q) ||
                    item.displayAdapter.lowercase().contains(q))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RedBoxCompatibilityScreen(
    onBack: () -> Unit,
    onCreateOptimalVm: (VMModel) -> Unit
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(RcdCategory.ALL) }
    var selectedRating by remember { mutableStateOf<RcdRating?>(null) }

    val filtered = remember(query, selectedCategory, selectedRating) {
        RedBoxCompatibilityDb.search(query, selectedCategory, selectedRating)
    }

    val platinumCount = remember { RedBoxCompatibilityDb.entries.count { it.rating == RcdRating.PLATINUM } }
    val playableCount = remember { RedBoxCompatibilityDb.entries.count { it.rating == RcdRating.PLAYABLE } }

    Scaffold(
        containerColor = RedBoxBackground,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Compatibility Database (RCD)",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp,
                            color = RedBoxTextPrimary
                        )
                        Text(
                            text = "${RedBoxCompatibilityDb.entries.size} Verified Profiles · $platinumCount Platinum · $playableCount Playable",
                            fontSize = 11.sp,
                            color = RedBoxTextSecondary
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = RedBoxTextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = RedBoxBackground)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search Windows 11, XP, Ubuntu, NVMe, games...", color = RedBoxTextMuted) },
                    leadingIcon = { Icon(Icons.Filled.Search, null, tint = RedBoxTextSecondary) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Filled.Close, null, tint = RedBoxTextSecondary)
                            }
                        }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp)
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        RcdCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                                label = { Text(cat.label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedRating == null,
                            onClick = { selectedRating = null },
                            label = { Text("Any Rating", fontSize = 11.sp) }
                        )
                        RcdRating.entries.forEach { r ->
                            FilterChip(
                                selected = selectedRating == r,
                                onClick = { selectedRating = if (selectedRating == r) null else r },
                                label = { Text(r.label, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                            )
                        }
                    }
                }
            }

            items(filtered, key = { it.id }) { entry ->
                val ratingColor = Color(entry.rating.badgeColorHex)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = RedBoxCardBg,
                    border = BorderStroke(1.dp, RedBoxCardBorder)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.name,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = RedBoxTextPrimary
                                )
                                Text(
                                    text = "${entry.category.label} · Min ${entry.minHostRamGb} GB Phone/Tablet RAM",
                                    fontSize = 11.sp,
                                    color = RedBoxTextMuted
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ratingColor.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, ratingColor.copy(alpha = 0.45f))
                            ) {
                                Text(
                                    text = entry.rating.label.uppercase(),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = ratingColor
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                entry.recommendedRam,
                                entry.recommendedCores,
                                entry.cpuModel,
                                entry.machineType.uppercase(),
                                entry.diskInterface,
                                entry.displayAdapter
                            ).forEach { spec ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = RedBoxChipBg,
                                    border = BorderStroke(1.dp, RedBoxChipBorder)
                                ) {
                                    Text(
                                        text = spec,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = RedBoxTextPrimary
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = entry.notes,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = RedBoxTextSecondary
                        )

                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                val optimalVm = entry.toOptimalVmModel()
                                onCreateOptimalVm(optimalVm)
                                Toast.makeText(
                                    context,
                                    "Added '${optimalVm.name}' to your VM Library! Attach your disk/ISO in Edit VM.",
                                    Toast.LENGTH_LONG
                                ).show()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = RedBoxCrimson,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Filled.Add, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Create Optimal VM Profile", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
