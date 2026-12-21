package com.rimvydop.redboxpcemulator.advertising

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.rimvydop.redboxpcemulator.BuildConfig
import com.rimvydop.redboxpcemulator.RedBoxSupportLog
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Centralized Google AdMob + UMP Consent coordinator for RedBox v2.0.
 *
 * Key architecture guarantees:
 * 1. Runs ONLY in the main UI process — strictly refuses initialization in `:qemu`.
 * 2. Defers MobileAds.initialize() until UMP consent status permits ad requests,
 *    and initializes the SDK on a background thread to avoid UI jank/ANRs.
 * 3. Tracks active VM sessions (`setVmSessionActive`) so all ad slots immediately
 *    hide and cached rewarded ads are released before virtualization uses RAM.
 * 4. Exposes UMP privacy options form so users can review or update consent anytime.
 */
object AdMobManager {
    private const val TAG = "RedBoxAdMob"
    private const val PREFS_NAME = "redbox_admob_runtime_prefs"
    private const val KEY_SUPPORT_REWARDS_COUNT = "voluntary_support_ad_count"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val consentInFlight = AtomicBoolean(false)
    private val sdkInitStarted = AtomicBoolean(false)
    private val remoteRefreshStarted = AtomicBoolean(false)
    private val lastDownloadPromptMs = AtomicLong(0L)

    var isSdkInitialized by mutableStateOf(false)
        private set

    var canRequestAds by mutableStateOf(false)
        private set

    var isConsentFlowFinished by mutableStateOf(false)
        private set

    var isPrivacyOptionsRequired by mutableStateOf(false)
        private set

    private var vmSessionActiveState by mutableStateOf(false)
    val isVmSessionActive: Boolean
        get() = vmSessionActiveState

    var remoteSettings by mutableStateOf(RemoteAdSettings())
        private set

    var lastConsentStatusMessage by mutableStateOf("Checking ad consent status…")
        private set

    var voluntarySupportCount by mutableIntStateOf(0)
        private set

