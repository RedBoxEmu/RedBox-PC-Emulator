package com.rimvydop.redboxpcemulator.advertising

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdOptions
import com.google.android.gms.ads.nativead.NativeAdView
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Lifecycle-aware Native Ad loader and AdMob-compliant NativeAdView renderer.
 *
 * Guarantees:
 * - Single-flight loading per slot key (prevents duplicate requests during scrolling/recomposition).
 * - Automatic NativeAd.destroy() on disposal, replacement, or cancellation (zero memory leaks).
 * - Official Google NativeAdView binding with unmistakable "Ad · Sponsored" labeling and
 *   AdChoices attribution, visually matching RedBox without mimicking Download buttons.
 */
object NativeAdManager {
    private const val TAG = "RedBoxNativeAd"

    fun loadNativeAd(
        context: Context,
        adUnitId: String,
        onLoaded: (NativeAd) -> Unit,
        onFailed: (LoadAdError) -> Unit
    ) {
        try {
            val options = NativeAdOptions.Builder()
                .setAdChoicesPlacement(NativeAdOptions.ADCHOICES_TOP_RIGHT)
                .setRequestMultipleImages(false)
                .build()

            val adLoader = AdLoader.Builder(context.applicationContext, adUnitId)
                .forNativeAd { nativeAd ->
                    onLoaded(nativeAd)
                }
                .withAdListener(object : AdListener() {
                    override fun onAdFailedToLoad(error: LoadAdError) {
                        Log.w(TAG, "Marketplace native ad failed (code=${error.code}): ${error.message}")
                        onFailed(error)
                    }
                })
                .withNativeAdOptions(options)
                .build()

            adLoader.loadAd(AdMobManager.buildAdRequest())
        } catch (error: Throwable) {
            Log.e(TAG, "NativeAd load error caught safely", error)
        }
    }
}

/**
 * Remembers and safely disposes a single Marketplace NativeAd for [slotKey].
 * Destroys the NativeAd immediately whenever [canShow] becomes false (e.g. VM starts or
 * a download becomes active) or when the composable leaves composition.
 */
@Composable
fun rememberMarketplaceNativeAd(
    slotKey: String,
    isVmRunning: Boolean,
    isDownloadActive: Boolean
): NativeAd? {
    val context = LocalContext.current
    val settings = AdMobManager.remoteSettings
    val canShow = AdMobManager.isSdkInitialized &&
        AdDisplayPolicy.canShowNative(
            settings = settings,
            canRequestAds = AdMobManager.canRequestAds,
            isVmRunning = isVmRunning || AdMobManager.isVmSessionActive,
            isDownloadActive = isDownloadActive
        )

    val adUnitId = remember(settings) { AdConfig.nativeUnitId(settings) }
    var loadedAd by remember(slotKey, adUnitId) { mutableStateOf<NativeAd?>(null) }
    val inFlight = remember(slotKey, adUnitId) { AtomicBoolean(false) }
    var attempted by remember(slotKey, adUnitId) { mutableStateOf(false) }

    DisposableEffect(slotKey, adUnitId, canShow) {
        val disposed = AtomicBoolean(false)

        if (!canShow) {
            loadedAd?.let { old ->
                try {
                    old.destroy()
                } catch (_: Throwable) {
                }
            }
            loadedAd = null
            attempted = false
            inFlight.set(false)
        } else if (loadedAd == null && !attempted && inFlight.compareAndSet(false, true)) {
            attempted = true
            NativeAdManager.loadNativeAd(
                context = context,
                adUnitId = adUnitId,
                onLoaded = { ad ->
                    inFlight.set(false)
                    if (disposed.get() || AdMobManager.isVmSessionActive) {
                        try {
                            ad.destroy()
                        } catch (_: Throwable) {
                        }
                    } else {
                        loadedAd?.let { previous ->
                            try {
                                previous.destroy()
                            } catch (_: Throwable) {
                            }
                        }
                        loadedAd = ad
                    }
                },
                onFailed = {
                    inFlight.set(false)
                }
            )
        }

        onDispose {
            disposed.set(true)
            inFlight.set(false)
            loadedAd?.let { ad ->
                try {
                    ad.destroy()
                } catch (_: Throwable) {
                }
            }
            loadedAd = null
        }
    }

    return if (canShow) loadedAd else null
}

