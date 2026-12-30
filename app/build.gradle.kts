plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
    id("com.mikepenz.aboutlibraries.plugin.android") version "15.3.0"
}

// 签名材料由根项目的自适应逻辑统一解析，见根目录 build.gradle.kts
@Suppress("UNCHECKED_CAST")
val releaseSigning = rootProject.extra["releaseSigning"] as Map<String, Any?>
val releaseStoreFile = releaseSigning["storeFile"] as java.io.File?
val releaseStorePassword = releaseSigning["storePassword"] as String
val releaseKeyAlias = releaseSigning["keyAlias"] as String
val releaseKeyPassword = releaseSigning["keyPassword"] as String
val releaseSigningReady = releaseSigning["ready"] as Boolean

android {
    namespace = "cn.guoyujie666.music.compose"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "cn.guoyujie666.music.compose"
        minSdk = 24
        targetSdk = 35
        versionCode = providers.gradleProperty("lxVersionCode").get().toInt()
        versionName = providers.gradleProperty("lxVersionName").get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        create("release") {
            releaseStoreFile?.let { storeFile = it }
            storePassword = releaseStorePassword
            keyAlias = releaseKeyAlias
            keyPassword = releaseKeyPassword
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // 材料齐全 → release 签名；缺失 → 留空产出 unsigned，绝不静默回退 debug 签名
            signingConfig = if (releaseSigningReady) signingConfigs.getByName("release") else null
        }
    }

    splits {
        abi {
            isEnable = true; reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":nativelib"))
    implementation(project(":playerappearance"))
    implementation(project(":wearsync"))

    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom); androidTestImplementation(composeBom)

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.foundation:foundation")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")

    // Navigation3
    implementation("androidx.navigation3:navigation3-runtime:1.2.2")
    implementation("androidx.navigationevent:navigationevent-compose:1.2.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-navigation3:2.11.1")

    // Miuix nav3 UI — provides NavDisplayTransitionEffects, defaultPredictivePopTransitionSpec, etc.
    implementation("top.yukonga.miuix.kmp:miuix-navigation3-ui-android:0.9.3")

    // Hilt
    implementation("com.google.dagger:hilt-android:2.60.1")
    ksp("com.google.dagger:hilt-android-compiler:2.60.1")
    implementation("androidx.hilt:hilt-lifecycle-viewmodel-compose:1.4.0")

    // Media
    implementation("androidx.media:media:1.8.0")
    // Optional phone-only SuperLyric publisher (Android 26+, service required).
    // Upstream 4.0 JitPack AAR SHA-256: 251298c537ecc9eb1429a0f78e20c248d5944040d229e7e5283bdf9283d48493
    implementation("com.github.HChenX:SuperLyricApi:4.0")

    // Media3
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")

    // Coil
    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.6.3")

    // DataStore
    implementation("androidx.datastore:datastore-preferences:1.3.0")

    // Ktor
    implementation("io.ktor:ktor-client-android:3.6.2")
    implementation("io.ktor:ktor-client-okhttp:3.6.2")
    implementation("io.ktor:ktor-client-content-negotiation:3.6.2")
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.6.2")
    implementation("io.ktor:ktor-client-logging:3.6.2")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("io.mockk:mockk:1.14.13")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
