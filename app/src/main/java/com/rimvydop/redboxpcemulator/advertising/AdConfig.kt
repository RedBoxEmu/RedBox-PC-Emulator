package com.rimvydop.redboxpcemulator.advertising

import android.content.Context
import android.util.Log
import com.rimvydop.redboxpcemulator.BoundedTextReadResult
import com.rimvydop.redboxpcemulator.BuildConfig
import com.rimvydop.redboxpcemulator.MarketplaceCategory
import com.rimvydop.redboxpcemulator.RedBoxSafeIo
import java.net.HttpURLConnection
import java.net.URL

/**
 * Remote-configurable advertising settings for RedBox v2.0 Marketplace.
 *
 * Allows disabling ads globally (kill switch), toggling individual formats,
 * adjusting download prompt cooldowns, and optionally supplying updated
 * production ad unit IDs without shipping a new APK.
 *
 * Debug builds ALWAYS ignore remote ad unit ID overrides and enforce official
 * Google AdMob test ad unit IDs.
 */
data class RemoteAdSettings(
    val adsEnabled: Boolean = true,
    val bannerEnabled: Boolean = true,
    val nativeEnabled: Boolean = true,
    val rewardedEnabled: Boolean = true,
    val downloadAdPromptEnabled: Boolean = true,
    val downloadPromptCooldownSeconds: Int = DEFAULT_DOWNLOAD_COOLDOWN_SECONDS,
    val nativeAdInsertInterval: Int = DEFAULT_NATIVE_INSERT_INTERVAL,
    val bannerUnitIdOverride: String? = null,
    val nativeUnitIdOverride: String? = null,
    val rewardedUnitIdOverride: String? = null,
    val configVersion: Int = 1
) {
    fun toJson(): String = buildString {
        append("{")
        append("\"adsEnabled\":").append(adsEnabled).append(",")
        append("\"bannerEnabled\":").append(bannerEnabled).append(",")
        append("\"nativeEnabled\":").append(nativeEnabled).append(",")
        append("\"rewardedEnabled\":").append(rewardedEnabled).append(",")
        append("\"downloadAdPromptEnabled\":").append(downloadAdPromptEnabled).append(",")
        append("\"downloadPromptCooldownSeconds\":").append(downloadPromptCooldownSeconds).append(",")
        append("\"nativeAdInsertInterval\":").append(nativeAdInsertInterval).append(",")
        if (!bannerUnitIdOverride.isNullOrBlank()) {
            append("\"bannerUnitId\":\"").append(escapeJson(bannerUnitIdOverride)).append("\",")
        }
        if (!nativeUnitIdOverride.isNullOrBlank()) {
            append("\"nativeUnitId\":\"").append(escapeJson(nativeUnitIdOverride)).append("\",")
        }
        if (!rewardedUnitIdOverride.isNullOrBlank()) {
            append("\"rewardedUnitId\":\"").append(escapeJson(rewardedUnitIdOverride)).append("\",")
        }
        append("\"configVersion\":").append(configVersion)
        append("}")
    }

    companion object {
        const val DEFAULT_DOWNLOAD_COOLDOWN_SECONDS = 120
        const val DEFAULT_NATIVE_INSERT_INTERVAL = 4

        private fun escapeJson(value: String): String =
            value.replace("\\", "\\\\").replace("\"", "\\\"")

        /**
         * Pure-Kotlin strict flat JSON object parser (works identically on Android
         * devices and JVM unit tests without android.jar org.json stub issues).
         */
        private fun parseFlatJsonObject(raw: String): Map<String, Any?>? {
            val s = raw.trim()
            if (s.length < 2 || s.first() != '{' || s.last() != '}') return null
            val result = LinkedHashMap<String, Any?>()
            var i = 1
            val n = s.length - 1

            fun skipWs() {
                while (i < n && s[i].isWhitespace()) i++
            }

            fun readQuotedString(): String? {
                if (i >= n || s[i] != '"') return null
                i++
                val sb = StringBuilder()
                while (i < n) {
                    val c = s[i++]
                    when (c) {
                        '"' -> return sb.toString()
                        '\\' -> {
                            if (i >= n) return null
                            val esc = s[i++]
                            when (esc) {
                                '"', '\\', '/' -> sb.append(esc)
                                'b' -> sb.append('\b')
                                'f' -> sb.append('\u000C')
                                'n' -> sb.append('\n')
                                'r' -> sb.append('\r')
                                't' -> sb.append('\t')
                                else -> sb.append(esc)
                            }
                        }
                        else -> sb.append(c)
                    }
                }
                return null
            }

            fun skipNested(openChar: Char, closeChar: Char): Boolean {
                var depth = 0
                var inStr = false
                while (i < n) {
                    val c = s[i++]
                    if (inStr) {
                        if (c == '\\') i++ else if (c == '"') inStr = false
                    } else {
                        when (c) {
                            '"' -> inStr = true
                            openChar -> depth++
                            closeChar -> {
                                depth--
                                if (depth == 0) return true
                            }
                        }
                    }
                }
                return false
            }

            skipWs()
            if (i == n) return result

            while (i < n) {
                skipWs()
                val key = readQuotedString() ?: return null
                skipWs()
                if (i >= n || s[i] != ':') return null
                i++
                skipWs()
                if (i >= n) return null

                val value: Any? = when (val c = s[i]) {
                    '"' -> readQuotedString() ?: return null
                    '{' -> {
                        if (!skipNested('{', '}')) return null
                        null
                    }
                    '[' -> {
                        if (!skipNested('[', ']')) return null
                        null
                    }
                    else -> {
                        val start = i
                        while (i < n && s[i] != ',' && !s[i].isWhitespace()) i++
                        val token = s.substring(start, i)
                        when {
                            token == "true" -> true
                            token == "false" -> false
                            token == "null" -> null
                            token.toIntOrNull() != null -> token.toInt()
                            token.toDoubleOrNull() != null -> token.toDouble()
                            else -> return null
                        }
                    }
                }
                result[key] = value
                skipWs()
                if (i < n) {
                    if (s[i] != ',') return null
                    i++
                    skipWs()
                    if (i >= n) return null // reject trailing comma
                }
            }
            return result
        }

        fun fromJson(raw: String?): RemoteAdSettings {
            if (raw.isNullOrBlank()) return RemoteAdSettings()
            return try {
                val map = parseFlatJsonObject(raw) ?: return RemoteAdSettings()
                fun optBool(key: String, def: Boolean): Boolean = (map[key] as? Boolean) ?: def
                fun optInt(key: String, def: Int): Int = when (val v = map[key]) {
                    is Int -> v
                    is Double -> v.toInt()
                    else -> def
                }
                fun optAdUnit(key: String): String? =
                    (map[key] as? String)?.trim()?.takeIf { AdConfig.isValidAdUnitId(it) }

                val cooldown = optInt(
                    "downloadPromptCooldownSeconds",
                    DEFAULT_DOWNLOAD_COOLDOWN_SECONDS
                ).coerceIn(0, 3600)
                val interval = optInt(
                    "nativeAdInsertInterval",
                    DEFAULT_NATIVE_INSERT_INTERVAL
                ).coerceIn(2, 12)

                RemoteAdSettings(
                    adsEnabled = optBool("adsEnabled", true),
                    bannerEnabled = optBool("bannerEnabled", true),
                    nativeEnabled = optBool("nativeEnabled", true),
                    rewardedEnabled = optBool("rewardedEnabled", true),
                    downloadAdPromptEnabled = optBool("downloadAdPromptEnabled", true),
                    downloadPromptCooldownSeconds = cooldown,
                    nativeAdInsertInterval = interval,
                    bannerUnitIdOverride = optAdUnit("bannerUnitId"),
                    nativeUnitIdOverride = optAdUnit("nativeUnitId"),
                    rewardedUnitIdOverride = optAdUnit("rewardedUnitId"),
                    configVersion = optInt("configVersion", 1).coerceAtLeast(1)
                )
            } catch (_: Throwable) {
                RemoteAdSettings()
            }
        }
    }
}