/**
 * Renders [nativeAd] inside Google's official [NativeAdView] so impressions, clicks,
 * and AdChoices disclosures are 100% policy-compliant while matching the active RedBox theme.
 */
@Composable
fun RedBoxSponsoredNativeAdView(
    nativeAd: NativeAd,
    cardBgColor: Color,
    borderColor: Color,
    badgeBgColor: Color,
    badgeTextColor: Color,
    textPrimaryColor: Color,
    textSecondaryColor: Color,
    ctaBgColor: Color,
    ctaTextColor: Color,
    modifier: Modifier = Modifier
) {
    val cardBgArgb = cardBgColor.toArgb()
    val borderArgb = borderColor.toArgb()
    val badgeBgArgb = badgeBgColor.toArgb()
    val badgeTextArgb = badgeTextColor.toArgb()
    val textPrimaryArgb = textPrimaryColor.toArgb()
    val textSecondaryArgb = textSecondaryColor.toArgb()
    val ctaBgArgb = ctaBgColor.toArgb()
    val ctaTextArgb = ctaTextColor.toArgb()

    AndroidView(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight(),
        factory = { ctx ->
            buildRedBoxNativeAdView(ctx)
        },
        update = { adView ->
            bindRedBoxNativeAdView(
                adView = adView,
                nativeAd = nativeAd,
                cardBgArgb = cardBgArgb,
                borderArgb = borderArgb,
                badgeBgArgb = badgeBgArgb,
                badgeTextArgb = badgeTextArgb,
                textPrimaryArgb = textPrimaryArgb,
                textSecondaryArgb = textSecondaryArgb,
                ctaBgArgb = ctaBgArgb,
                ctaTextArgb = ctaTextArgb
            )
        }
    )
}

private class NativeAdViewHolder(
    val container: LinearLayout,
    val badgeView: TextView,
    val advertiserView: TextView,
    val iconView: ImageView,
    val headlineView: TextView,
    val bodyView: TextView,
    val metaView: TextView,
    val ctaButton: Button
)

private fun dp(context: Context, value: Float): Int {
    return TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value,
        context.resources.displayMetrics
    ).roundToInt()
}

private fun buildRedBoxNativeAdView(context: Context): NativeAdView {
    val adView = NativeAdView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    val container = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(context, 14f), dp(context, 12f), dp(context, 14f), dp(context, 12f))
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    // Header row: clear "Ad · Sponsored" disclosure badge + advertiser name
    val headerRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, dp(context, 24f), 0) // reserve top-right space for Google AdChoices icon
    }

    val badgeView = TextView(context).apply {
        text = "AD · SPONSORED"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(context, 7f), dp(context, 2f), dp(context, 7f), dp(context, 2f))
    }

    val advertiserView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(context, 8f)
        }
    }

    headerRow.addView(badgeView)
    headerRow.addView(advertiserView)
    container.addView(headerRow)

    // Middle content row: optional icon + headline + body
    val contentRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(context, 10f)
        }
    }

    val iconView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        layoutParams = LinearLayout.LayoutParams(dp(context, 46f), dp(context, 46f)).apply {
            marginEnd = dp(context, 12f)
        }
    }

    val textCol = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }

    val headlineView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
        setTypeface(typeface, Typeface.BOLD)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }

    val bodyView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(context, 3f)
        }
    }

    textCol.addView(headlineView)
    textCol.addView(bodyView)
    contentRow.addView(iconView)
    contentRow.addView(textCol)
    container.addView(contentRow)

    // Footer row: store/rating metadata + distinct non-deceptive CTA button
    val footerRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(context, 10f)
        }
    }

    val metaView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(context, 10f)
        }
    }

    val ctaButton = Button(context).apply {
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTypeface(typeface, Typeface.BOLD)
        minHeight = dp(context, 34f)
        minimumHeight = dp(context, 34f)
        setPadding(dp(context, 14f), dp(context, 6f), dp(context, 14f), dp(context, 6f))
        stateListAnimator = null
    }

    footerRow.addView(metaView)
    footerRow.addView(ctaButton)
    container.addView(footerRow)

    adView.addView(container)
    adView.headlineView = headlineView
    adView.bodyView = bodyView
    adView.iconView = iconView
    adView.advertiserView = advertiserView
    adView.callToActionView = ctaButton
    adView.storeView = metaView

    adView.tag = NativeAdViewHolder(
        container = container,
        badgeView = badgeView,
        advertiserView = advertiserView,
        iconView = iconView,
        headlineView = headlineView,
        bodyView = bodyView,
        metaView = metaView,
        ctaButton = ctaButton
    )
    return adView
}

