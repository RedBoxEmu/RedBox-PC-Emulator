package com.rimvydop.redboxpcemulator.advertising

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Optional Rewarded Ad manager for the RedBox v2.0 Marketplace.
 *
 * Guarantees:
 * - Strict single-flight preload (never fires duplicate requests).
 * - Guaranteed single-invocation `onContinue()` callback regardless of whether the ad
 *   completes, is dismissed early, fails to display, or wasn't loaded — downloads NEVER stall.
 * - Never displays while a VM is active or a download is already running.
 * - Releases cached rewarded ad references immediately when a VM starts.
 */
object RewardedAdManager {
    private const val TAG = "RedBoxRewardedAd"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val isLoading = AtomicBoolean(false)
    private val isShowing = AtomicBoolean(false)

    @Volatile
    private var cachedRewardedAd: RewardedAd? = null

    var isAdReady by mutableStateOf(false)
        private set

    var isCurrentlyLoading by mutableStateOf(false)
        private set

    /**
     * Preloads a single rewarded ad for Marketplace download opportunities or
     * optional "Support Free RedBox" viewing. Safe to call repeatedly.
     */
    fun preload(context: Context) {
        val settings = AdMobManager.remoteSettings
        val eligible = AdMobManager.isSdkInitialized &&
            AdDisplayPolicy.canShowRewarded(
                settings = settings,
                canRequestAds = AdMobManager.canRequestAds,
                isVmRunning = AdMobManager.isVmSessionActive,
                isDownloadActive = false
            )
        if (!eligible) return
        if (cachedRewardedAd != null) {
            updateStateOnMain { isAdReady = true }
            return
        }
        if (!isLoading.compareAndSet(false, true)) return

        val appContext = context.applicationContext
        val adUnitId = AdConfig.rewardedUnitId(settings)
        updateStateOnMain { isCurrentlyLoading = true }

        try {
            RewardedAd.load(
                appContext,
                adUnitId,
                AdMobManager.buildAdRequest(),
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(rewardedAd: RewardedAd) {
                        isLoading.set(false)
                        if (AdMobManager.isVmSessionActive || !AdMobManager.remoteSettings.adsEnabled) {
                            cachedRewardedAd = null
                            updateStateOnMain {
                                isCurrentlyLoading = false
                                isAdReady = false
                            }
                            return
                        }
                        cachedRewardedAd = rewardedAd
                        Log.d(TAG, "Marketplace rewarded ad preloaded")
                        updateStateOnMain {
                            isCurrentlyLoading = false
                            isAdReady = true
                        }
                    }

                    override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                        isLoading.set(false)
                        cachedRewardedAd = null
                        Log.w(
                            TAG,
                            "Marketplace rewarded ad failed to load (code=${loadAdError.code}): ${loadAdError.message}"
                        )
                        updateStateOnMain {
                            isCurrentlyLoading = false
                            isAdReady = false
                        }
                    }
                }
            )
        } catch (error: Throwable) {
            isLoading.set(false)
            cachedRewardedAd = null
            Log.e(TAG, "RewardedAd.load threw safely caught exception", error)
            updateStateOnMain {
                isCurrentlyLoading = false
                isAdReady = false
            }
        }
    }

    /**
     * Shows the preloaded optional Rewarded Ad if all safety restrictions allow it.
     *
     * [onContinue] is ALWAYS invoked on the main thread when the ad finishes, is dismissed,
     * fails to show, or is unavailable — so Marketplace downloads always proceed reliably.
     */
    fun showOptionalRewardedAd(
        activity: Activity?,
        isVmRunning: Boolean,
        isDownloadActive: Boolean,
        onUserEarnedReward: () -> Unit = {},
        onContinue: () -> Unit
    ) {
        val continued = AtomicBoolean(false)
        fun continueOnce() {
            if (continued.compareAndSet(false, true)) {
                updateStateOnMain { onContinue() }
            }
        }

        val settings = AdMobManager.remoteSettings
        val allowed = AdDisplayPolicy.canShowRewarded(
            settings = settings,
            canRequestAds = AdMobManager.canRequestAds,
            isVmRunning = isVmRunning || AdMobManager.isVmSessionActive,
            isDownloadActive = isDownloadActive
        )

        if (!allowed || activity == null || activity.isFinishing || activity.isDestroyed) {
            continueOnce()
            return
        }

        val ad = cachedRewardedAd
        if (ad == null || !isShowing.compareAndSet(false, true)) {
            if (ad == null) {
                preload(activity.applicationContext)
            }
            continueOnce()
            return
        }

        // RewardedAd instances are single-use; clear reference immediately before presenting.
        cachedRewardedAd = null
        updateStateOnMain { isAdReady = false }

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                isShowing.set(false)
                continueOnce()
                // Preload next ad lazily if still eligible and no VM started
                if (!AdMobManager.isVmSessionActive && !isDownloadActive) {
                    preload(activity.applicationContext)
                }
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                isShowing.set(false)
                Log.w(TAG, "Rewarded ad failed to show (code=${adError.code}): ${adError.message}")
                continueOnce()
            }
        }

        try {
            ad.show(activity) {
                updateStateOnMain { onUserEarnedReward() }
            }
        } catch (error: Throwable) {
            isShowing.set(false)
            Log.e(TAG, "RewardedAd.show threw safely caught exception", error)
            continueOnce()
        }
    }

    /**
     * Releases any cached rewarded ad (called when a VM session starts or consent is withdrawn).
     */
    fun clearCachedAd() {
        cachedRewardedAd = null
        updateStateOnMain {
            isAdReady = false
        }
    }

    private fun updateStateOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
