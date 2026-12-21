package com.rimvydop.redboxpcemulator

import com.rimvydop.redboxpcemulator.advertising.AdConfig
import com.rimvydop.redboxpcemulator.advertising.AdDisplayPolicy
import com.rimvydop.redboxpcemulator.advertising.RemoteAdSettings
import com.rimvydop.redboxpcemulator.marketplace.shouldShowNativeAdsInCategoryList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for RedBox v2.0 Marketplace Advertising Integration.
 *
 * Verifies:
 * - Official Google AdMob test IDs are ALWAYS forced in debug builds.
 * - Strict VM & active download suppression across all ad formats.
 * - Essential downloads (VirtIO drivers) bypass download ad prompts.
 * - Download functionality continues immediately when rewarded ads fail or are not loaded.
 * - Remote ad config parsing, kill-switch handling, and malformed JSON resilience.
 */
class RedBoxAdMobUnitTest {

    private val defaultSettings = RemoteAdSettings()

    @Test
    fun debugBuildAlwaysForcesGoogleTestAdUnitIdsEvenWithRemoteOverrides() {
        val remoteWithProdIds = RemoteAdSettings(
            bannerUnitIdOverride = "ca-app-pub-1234567890123456/1111111111",
            nativeUnitIdOverride = "ca-app-pub-1234567890123456/2222222222",
            rewardedUnitIdOverride = "ca-app-pub-1234567890123456/3333333333"
        )

        assertEquals(
            AdConfig.TEST_BANNER_UNIT_ID,
            AdConfig.bannerUnitId(remoteWithProdIds, forceDebugTestIds = true)
        )
        assertEquals(
            AdConfig.TEST_NATIVE_UNIT_ID,
            AdConfig.nativeUnitId(remoteWithProdIds, forceDebugTestIds = true)
        )
        assertEquals(
            AdConfig.TEST_REWARDED_UNIT_ID,
            AdConfig.rewardedUnitId(remoteWithProdIds, forceDebugTestIds = true)
        )
    }

    @Test
    fun releaseBuildUsesValidRemoteOverrideAndRejectsInvalidIds() {
        val validOverride = RemoteAdSettings(
            bannerUnitIdOverride = "ca-app-pub-1234567890123456/1111111111",
            nativeUnitIdOverride = "ca-app-pub-1234567890123456/2222222222",
            rewardedUnitIdOverride = "ca-app-pub-1234567890123456/3333333333"
        )

        assertEquals(
            "ca-app-pub-1234567890123456/1111111111",
            AdConfig.bannerUnitId(validOverride, forceDebugTestIds = false)
        )
        assertEquals(
            "ca-app-pub-1234567890123456/2222222222",
            AdConfig.nativeUnitId(validOverride, forceDebugTestIds = false)
        )
        assertEquals(
            "ca-app-pub-1234567890123456/3333333333",
            AdConfig.rewardedUnitId(validOverride, forceDebugTestIds = false)
        )

        assertTrue(AdConfig.isValidAdUnitId("ca-app-pub-3940256099942544/6300978111"))
        assertFalse(AdConfig.isValidAdUnitId("ca-app-pub-3940256099942544~3347511713"))
        assertFalse(AdConfig.isValidAdUnitId("invalid-ad-id"))
        assertFalse(AdConfig.isValidAdUnitId(""))
        assertFalse(AdConfig.isValidAdUnitId(null))
    }

    @Test
    fun adsAreStrictlyBlockedDuringVmExecution() {
        assertFalse(
            AdDisplayPolicy.canDisplayAnyAd(
                settings = defaultSettings,
                canRequestAds = true,
                isVmRunning = true,
                isDownloadActive = false
            )
        )
        assertFalse(
            AdDisplayPolicy.canShowBanner(
                settings = defaultSettings,
                canRequestAds = true,
                isVmRunning = true,
                isDownloadActive = false
            )
        )
        assertFalse(
            AdDisplayPolicy.canShowNative(
                settings = defaultSettings,
                canRequestAds = true,
                isVmRunning = true,
                isDownloadActive = false
            )
        )
        assertFalse(
            AdDisplayPolicy.canShowRewarded(
                settings = defaultSettings,
                canRequestAds = true,
                isVmRunning = true,
                isDownloadActive = false
            )
        )
    }

    @Test
    fun adsAreStrictlyBlockedDuringActiveDownloads() {
        assertFalse(
            AdDisplayPolicy.canDisplayAnyAd(
                settings = defaultSettings,
                canRequestAds = true,
                isVmRunning = false,
                isDownloadActive = true
            )
        )
        assertFalse(
            AdDisplayPolicy.canShowBanner(
                settings = defaultSettings,
                canRequestAds = true,
                isVmRunning = false,
                isDownloadActive = true
            )
        )
        assertFalse(
            AdDisplayPolicy.canShowNative(
                settings = defaultSettings,
                canRequestAds = true,
                isVmRunning = false,
                isDownloadActive = true
            )
        )
    }