    /**
     * Verifies we are running inside the main UI process and NEVER in `:qemu`.
     */
    fun isMainUiProcess(context: Context): Boolean {
        val processName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            context.packageName
        }
        return !processName.endsWith(":qemu")
    }

    /**
     * Entry point called once from MainActivity.onCreate().
     * Gathers UMP consent if required, then initializes Google Mobile Ads off the main thread.
     */
    fun initializeWithConsent(activity: Activity) {
        if (!isMainUiProcess(activity)) {
            Log.i(TAG, "Skipping AdMob initialization inside isolated process")
            return
        }

        val appContext = activity.applicationContext
        remoteSettings = AdConfig.loadCachedRemoteSettings(appContext)
        voluntarySupportCount = loadSupportCount(appContext)

        refreshRemoteConfigInBackground(appContext)

        if (!remoteSettings.adsEnabled) {
            isConsentFlowFinished = true
            canRequestAds = false
            lastConsentStatusMessage = "Marketplace ads disabled via configuration"
            return
        }

        requestConsentAndInit(activity)
    }

    /**
     * Retries consent refresh if the initial attempt happened while offline.
     * Safe to invoke when opening the Marketplace tab.
     */
    fun ensureReadyIfNeeded(activity: Activity) {
        if (!isMainUiProcess(activity) || isVmSessionActive) return
        if (!remoteSettings.adsEnabled) return
        if (canRequestAds && isSdkInitialized) return
        if (consentInFlight.get()) return
        requestConsentAndInit(activity)
    }

    private fun requestConsentAndInit(activity: Activity) {
        if (!consentInFlight.compareAndSet(false, true)) return
        val appContext = activity.applicationContext

        try {
            val consentInformation = UserMessagingPlatform.getConsentInformation(activity)
            val params = ConsentRequestParameters.Builder()
                .setTagForUnderAgeOfConsent(false)
                .build()

            consentInformation.requestConsentInfoUpdate(
                activity,
                params,
                {
                    if (activity.isFinishing || activity.isDestroyed) {
                        consentInFlight.set(false)
                        return@requestConsentInfoUpdate
                    }
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                        consentInFlight.set(false)
                        val allowed = consentInformation.canRequestAds()
                        val privacyRequired = consentInformation.privacyOptionsRequirementStatus ==
                            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

                        updateStateOnMain {
                            isPrivacyOptionsRequired = privacyRequired
                            canRequestAds = allowed
                            isConsentFlowFinished = true
                            lastConsentStatusMessage = when {
                                formError != null -> "Consent notice: ${formError.message}"
                                allowed && privacyRequired -> "Consent configured (privacy options available)"
                                allowed -> "Ready (no additional consent required)"
                                else -> "Consent not granted — Marketplace ads paused"
                            }
                        }

                        if (formError != null) {
                            Log.w(TAG, "UMP consent form warning: ${formError.errorCode} ${formError.message}")
                        }
                        if (allowed) {
                            initializeMobileAdsSdkOnce(appContext)
                        }
                    }
                },
                { requestError ->
                    consentInFlight.set(false)
                    val allowedFromPriorSession = try {
                        consentInformation.canRequestAds()
                    } catch (_: Throwable) {
                        false
                    }
                    val privacyRequired = try {
                        consentInformation.privacyOptionsRequirementStatus ==
                            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
                    } catch (_: Throwable) {
                        false
                    }

                    Log.w(
                        TAG,
                        "UMP consent update unavailable (${requestError.errorCode}: ${requestError.message}); priorConsent=$allowedFromPriorSession"
                    )

                    updateStateOnMain {
                        isPrivacyOptionsRequired = privacyRequired
                        canRequestAds = allowedFromPriorSession
                        isConsentFlowFinished = true
                        lastConsentStatusMessage = if (allowedFromPriorSession) {
                            "Ready (using previous consent choice)"
                        } else {
                            "Offline or consent unavailable — ads disabled until online"
                        }
                    }

                    if (allowedFromPriorSession) {
                        initializeMobileAdsSdkOnce(appContext)
                    }
                }
            )
        } catch (error: Throwable) {
            consentInFlight.set(false)
            Log.e(TAG, "UMP consent flow failed safely", error)
            updateStateOnMain {
                canRequestAds = false
                isConsentFlowFinished = true
                lastConsentStatusMessage = "Ad consent unavailable on this device"
            }
        }
    }

    private fun initializeMobileAdsSdkOnce(appContext: Context) {
        if (!sdkInitStarted.compareAndSet(false, true)) return

        Thread({
            try {
                if (BuildConfig.DEBUG) {
                    val requestConfig = RequestConfiguration.Builder()
                        .setTestDeviceIds(listOf(AdRequest.DEVICE_ID_EMULATOR))
                        .build()
                    MobileAds.setRequestConfiguration(requestConfig)
                }

                MobileAds.initialize(appContext) { initStatus ->
                    val adapterCount = initStatus.adapterStatusMap.size
                    Log.i(
                        TAG,
                        "Google Mobile Ads SDK initialized (adapters=$adapterCount, testMode=${AdConfig.isUsingTestAds(remoteSettings)})"
                    )
                    RedBoxSupportLog.add(
                        "AdMob SDK ready (Marketplace-only, testMode=${AdConfig.isUsingTestAds(remoteSettings)})"
                    )
                    updateStateOnMain {
                        isSdkInitialized = true
                    }
                }
            } catch (error: Throwable) {
                sdkInitStarted.set(false)
                Log.e(TAG, "Google Mobile Ads initialization failed safely", error)
                RedBoxSupportLog.add("AdMob SDK init skipped safely: ${error.message}")
            }
        }, "RedBoxAdMobInit").apply {
            isDaemon = true
            start()
        }
    }

    /**
     * Opens Google UMP Privacy Options form from Settings so users can update consent anytime.
     */
    fun showPrivacyOptionsForm(activity: Activity, onComplete: (String) -> Unit) {
        try {
            val consentInformation = UserMessagingPlatform.getConsentInformation(activity)
            if (consentInformation.privacyOptionsRequirementStatus !=
                ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
            ) {
                onComplete("No regional privacy consent form is required for your current region.")
                return
            }

            UserMessagingPlatform.showPrivacyOptionsForm(activity) { formError ->
                val allowed = consentInformation.canRequestAds()
                val privacyRequired = consentInformation.privacyOptionsRequirementStatus ==
                    ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

                updateStateOnMain {
                    canRequestAds = allowed
                    isPrivacyOptionsRequired = privacyRequired
                    lastConsentStatusMessage = if (allowed) {
                        "Privacy choices saved"
                    } else {
                        "Ad consent withdrawn — Marketplace ads paused"
                    }
                }

                if (allowed) {
                    initializeMobileAdsSdkOnce(activity.applicationContext)
                } else {
                    RewardedAdManager.clearCachedAd()
                }

                if (formError != null) {
                    onComplete("Could not open privacy form: ${formError.message}")
                } else {
                    onComplete("Ad privacy preferences updated.")
                }
            }
        } catch (error: Throwable) {
            Log.e(TAG, "Privacy options form failed safely", error)
            onComplete("Ad privacy options are currently unavailable.")
        }
    }

    /**
     * Synchronizes active VM session state from MainActivity.
     * When a VM starts, all Marketplace ad slots collapse and cached rewarded ads are
     * immediately released so maximum memory remains available to QEMU.
     */
    fun setVmSessionActive(active: Boolean) {
        if (active) {
            RewardedAdManager.clearCachedAd()
        }
        updateStateOnMain {
            vmSessionActiveState = active
        }
    }

    fun buildAdRequest(): AdRequest = AdRequest.Builder().build()

    fun lastDownloadPromptEpochMs(): Long = lastDownloadPromptMs.get()

    fun recordDownloadAdPromptShown(nowMs: Long = System.currentTimeMillis()) {
        lastDownloadPromptMs.set(nowMs)
    }

    fun recordVoluntarySupportReward(context: Context): Int {
        val next = voluntarySupportCount + 1
        updateStateOnMain {
            voluntarySupportCount = next
        }
        try {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_SUPPORT_REWARDS_COUNT, next)
                .apply()
        } catch (_: Throwable) {
        }
        return next
    }

    private fun loadSupportCount(context: Context): Int {
        return try {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_SUPPORT_REWARDS_COUNT, 0)
        } catch (_: Throwable) {
            0
        }
    }

    private fun refreshRemoteConfigInBackground(appContext: Context) {
        if (!AdConfig.shouldRefreshRemoteConfig(appContext)) return
        if (!remoteRefreshStarted.compareAndSet(false, true)) return

        Thread({
            try {
                val updated = AdConfig.fetchRemoteSettingsSync(appContext)
                if (updated != null) {
                    updateStateOnMain {
                        remoteSettings = updated
                        if (!updated.adsEnabled) {
                            RewardedAdManager.clearCachedAd()
                        }
                    }
                    Log.i(TAG, "Loaded remote ad config v${updated.configVersion} (enabled=${updated.adsEnabled})")
                }
            } finally {
                remoteRefreshStarted.set(false)
            }
        }, "RedBoxAdRemoteConfig").apply {
            isDaemon = true
            start()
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