/**
 * Pure policy engine enforcing RedBox v2.0 advertising restrictions.
 *
 * Strictly guarantees ads are NEVER displayed:
 * - During VM boot, execution, gameplay, shutdown, or inside the VM display
 * - During active Marketplace downloads
 * - When consent has not been granted or ads are disabled remotely
 * - Before essential system/driver downloads (e.g. VirtIO-Win Drivers)
 */
object AdDisplayPolicy {
    /**
     * Drivers & guest tools (e.g. VirtIO-Win ISO, VirtIO Guest Tools) are
     * essential for usable Windows VMs and NEVER show a pre-download ad prompt.
     */
    fun isEssentialDownloadCategory(category: MarketplaceCategory): Boolean {
        return category == MarketplaceCategory.DRIVERS
    }

    /**
     * Master gate evaluated before loading or rendering any ad format.
     */
    fun canDisplayAnyAd(
        settings: RemoteAdSettings,
        canRequestAds: Boolean,
        isVmRunning: Boolean,
        isDownloadActive: Boolean
    ): Boolean {
        if (!settings.adsEnabled) return false
        if (!canRequestAds) return false
        if (isVmRunning) return false
        if (isDownloadActive) return false
        return true
    }

    fun canShowBanner(
        settings: RemoteAdSettings,
        canRequestAds: Boolean,
        isVmRunning: Boolean,
        isDownloadActive: Boolean
    ): Boolean {
        return settings.bannerEnabled &&
            canDisplayAnyAd(settings, canRequestAds, isVmRunning, isDownloadActive)
    }