private fun bindRedBoxNativeAdView(
    adView: NativeAdView,
    nativeAd: NativeAd,
    cardBgArgb: Int,
    borderArgb: Int,
    badgeBgArgb: Int,
    badgeTextArgb: Int,
    textPrimaryArgb: Int,
    textSecondaryArgb: Int,
    ctaBgArgb: Int,
    ctaTextArgb: Int
) {
    val holder = adView.tag as? NativeAdViewHolder ?: return
    val ctx = adView.context

    holder.container.background = GradientDrawable().apply {
        setColor(cardBgArgb)
        cornerRadius = dp(ctx, 18f).toFloat()
        setStroke(dp(ctx, 1f), borderArgb)
    }

    holder.badgeView.background = GradientDrawable().apply {
        setColor(badgeBgArgb)
        cornerRadius = dp(ctx, 6f).toFloat()
    }
    holder.badgeView.setTextColor(badgeTextArgb)

    holder.advertiserView.setTextColor(textSecondaryArgb)
    holder.headlineView.setTextColor(textPrimaryArgb)
    holder.bodyView.setTextColor(textSecondaryArgb)
    holder.metaView.setTextColor(textSecondaryArgb)

    holder.ctaButton.background = GradientDrawable().apply {
        setColor(ctaBgArgb)
        cornerRadius = dp(ctx, 12f).toFloat()
        setStroke(dp(ctx, 1f), borderArgb)
    }
    holder.ctaButton.setTextColor(ctaTextArgb)

    holder.headlineView.text = nativeAd.headline.orEmpty()

    val bodyText = nativeAd.body
    if (bodyText.isNullOrBlank()) {
        holder.bodyView.visibility = View.GONE
    } else {
        holder.bodyView.visibility = View.VISIBLE
        holder.bodyView.text = bodyText
    }

    val advertiserText = nativeAd.advertiser ?: nativeAd.store
    if (advertiserText.isNullOrBlank()) {
        holder.advertiserView.visibility = View.GONE
    } else {
        holder.advertiserView.visibility = View.VISIBLE
        holder.advertiserView.text = advertiserText
    }

    val iconDrawable = nativeAd.icon?.drawable
    if (iconDrawable != null) {
        holder.iconView.visibility = View.VISIBLE
        holder.iconView.setImageDrawable(iconDrawable)
    } else {
        holder.iconView.visibility = View.GONE
    }

    val metaParts = buildList {
        nativeAd.starRating?.let { rating -> add("${String.format(java.util.Locale.US, "%.1f", rating)} ★") }
        nativeAd.store?.takeIf { it.isNotBlank() }?.let { add(it) }
        nativeAd.price?.takeIf { it.isNotBlank() }?.let { add(it) }
    }
    if (metaParts.isEmpty()) {
        holder.metaView.text = "Sponsored listing · Helps keep RedBox free"
    } else {
        holder.metaView.text = metaParts.joinToString(" · ")
    }

    val ctaText = nativeAd.callToAction
    if (ctaText.isNullOrBlank()) {
        holder.ctaButton.visibility = View.GONE
    } else {
        holder.ctaButton.visibility = View.VISIBLE
        holder.ctaButton.text = ctaText
    }

    adView.setNativeAd(nativeAd)
}
