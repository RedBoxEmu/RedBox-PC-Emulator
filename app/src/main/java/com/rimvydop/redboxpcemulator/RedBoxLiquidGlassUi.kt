package com.rimvydop.redboxpcemulator

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rimvydop.redboxpcemulator.ui.theme.*

/**
 * Pure-Kotlin helper for responsive Tablet Two-Pane Studio & Liquid Glass breakpoints.
 */
object RedBoxLayoutSpec {
    const val TABLET_TWO_PANE_MIN_DP = 840

    fun isTabletTwoPaneWidth(screenWidthDp: Int): Boolean =
        screenWidthDp >= TABLET_TWO_PANE_MIN_DP
}

@Composable
fun rememberIsTabletTwoPane(): Boolean {
    val cfg = LocalConfiguration.current
    return RedBoxLayoutSpec.isTabletTwoPaneWidth(cfg.screenWidthDp)
}

/**
 * RedBox v2.0.0 — iOS 26-Inspired Floating Liquid Glass Pill Navigation Bar.
 *
 * Features:
 * - Translucent floating capsule centered with adaptive max-width on tablets (iPadOS feel)
 * - Top specular glass highlight & refractive rim border
 * - Spring-animated sliding frosted glass selection capsule
 * - Live green running dot on VMs tab when a session is active
 */
@Composable
fun RedBoxLiquidGlassBottomBar(
    selectedTab: Int,
    isVmRunning: Boolean = false,
    onSelected: (Int) -> Unit
) {
    val themeIcons = RedBoxThemeIcons
    val items = remember(themeIcons) {
        listOf(
            "Home" to themeIcons.home,
            "VMs" to themeIcons.vms,
            "Market" to themeIcons.market,
            "Files" to themeIcons.files,
            "Settings" to themeIcons.settings
        )
    }
    val accent = MaterialTheme.colorScheme.primary
    val isDark = RedBoxIsDark

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 468.dp)
                .fillMaxWidth()
                .height(66.dp),
            shape = RoundedCornerShape(36.dp),
            color = if (isDark) Color(0xCC0F1524) else Color(0xDEFFFFFF),
            shadowElevation = if (isDark) 22.dp else 12.dp,
            border = BorderStroke(1.2.dp, RedBoxLiquidGlassRimBrush)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(RedBoxLiquidGlassSpecularBrush)
                    .padding(horizontal = 6.dp, vertical = 5.dp)
            ) {
                val tabWidth = maxWidth / items.size
                val indicatorOffset by animateDpAsState(
                    targetValue = tabWidth * selectedTab.coerceIn(0, items.lastIndex),
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "liquidPillOffset"
                )

                // Sliding Liquid Glass Active Capsule
                Box(
                    modifier = Modifier
                        .offset(x = indicatorOffset)
                        .width(tabWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(30.dp))
                        .background(
                            Brush.verticalGradient(
                                if (isDark) {
                                    listOf(
                                        accent.copy(alpha = 0.34f),
                                        accent.copy(alpha = 0.16f)
                                    )
                                } else {
                                    listOf(
                                        accent.copy(alpha = 0.22f),
                                        accent.copy(alpha = 0.10f)
                                    )
                                }
                            )
                        )
                        .border(
                            width = 1.dp,
                            brush = Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = if (isDark) 0.42f else 0.90f),
                                    accent.copy(alpha = 0.35f)
                                )
                            ),
                            shape = RoundedCornerShape(30.dp)
                        )
                )

                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEachIndexed { index, (label, icon) ->
                        val selected = selectedTab == index
                        val scale by animateFloatAsState(
                            targetValue = if (selected) 1.07f else 0.96f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            ),
                            label = "liquidTabScale"
                        )
                        val interaction = remember { MutableInteractionSource() }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(30.dp))
                                .clickable(
                                    interactionSource = interaction,
                                    indication = null
                                ) { onSelected(index) }
                                .scale(scale),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(contentAlignment = Alignment.TopEnd) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = label,
                                    tint = if (selected) {
                                        if (isDark) Color.White else accent
                                    } else {
                                        RedBoxTextSecondary
                                    },
                                    modifier = Modifier.size(21.dp)
                                )
                                if (index == 1 && isVmRunning) {
                                    Box(
                                        modifier = Modifier
                                            .offset(x = 4.dp, y = (-2).dp)
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(RedBoxStatusOnline)
                                            .border(1.dp, Color.Black, CircleShape)
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = label,
                                fontSize = 10.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) {
                                    if (isDark) Color.White else accent
                                } else {
                                    RedBoxTextSecondary
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * RedBox v2.0.0 — Liquid Glass Live Telemetry Deck Strip for Home & Tablet Studio.
 */
@Composable
fun RedBoxTelemetryDeck(
    isRunning: Boolean,
    rgeLiveFps: Int,
    rgeGpuActive: Boolean,
    rgeGpuName: String,
    portalPort: Int,
    readinessReport: DeviceReadinessReport?,
    onOpenReadinessLab: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onOpenReadinessLab() },
        shape = RoundedCornerShape(24.dp),
        color = RedBoxSurfaceGlass,
        border = BorderStroke(1.dp, RedBoxLiquidGlassRimBrush),
        shadowElevation = if (RedBoxIsDark) 10.dp else 4.dp
    ) {
        Column(
            modifier = Modifier
                .background(RedBoxLiquidGlassSpecularBrush)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "TELEMETRY DECK • v2.0",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.8.sp,
                    color = RedBoxCyan
                )
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = if (isRunning) RedBoxStatusOnline.copy(alpha = 0.2f) else RedBoxChipBg,
                    border = BorderStroke(
                        1.dp,
                        if (isRunning) RedBoxStatusOnline.copy(alpha = 0.45f) else RedBoxChipBorder
                    )
                ) {
                    Text(
                        text = if (isRunning) "● ${if (rgeLiveFps > 0) "$rgeLiveFps FPS" else "LIVE"}" else "READY",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Black,
                        color = if (isRunning) RedBoxStatusOnline else RedBoxTextSecondary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LiquidMetricPill(
                    label = "ENGINE",
                    value = if (rgeGpuActive) "RGE v3 GPU" else "RGE v3.0",
                    sub = rgeGpuName.ifBlank { "OpenGL ES 3.0" },
                    accent = RedBoxCyan,
                    modifier = Modifier.weight(1f)
                )
                LiquidMetricPill(
                    label = "HOST RAM",
                    value = if (readinessReport != null) "${readinessReport.availableRamMb} MB" else "Ready",
                    sub = if (readinessReport != null) "of ${readinessReport.totalRamMb} MB" else "Tap Lab",
                    accent = RedBoxPurple,
                    modifier = Modifier.weight(1f)
                )
                LiquidMetricPill(
                    label = "PORTAL",
                    value = ":$portalPort",
                    sub = "10.0.2.2",
                    accent = RedBoxStatusOnline,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun LiquidMetricPill(
    label: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = RedBoxChipBg,
        border = BorderStroke(1.dp, RedBoxChipBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                color = RedBoxTextMuted,
                maxLines = 1
            )
            Text(
                text = value,
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = sub,
                fontSize = 9.sp,
                color = RedBoxTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
