import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val localProperties = Properties().apply {
    val localPropertiesFile = rootProject.file("local.properties")
    if (localPropertiesFile.exists()) {
        localPropertiesFile.inputStream().use { load(it) }
    }
}

val amapApiKey: String = (project.findProperty("AMAP_API_KEY") as String?)
    ?: localProperties.getProperty("amap.api.key")
    ?: ""

val resolvedAmapApiKey = if (amapApiKey.isBlank()) "MISSING_AMAP_API_KEY" else amapApiKey

// 正式签名证书（keystore/ 已 gitignore）。debug 也用同一证书签名：
// 高德 key 只认「包名 + 一个 SHA1」，调试包若用默认 debug 证书会报 1008。
val signingPropsFile = rootProject.file("keystore/signing.properties")
val signingProps = Properties().apply {
    if (signingPropsFile.exists()) signingPropsFile.inputStream().use { load(it) }
}
val signingStoreFile = signingProps.getProperty("storeFile")?.let { rootProject.file("keystore/$it") }
val hasReleaseSigning = signingStoreFile?.exists() == true
val gtApiBaseUrl = (project.findProperty("GT_API_BASE_URL") as String?)
    ?: localProperties.getProperty("gt.api.base.url")
    ?: "http://124.222.196.154:8080"
val appBuildVersionFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmm")
val appBuildVersionOverride = (project.findProperty("APP_BUILD_VERSION_OVERRIDE") as String?)
    ?.takeIf { it.matches(Regex("\\d{12}")) }
val appBuildTime = appBuildVersionOverride
    ?.let { LocalDateTime.parse(it, appBuildVersionFormatter) }
    ?: LocalDateTime.now(ZoneId.of("Asia/Shanghai"))
val appBuildVersion = appBuildTime.format(appBuildVersionFormatter)
val appBuildCode = Duration
    .between(LocalDateTime.of(2020, 1, 1, 0, 0), appBuildTime)
    .toMinutes()
    .toInt()

android {
    namespace = "com.gtapp.gtmap"
    compileSdk = 36

    defaultConfig {
        // 商店/备案使用的包名，与 iOS Bundle ID 保持一致；Kotlin 代码包名（namespace）保持不变。
        applicationId = "com.gzjiechuang.tripcycle"
        minSdk = 24
        targetSdk = 35
        versionCode = appBuildCode
        versionName = appBuildVersion
        // 2026-11-06: 只保留 64 位 ARM。产品确认不再支持纯 32 位设备，
        // 这样可以去掉 armeabi-v7a 的高德 NAVI/neonui so（约 46MB）。
        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        buildConfigField("String", "APP_BUILD_VERSION", "\"$appBuildVersion\"")
        buildConfigField("String", "GT_API_BASE_URL", "\"$gtApiBaseUrl\"")
        resValue("string", "amap_api_key", resolvedAmapApiKey)
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = signingStoreFile
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            // 调试包与正式包使用同一签名，避免高德 key / 备案公钥对不上。
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }

    packaging {
        jniLibs {
            pickFirsts += listOf(
                "lib/arm64-v8a/libAMapSDK_NAVI_v10_1_600.so",
                "lib/arm64-v8a/libneonui_shared.so",
                "lib/arm64-v8a/libneonuijni_public.so",
                "lib/armeabi-v7a/libAMapSDK_NAVI_v10_1_600.so",
                "lib/armeabi-v7a/libneonui_shared.so",
                "lib/armeabi-v7a/libneonuijni_public.so"
            )
        }
    }
}

dependencies {

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation("androidx.compose.material:material-icons-extended")
    implementation("com.vanniktech:android-image-cropper:4.6.0")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.caverock:androidsvg-aar:1.4")
    implementation("com.github.l42111996:kcp-base:1.6")
    // Local AMap SDK (place AAR/JARs under app/libs)
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar", "*.jar"))))
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
