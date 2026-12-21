import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Secure AdMob configuration loader: reads production IDs from local.properties,
// Gradle properties (-P), or CI environment variables — never hardcoded in source control.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun resolveAdProp(key: String, fallback: String): String {
    val fromGradle = providers.gradleProperty(key).orNull?.trim()
    if (!fromGradle.isNullOrEmpty()) return fromGradle
    val fromLocal = localProps.getProperty(key)?.trim()
    if (!fromLocal.isNullOrEmpty()) return fromLocal
    val fromEnv = System.getenv(key)?.trim()
    if (!fromEnv.isNullOrEmpty()) return fromEnv
    return fallback
}

// Official Google AdMob test IDs (always forced in DEBUG builds)
val testAdMobAppId = "ca-app-pub-3940256099942544~3347511713"
val testBannerUnitId = "ca-app-pub-3940256099942544/6300978111"
val testNativeUnitId = "ca-app-pub-3940256099942544/2247696110"
val testRewardedUnitId = "ca-app-pub-3940256099942544/5224354917"

val prodAdMobAppId = resolveAdProp("REDBOX_ADMOB_APP_ID", testAdMobAppId)
val prodBannerUnitId = resolveAdProp("REDBOX_ADMOB_BANNER_ID", testBannerUnitId)
val prodNativeUnitId = resolveAdProp("REDBOX_ADMOB_NATIVE_ID", testNativeUnitId)
val prodRewardedUnitId = resolveAdProp("REDBOX_ADMOB_REWARDED_ID", testRewardedUnitId)
val remoteAdConfigUrl = resolveAdProp("REDBOX_AD_REMOTE_CONFIG_URL", "")

android {
    namespace = "com.rimvydop.redboxpcemulator"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.rimvydop.redboxpcemulator"
        minSdk = 26
        targetSdk = 37
        versionCode = 25
        versionName = "2.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        manifestPlaceholders["admobAppId"] = testAdMobAppId
        buildConfigField("String", "ADMOB_BANNER_UNIT_ID", "\"$testBannerUnitId\"")
        buildConfigField("String", "ADMOB_NATIVE_UNIT_ID", "\"$testNativeUnitId\"")
        buildConfigField("String", "ADMOB_REWARDED_UNIT_ID", "\"$testRewardedUnitId\"")
        buildConfigField("String", "AD_REMOTE_CONFIG_URL", "\"$remoteAdConfigUrl\"")

        // Prebuilt QEMU 11.1.1, SDL2, and dependency .so libraries are packaged
        // exclusively for 64-bit arm64-v8a. Filtering ABIs prevents Play Store / APK
        // builds from shipping broken armeabi-v7a / x86 / x86_64 splits missing libSDL2.so.
        ndk {
            abiFilters.add("arm64-v8a")
        }

        externalNativeBuild {
            cmake {
                cppFlags += ""
                arguments += "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"
                abiFilters.add("arm64-v8a")
            }
        }
    }

    buildTypes {
        debug {
            // Development builds ALWAYS enforce Google AdMob Test Ads — never real production ads!
            manifestPlaceholders["admobAppId"] = testAdMobAppId
            buildConfigField("String", "ADMOB_BANNER_UNIT_ID", "\"$testBannerUnitId\"")
            buildConfigField("String", "ADMOB_NATIVE_UNIT_ID", "\"$testNativeUnitId\"")
            buildConfigField("String", "ADMOB_REWARDED_UNIT_ID", "\"$testRewardedUnitId\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            manifestPlaceholders["admobAppId"] = prodAdMobAppId
            buildConfigField("String", "ADMOB_BANNER_UNIT_ID", "\"$prodBannerUnitId\"")
            buildConfigField("String", "ADMOB_NATIVE_UNIT_ID", "\"$prodNativeUnitId\"")
            buildConfigField("String", "ADMOB_REWARDED_UNIT_ID", "\"$prodRewardedUnitId\"")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

dependencies {
    val billingVersion = "9.1.0"
    implementation("com.android.billingclient:billing:$billingVersion")

    // Official Google Mobile Ads (AdMob) + Google UMP Consent SDK for Marketplace advertising
    implementation("com.google.android.gms:play-services-ads:23.6.0")
    implementation("com.google.android.ump:user-messaging-platform:3.1.0")

    // Upgrade WorkManager (and its aligned Room/SQLite runtime) + App Startup above
    // play-services-ads's legacy transitive work-runtime:2.7.0 / room-runtime:2.2.5 / sqlite:2.1.0
    // for Android 16 (API 36/37), 16 KB environments, and R8 Full Mode compatibility.
    implementation("androidx.work:work-runtime:2.11.2")
    implementation("androidx.startup:startup-runtime:1.2.0")

    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation("androidx.compose.material:material-icons-extended")
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}