    @Test
    fun adsAreBlockedWithoutConsentOrWhenRemotelyDisabled() {
        assertFalse(
            AdDisplayPolicy.canDisplayAnyAd(
                settings = defaultSettings,
                canRequestAds = false,
                isVmRunning = false,
                isDownloadActive = false
            )
        )
        assertFalse(
            AdDisplayPolicy.canDisplayAnyAd(
                settings = RemoteAdSettings(adsEnabled = false),
                canRequestAds = true,
                isVmRunning = false,
                isDownloadActive = false
            )
        )
    }

    @Test
    fun essentialDriverDownloadsNeverShowAdPrompt() {
        assertTrue(AdDisplayPolicy.isEssentialDownloadCategory(MarketplaceCategory.DRIVERS))
        assertFalse(
            AdDisplayPolicy.shouldOfferDownloadAd(
                category = MarketplaceCategory.DRIVERS,
                settings = defaultSettings,
                canRequestAds = true,
                isVmRunning = false,
                isDownloadActive = false,
                isRewardedReady = true,
                nowMs = 1_000_000L,
                lastPromptEpochMs = 0L
            )
        )
        assertFalse(shouldShowNativeAdsInCategoryList(MarketplaceCategory.DRIVERS))
    }

    @Test
    fun downloadContinuesImmediatelyWhenRewardedAdFailedOrNotReady() {
        assertFalse(
            AdDisplayPolicy.shouldOfferDownloadAd(
                category = MarketplaceCategory.FREE_OS,
                settings = defaultSettings,
                canRequestAds = true,
                isVmRunning = false,
                isDownloadActive = false,
                isRewardedReady = false,
                nowMs = 1_000_000L,
                lastPromptEpochMs = 0L
            )
        )
    }

    @Test
    fun downloadAdPromptRespectsCooldownAndAllowsNonEssentialDownloads() {
        val now = 500_000L
        assertTrue(
            AdDisplayPolicy.shouldOfferDownloadAd(
                category = MarketplaceCategory.FREE_OS,
                settings = defaultSettings,
                canRequestAds = true,
                isVmRunning = false,
                isDownloadActive = false,
                isRewardedReady = true,
                nowMs = now,
                lastPromptEpochMs = 0L
            )
        )

        // Within 120s cooldown -> immediately download without re-prompting
        assertFalse(
            AdDisplayPolicy.shouldOfferDownloadAd(
                category = MarketplaceCategory.RETRO_GAMES,
                settings = defaultSettings,
                canRequestAds = true,
                isVmRunning = false,
                isDownloadActive = false,
                isRewardedReady = true,
                nowMs = now + 60_000L,
                lastPromptEpochMs = now
            )
        )

        // After 120s cooldown -> eligible again
        assertTrue(
            AdDisplayPolicy.shouldOfferDownloadAd(
                category = MarketplaceCategory.APPS,
                settings = defaultSettings,
                canRequestAds = true,
                isVmRunning = false,
                isDownloadActive = false,
                isRewardedReady = true,
                nowMs = now + 125_000L,
                lastPromptEpochMs = now
            )
        )
    }

    @Test
    fun remoteAdSettingsParsesValidJsonClampsBoundsAndSurvivesMalformedJson() {
        val json = """
            {
              "adsEnabled": true,
              "bannerEnabled": false,
              "nativeEnabled": true,
              "rewardedEnabled": true,
              "downloadAdPromptEnabled": true,
              "downloadPromptCooldownSeconds": 99999,
              "nativeAdInsertInterval": 1,
              "bannerUnitId": "ca-app-pub-1234567890123456/1111111111",
              "nativeUnitId": "not-valid-id",
              "configVersion": 4
            }
        """.trimIndent()

        val parsed = RemoteAdSettings.fromJson(json)
        assertTrue(parsed.adsEnabled)
        assertFalse(parsed.bannerEnabled)
        assertTrue(parsed.nativeEnabled)
        assertEquals(3600, parsed.downloadPromptCooldownSeconds)
        assertEquals(2, parsed.nativeAdInsertInterval)
        assertEquals("ca-app-pub-1234567890123456/1111111111", parsed.bannerUnitIdOverride)
        assertNull(parsed.nativeUnitIdOverride)
        assertEquals(4, parsed.configVersion)

        // Round-trip serialization preserves every field cleanly
        assertEquals(parsed, RemoteAdSettings.fromJson(parsed.toJson()))

        // Malformed JSON falls back gracefully to safe defaults
        val fallback = RemoteAdSettings.fromJson("{ broken json !!!")
        assertEquals(RemoteAdSettings(), fallback)
    }
}
