package com.rimvydop.redboxpcemulator.marketplace

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rimvydop.redboxpcemulator.MarketplaceCategory
import com.rimvydop.redboxpcemulator.MarketplaceItem
import com.rimvydop.redboxpcemulator.RedBoxSupportLog
import com.rimvydop.redboxpcemulator.advertising.AdConfig
import com.rimvydop.redboxpcemulator.advertising.AdDisplayPolicy
import com.rimvydop.redboxpcemulator.advertising.AdMobManager
import com.rimvydop.redboxpcemulator.advertising.RedBoxAdaptiveBannerAd
import com.rimvydop.redboxpcemulator.advertising.RedBoxSponsoredNativeAdView
import com.rimvydop.redboxpcemulator.advertising.RewardedAdManager
import com.rimvydop.redboxpcemulator.advertising.rememberMarketplaceNativeAd
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxAmber
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxCardBg
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxCardBorder
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxCyan
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxIsDark
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxSurfaceElevated
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxTextMuted
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxTextPrimary
import com.rimvydop.redboxpcemulator.ui.theme.RedBoxTextSecondary

/**
 * Marketplace-scoped advertising coordinator and UI slots for RedBox v2.0.
 *
 * All ads in RedBox live exclusively inside the Marketplace and strictly respect:
 * - Zero interruption of VM boot, execution, gameplay, shutdown, or active downloads.
 * - Essential downloads (VirtIO drivers / guest tools) always bypass ad prompts.
 * - Downloads ALWAYS proceed immediately if ads fail to load, consent is absent,
 *   or the user chooses "Skip Ad — Download Now".
 */
object MarketplaceAdCoordinator {

    fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }

    /**
     * Evaluates whether a Marketplace Download click should offer an optional ad prompt
     * or start downloading immediately.
     */
    fun handleDownloadClick(
        item: MarketplaceItem,
        isVmRunning: Boolean,
        isDownloadActive: Boolean,
        onShowAdOpportunity: () -> Unit,
        onStartDownloadImmediately: () -> Unit
    ) {
        val shouldOffer = AdDisplayPolicy.shouldOfferDownloadAd(
            category = item.category,
            settings = AdMobManager.remoteSettings,
            canRequestAds = AdMobManager.canRequestAds,
            isVmRunning = isVmRunning || AdMobManager.isVmSessionActive,
            isDownloadActive = isDownloadActive,
            isRewardedReady = RewardedAdManager.isAdReady,
            nowMs = System.currentTimeMillis(),
            lastPromptEpochMs = AdMobManager.lastDownloadPromptEpochMs()
        )

        if (shouldOffer) {
            AdMobManager.recordDownloadAdPromptShown()
            onShowAdOpportunity()
        } else {
            onStartDownloadImmediately()
        }
    }

    /**
     * Displays the optional pre-download rewarded ad and GUARANTEES [onContinueDownload]
     * executes after completion, early dismissal, or any ad failure.
     */
    fun showAdThenDownload(
        context: Context,
        item: MarketplaceItem,
        isVmRunning: Boolean,
        isDownloadActive: Boolean,
        onContinueDownload: () -> Unit
    ) {
        val activity = findActivity(context)
        RewardedAdManager.showOptionalRewardedAd(
            activity = activity,
            isVmRunning = isVmRunning,
            isDownloadActive = isDownloadActive,
            onUserEarnedReward = {
                AdMobManager.recordVoluntarySupportReward(context)
                RedBoxSupportLog.add("Marketplace optional support ad completed before '${item.name}'")
                Toast.makeText(
                    context,
                    "Thanks for supporting free RedBox! Starting download…",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onContinue = onContinueDownload
        )
    }
}

/**
 * Clearly labeled Sponsored Native Ad slot placed between Marketplace shelves or listings.
 * Renders nothing (0 dp) if ads are unavailable, failed to load, VM is running, or download is active.
 */
@Composable
fun MarketplaceSponsoredNativeSlot(
    slotKey: String,
    isVmRunning: Boolean,
    isDownloadActive: Boolean,
    modifier: Modifier = Modifier
) {
    val nativeAd = rememberMarketplaceNativeAd(
        slotKey = slotKey,
        isVmRunning = isVmRunning,
        isDownloadActive = isDownloadActive
    ) ?: return

    val badgeBg = RedBoxAmber.copy(alpha = if (RedBoxIsDark) 0.22f else 0.16f)
    val badgeText = if (RedBoxIsDark) Color(0xFFFFD166) else Color(0xFF9A5B00)

    RedBoxSponsoredNativeAdView(
        nativeAd = nativeAd,
        cardBgColor = RedBoxCardBg,
        borderColor = RedBoxCardBorder,
        badgeBgColor = badgeBg,
        badgeTextColor = badgeText,
        textPrimaryColor = RedBoxTextPrimary,
        textSecondaryColor = RedBoxTextSecondary,
        // Intentionally uses neutral elevated styling rather than Marketplace green
        // so sponsored CTA buttons can never be confused with RedBox Download buttons.
        ctaBgColor = RedBoxSurfaceElevated,
        ctaTextColor = RedBoxTextPrimary,
        modifier = modifier.padding(horizontal = 16.dp)
    )
}

/**
 * Clearly labeled Sponsored Adaptive Banner container pinned cleanly at the bottom of Marketplace.
 * Collapses to 0 dp whenever loading fails, VM is active, or a download is running.
 */
@Composable
fun MarketplaceSponsoredBannerSlot(
    isVmRunning: Boolean,
    isDownloadActive: Boolean,
    modifier: Modifier = Modifier
) {
    val canShow = AdMobManager.isSdkInitialized &&
        AdDisplayPolicy.canShowBanner(
            settings = AdMobManager.remoteSettings,
            canRequestAds = AdMobManager.canRequestAds,
            isVmRunning = isVmRunning || AdMobManager.isVmSessionActive,
            isDownloadActive = isDownloadActive
        )

    if (!canShow) return

    var isBannerLoaded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        if (isBannerLoaded) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 4.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(5.dp),
                    color = RedBoxAmber.copy(alpha = if (RedBoxIsDark) 0.20f else 0.14f)
                ) {
                    Text(
                        text = if (AdConfig.isUsingTestAds(AdMobManager.remoteSettings)) {
                            "SPONSORED · TEST AD"
                        } else {
                            "SPONSORED"
                        },
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.6.sp,
                        color = if (RedBoxIsDark) Color(0xFFFFD166) else Color(0xFF9A5B00)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Helps keep RedBox PC Emulator free",
                    fontSize = 10.sp,
                    color = RedBoxTextMuted
                )
            }
        }

        RedBoxAdaptiveBannerAd(
            isVmRunning = isVmRunning,
            isDownloadActive = isDownloadActive,
            onVisibilityChanged = { visible -> isBannerLoaded = visible }
        )
    }
}

/**
 * Optional Rewarded Ad card inside Marketplace allowing users to voluntarily support
 * free RedBox development without any mandatory subscription or paywall.
 */
