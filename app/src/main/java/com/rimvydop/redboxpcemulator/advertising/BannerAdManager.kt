package com.rimvydop.redboxpcemulator.advertising

import android.content.Context
import android.util.Log
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError

/**
 * Lifecycle-aware Adaptive Banner Ad manager for the RedBox Marketplace.
 *
 * Guarantees:
 * - Single-flight ad loading per AdView (no duplicate requests on recomposition).
 * - Proper pause(), resume(), and destroy() tied to Android Lifecycle + Compose disposal.
 * - Collapses cleanly to 0 height if loading fails, VM is active, or download is running.
 */
object BannerAdManager {
    private const val TAG = "RedBoxBannerAd"

    fun resolveAdaptiveSize(context: Context, availableWidthDp: Int): AdSize {
        val safeWidth = availableWidthDp.coerceAtLeast(300)
        return try {
            AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, safeWidth)
        } catch (_: Throwable) {
            AdSize.BANNER
        }
    }

    fun createAdView(
        context: Context,
        adUnitId: String,
        availableWidthDp: Int,
        onLoaded: () -> Unit,
        onFailed: (LoadAdError) -> Unit
    ): AdView {
        return AdView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            this.adUnitId = adUnitId
            setAdSize(resolveAdaptiveSize(context, availableWidthDp))
            adListener = object : AdListener() {
                override fun onAdLoaded() {
                    Log.d(TAG, "Marketplace banner ad loaded")
                    onLoaded()
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    Log.w(TAG, "Marketplace banner failed to load (code=${error.code}): ${error.message}")
                    onFailed(error)
                }
            }
        }
    }
}

/**
 * Renders a lifecycle-safe AdMob Adaptive Banner exclusively inside Marketplace.
 * Automatically tears down the AdView when VM execution or an active download starts.
 */
@Composable
fun RedBoxAdaptiveBannerAd(
    modifier: Modifier = Modifier,
    isVmRunning: Boolean,
    isDownloadActive: Boolean,
    onVisibilityChanged: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val settings = AdMobManager.remoteSettings

    val canShow = AdMobManager.isSdkInitialized &&
        AdDisplayPolicy.canShowBanner(
            settings = settings,
            canRequestAds = AdMobManager.canRequestAds,
            isVmRunning = isVmRunning || AdMobManager.isVmSessionActive,
            isDownloadActive = isDownloadActive
        )

    if (!canShow) {
        DisposableEffect(Unit) {
            onVisibilityChanged(false)
            onDispose {}
        }
        return
    }

    val adUnitId = remember(settings) { AdConfig.bannerUnitId(settings) }
    val widthDp = (screenWidthDp - 32).coerceAtLeast(300)
    var isLoaded by remember(adUnitId, widthDp) { mutableStateOf(false) }
    var hasFailed by remember(adUnitId, widthDp) { mutableStateOf(false) }

    val adView = remember(adUnitId, widthDp) {
        try {
            BannerAdManager.createAdView(
                context = context,
                adUnitId = adUnitId,
                availableWidthDp = widthDp,
                onLoaded = {
                    isLoaded = true
                    hasFailed = false
                    onVisibilityChanged(true)
                },
                onFailed = {
                    isLoaded = false
                    hasFailed = true
                    onVisibilityChanged(false)
                }
            ).also { view ->
                view.loadAd(AdMobManager.buildAdRequest())
            }
        } catch (error: Throwable) {
            Log.e("RedBoxBannerAd", "Could not create banner AdView safely", error)
            hasFailed = true
            onVisibilityChanged(false)
            null
        }
    }

    if (adView == null) return

    DisposableEffect(lifecycleOwner, adView) {
        val observer = LifecycleEventObserver { _, event ->
            try {
                when (event) {
                    Lifecycle.Event.ON_RESUME -> adView.resume()
                    Lifecycle.Event.ON_PAUSE -> adView.pause()
                    Lifecycle.Event.ON_DESTROY -> adView.destroy()
                    else -> Unit
                }
            } catch (_: Throwable) {
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            onVisibilityChanged(false)
            try {
                adView.adListener = object : AdListener() {}
                adView.destroy()
            } catch (_: Throwable) {
            }
        }
    }

    if (!hasFailed) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .wrapContentHeight(),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(),
                factory = { adView }
            )
        }
    }
}
