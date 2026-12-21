package com.rimvydop.redboxpcemulator

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Regression guards preventing the AndroidX WorkManager / WorkDatabase startup crash
 * ("Unable to get provider androidx.startup.InitializationProvider" /
 * "Failed to create an instance of androidx.work.impl.WorkDatabase") under AGP 9 R8 Full Mode
 * and Android 16 / 16 KB page-size environments.
 */
class RedBoxWorkDatabaseStartupUnitTest {

    private fun locateAppFile(relativePath: String): File {
        val direct = File(relativePath)
        if (direct.exists()) return direct
        val fromAppDir = File("app/$relativePath")
        if (fromAppDir.exists()) return fromAppDir
        val fromParent = File("../$relativePath")
        if (fromParent.exists()) return fromParent
        error("Could not locate $relativePath from working directory ${File(".").absolutePath}")
    }

    @Test
    fun buildGradleUpgradesWorkManagerAndSetsVersionCode25() {
        val gradle = locateAppFile("build.gradle.kts").readText()

        assertTrue(
            "versionCode must be 25 for the startup crash fix release",
            gradle.contains("versionCode = 25")
        )
        assertTrue(
            "Explicit modern androidx.work:work-runtime dependency must override play-services-ads transitive 2.7.0",
            gradle.contains("androidx.work:work-runtime:2.11.") || gradle.contains("androidx.work:work-runtime:2.12.")
        )
        assertTrue(
            "Explicit modern androidx.startup:startup-runtime dependency must be configured",
            gradle.contains("androidx.startup:startup-runtime:1.2.")
        )
    }

    @Test
    fun proguardRulesPreserveRoomDatabaseAndWorkDatabaseConstructorsForR8FullMode() {
        val rules = locateAppFile("proguard-rules.pro").readText()

        assertTrue(
            "R8 keep rules must preserve RoomDatabase subclass zero-arg constructors",
            rules.contains("-keep class * extends androidx.room.RoomDatabase") && rules.contains("<init>();")
        )
        assertTrue(
            "R8 keep rules must preserve WorkDatabase_Impl constructor",
            rules.contains("-keep class androidx.work.impl.WorkDatabase_Impl")
        )
        assertTrue(
            "R8 keep rules must preserve App Startup Initializer constructors",
            rules.contains("-keep class * implements androidx.startup.Initializer")
        )
    }

    @Test
    fun manifestDoesNotSuppressInitializationProviderOrReintroduceSpecialUseFgs() {
        val manifest = locateAppFile("src/main/AndroidManifest.xml").readText()

        assertFalse(
            "Do not hide or disable androidx.startup.InitializationProvider",
            manifest.contains("InitializationProvider") && manifest.contains("tools:node=\"remove\"")
        )
        assertFalse(
            "FOREGROUND_SERVICE_SPECIAL_USE must remain removed",
            manifest.contains("FOREGROUND_SERVICE_SPECIAL_USE")
        )
    }
}