@Composable
fun MarketplaceOptionalRewardSupportCard(
    isVmRunning: Boolean,
    isDownloadActive: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings = AdMobManager.remoteSettings
    val canShow = AdMobManager.isSdkInitialized &&
        AdDisplayPolicy.canShowRewarded(
            settings = settings,
            canRequestAds = AdMobManager.canRequestAds,
            isVmRunning = isVmRunning || AdMobManager.isVmSessionActive,
            isDownloadActive = isDownloadActive
        )

    if (!canShow) return

    val adReady = RewardedAdManager.isAdReady
    val supportCount = AdMobManager.voluntarySupportCount

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(18.dp),
        color = RedBoxCardBg,
        border = BorderStroke(1.dp, RedBoxCyan.copy(alpha = 0.34f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = RedBoxCyan.copy(alpha = 0.16f),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.VolunteerActivism,
                            contentDescription = null,
                            tint = RedBoxCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Keep RedBox Free",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = RedBoxTextPrimary
                        )
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = RedBoxAmber.copy(alpha = 0.18f)
                        ) {
                            Text(
                                text = "OPTIONAL AD",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (RedBoxIsDark) Color(0xFFFFD166) else Color(0xFF9A5B00)
                            )
                        }
                    }
                    Text(
                        text = if (supportCount > 0) {
                            "Thank you! You've supported RedBox $supportCount time${if (supportCount == 1) "" else "s"}."
                        } else {
                            "No Premium paywall — watch an optional short ad to support development."
                        },
                        fontSize = 11.5.sp,
                        color = RedBoxTextSecondary
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = {
                    val activity = MarketplaceAdCoordinator.findActivity(context)
                    if (!RewardedAdManager.isAdReady) {
                        RewardedAdManager.preload(context)
                        Toast.makeText(
                            context,
                            "Loading an optional ad — try again in a moment.",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        RewardedAdManager.showOptionalRewardedAd(
                            activity = activity,
                            isVmRunning = isVmRunning,
                            isDownloadActive = isDownloadActive,
                            onUserEarnedReward = {
                                val total = AdMobManager.recordVoluntarySupportReward(context)
                                RedBoxSupportLog.add("User completed voluntary Marketplace support ad (#$total)")
                                Toast.makeText(
                                    context,
                                    "Thank you for supporting RedBox PC Emulator!",
                                    Toast.LENGTH_LONG
                                ).show()
                            },
                            onContinue = {}
                        )
                    }
                },
                enabled = !isVmRunning && !isDownloadActive,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
                border = BorderStroke(1.dp, RedBoxCyan.copy(alpha = 0.5f))
            ) {
                Icon(
                    imageVector = if (adReady) Icons.Filled.PlayCircleOutline else Icons.Filled.Favorite,
                    contentDescription = null,
                    tint = RedBoxCyan,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (adReady) {
                        "Watch Optional Rewarded Ad"
                    } else {
                        "Load Optional Support Ad"
                    },
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = RedBoxTextPrimary
                )
            }
        }
    }
}

/**
 * Transparent pre-download advertisement opportunity dialog.
 *
 * Never disguises sponsored content as a download button and ALWAYS offers an immediate
 * "Skip Ad — Download Now" path alongside the optional ad view.
 */
@Composable
fun MarketplaceDownloadAdDialog(
    item: MarketplaceItem,
    onWatchAdAndDownload: () -> Unit,
    onSkipAndDownload: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.Download,
                contentDescription = null,
                tint = RedBoxCyan
            )
        },
        title = {
            Text(
                text = "Download ${item.name}",
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "File size: ${item.sizeLabel} · ${item.category.title}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = RedBoxCyan
                )
                Text(
                    text = "RedBox PC Emulator and Marketplace are completely free. You can optionally watch a short sponsored video before starting this download, or skip straight to downloading right now.",
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = RedBoxTextSecondary
                )
                Text(
                    text = "Ads never interrupt active downloads or running virtual machines.",
                    fontSize = 11.5.sp,
                    color = RedBoxTextMuted
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onWatchAdAndDownload,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = RedBoxCyan,
                    contentColor = Color.Black
                )
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayCircleOutline,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Watch Ad & Download", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
                TextButton(onClick = onSkipAndDownload) {
                    Text("Skip Ad — Download", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    )
}

/**
 * Helper deciding if a category list view should interleave native sponsored ads.
 * Essential Drivers lists remain ad-free so users installing VirtIO drivers have zero friction.
 */
fun shouldShowNativeAdsInCategoryList(category: MarketplaceCategory): Boolean {
    return category != MarketplaceCategory.DRIVERS &&
        category != MarketplaceCategory.PRECONFIGURED_VMS
}
