import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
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

android {
    namespace = "com.gtapp.gtmap"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.gtapp.gtmap"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        resValue("string", "amap_api_key", resolvedAmapApiKey)
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
    }

    packaging {
        jniLibs {
            pickFirsts += listOf(
                "lib/arm64-v8a/libAMapSDK_NAVI_v11_1_000.so",
                "lib/arm64-v8a/libapssdk.so",
                "lib/arm64-v8a/libc++_shared.so",
                "lib/arm64-v8a/libneonui_shared.so",
                "lib/arm64-v8a/libneonuijni_public.so",
                "lib/arm64-v8a/libnui.so",
                "lib/arm64-v8a/libopenssl.so",
                "lib/armeabi-v7a/libAMapSDK_NAVI_v11_1_000.so",
                "lib/armeabi-v7a/libapssdk.so",
                "lib/armeabi-v7a/libc++_shared.so",
                "lib/armeabi-v7a/libneonui_shared.so",
                "lib/armeabi-v7a/libneonuijni_public.so",
                "lib/armeabi-v7a/libnui.so",
                "lib/armeabi-v7a/libopenssl.so"
            )
        }
    }
}

dependencies {

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.google.zxing:core:3.5.3")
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