    fun canShowNative(
        settings: RemoteAdSettings,
        canRequestAds: Boolean,
        isVmRunning: Boolean,
        isDownloadActive: Boolean
    ): Boolean {
        return settings.nativeEnabled &&
            canDisplayAnyAd(settings, canRequestAds, isVmRunning, isDownloadActive)
    }

    fun canShowRewarded(
        settings: RemoteAdSettings,
        canRequestAds: Boolean,
        isVmRunning: Boolean,
        isDownloadActive: Boolean
    ): Boolean {
        return settings.rewardedEnabled &&
            canDisplayAnyAd(settings, canRequestAds, isVmRunning, isDownloadActive)
    }

    /**
     * Determines whether tapping Download on a Marketplace item should present
     * the optional pre-download ad opportunity.
     *
     * Returns false (meaning the download starts IMMEDIATELY without delay) when:
     * - Item is an essential driver/tool download
     * - A VM is running or another download is already active
     * - Ads or download prompts are disabled or consent is not ready
     * - No rewarded ad is currently loaded/ready (graceful fallback on ad failure)
     * - The user already saw a download ad prompt within the cooldown window
     */
    fun shouldOfferDownloadAd(
        category: MarketplaceCategory,
        settings: RemoteAdSettings,
        canRequestAds: Boolean,
        isVmRunning: Boolean,
        isDownloadActive: Boolean,
        isRewardedReady: Boolean,
        nowMs: Long,
        lastPromptEpochMs: Long
    ): Boolean {
        if (isEssentialDownloadCategory(category)) return false
        if (!settings.downloadAdPromptEnabled) return false
        if (!canShowRewarded(settings, canRequestAds, isVmRunning, isDownloadActive)) return false
        if (!isRewardedReady) return false

        val cooldownMs = settings.downloadPromptCooldownSeconds * 1000L
        if (cooldownMs > 0L && lastPromptEpochMs > 0L) {
            val elapsed = nowMs - lastPromptEpochMs
            if (elapsed in 0L until cooldownMs) {
                return false
            }
        }
        return true
    }
}

/**
 * Centralized development/production AdMob ID resolution and remote config storage.
 */
object AdConfig {
    private const val TAG = "RedBoxAdConfig"
    private const val PREFS_NAME = "redbox_ad_config_prefs"
    private const val KEY_REMOTE_JSON = "remote_ad_settings_json"
    private const val KEY_REMOTE_FETCHED_MS = "remote_ad_settings_fetched_ms"
    private const val MAX_REMOTE_CONFIG_BYTES = 64L * 1024L
    private const val REMOTE_REFRESH_INTERVAL_MS = 6L * 60L * 60L * 1000L // 6 hours

    // Official Google AdMob test identifiers (always used in debug builds)
    const val TEST_APP_ID = "ca-app-pub-3940256099942544~3347511713"
    const val TEST_BANNER_UNIT_ID = "ca-app-pub-3940256099942544/6300978111"
    const val TEST_NATIVE_UNIT_ID = "ca-app-pub-3940256099942544/2247696110"
    const val TEST_REWARDED_UNIT_ID = "ca-app-pub-3940256099942544/5224354917"

    private val AD_UNIT_ID_REGEX = Regex("""^ca-app-pub-\d{16}/\d{10}$""")

    fun isValidAdUnitId(id: String?): Boolean {
        return !id.isNullOrBlank() && AD_UNIT_ID_REGEX.matches(id.trim())
    }

    fun isDebugBuild(): Boolean = BuildConfig.DEBUG

    fun bannerUnitId(
        settings: RemoteAdSettings = RemoteAdSettings(),
        forceDebugTestIds: Boolean = BuildConfig.DEBUG
    ): String {
        if (forceDebugTestIds) return TEST_BANNER_UNIT_ID
        val override = settings.bannerUnitIdOverride
        if (isValidAdUnitId(override)) return override!!
        val configured = BuildConfig.ADMOB_BANNER_UNIT_ID.trim()
        return if (isValidAdUnitId(configured)) configured else TEST_BANNER_UNIT_ID
    }

    fun nativeUnitId(
        settings: RemoteAdSettings = RemoteAdSettings(),
        forceDebugTestIds: Boolean = BuildConfig.DEBUG
    ): String {
        if (forceDebugTestIds) return TEST_NATIVE_UNIT_ID
        val override = settings.nativeUnitIdOverride
        if (isValidAdUnitId(override)) return override!!
        val configured = BuildConfig.ADMOB_NATIVE_UNIT_ID.trim()
        return if (isValidAdUnitId(configured)) configured else TEST_NATIVE_UNIT_ID
    }

    fun rewardedUnitId(
        settings: RemoteAdSettings = RemoteAdSettings(),
        forceDebugTestIds: Boolean = BuildConfig.DEBUG
    ): String {
        if (forceDebugTestIds) return TEST_REWARDED_UNIT_ID
        val override = settings.rewardedUnitIdOverride
        if (isValidAdUnitId(override)) return override!!
        val configured = BuildConfig.ADMOB_REWARDED_UNIT_ID.trim()
        return if (isValidAdUnitId(configured)) configured else TEST_REWARDED_UNIT_ID
    }

    fun isUsingTestAds(settings: RemoteAdSettings = RemoteAdSettings()): Boolean {
        if (BuildConfig.DEBUG) return true
        return bannerUnitId(settings) == TEST_BANNER_UNIT_ID ||
            nativeUnitId(settings) == TEST_NATIVE_UNIT_ID ||
            rewardedUnitId(settings) == TEST_REWARDED_UNIT_ID
    }

    fun remoteConfigUrl(): String = BuildConfig.AD_REMOTE_CONFIG_URL.trim()

    fun loadCachedRemoteSettings(context: Context): RemoteAdSettings {
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            RemoteAdSettings.fromJson(prefs.getString(KEY_REMOTE_JSON, null))
        } catch (_: Throwable) {
            RemoteAdSettings()
        }
    }

    fun saveCachedRemoteSettings(context: Context, settings: RemoteAdSettings) {
        try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putString(KEY_REMOTE_JSON, settings.toJson())
                .putLong(KEY_REMOTE_FETCHED_MS, System.currentTimeMillis())
                .apply()
        } catch (_: Throwable) {
        }
    }

    fun shouldRefreshRemoteConfig(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!remoteConfigUrl().startsWith("https://", ignoreCase = true)) return false
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lastFetched = prefs.getLong(KEY_REMOTE_FETCHED_MS, 0L)
            lastFetched <= 0L || (nowMs - lastFetched) >= REMOTE_REFRESH_INTERVAL_MS
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Fetches optional HTTPS JSON remote ad configuration safely with strict byte cap.
     * Returns null if unconfigured, offline, invalid, or over the 64 KB cap.
     */
    fun fetchRemoteSettingsSync(context: Context, urlString: String = remoteConfigUrl()): RemoteAdSettings? {
        val trimmed = urlString.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) return null
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(trimmed).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6_000
                readTimeout = 6_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "RedBox-PC-Emulator/${BuildConfig.VERSION_NAME}")
            }
            if (connection.responseCode != 200) {
                Log.w(TAG, "Remote ad config HTTP ${connection.responseCode}; keeping cached settings")
                return null
            }
            val body = connection.inputStream.use { stream ->
                when (val result = RedBoxSafeIo.readUtf8Strict(stream, MAX_REMOTE_CONFIG_BYTES)) {
                    is BoundedTextReadResult.Success -> result.text
                    else -> null
                }
            } ?: return null

            val parsed = RemoteAdSettings.fromJson(body)
            saveCachedRemoteSettings(context, parsed)
            parsed
        } catch (error: Throwable) {
            Log.w(TAG, "Remote ad config refresh skipped: ${error.message}")
            null
        } finally {
            connection?.disconnect()
        }
    }
}
