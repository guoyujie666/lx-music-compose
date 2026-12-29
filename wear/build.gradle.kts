plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
    id("io.github.takahirom.roborazzi")
    id("cc.star0.wear.lib.cnwearoverlay") version "1.3.1"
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
    namespace = "cn.guoyujie666.music.compose.wear"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "cn.guoyujie666.music.compose.wear"
        // Horologist, Wear Tiles and ProtoLayout require API 26.
        minSdk = 26
        targetSdk = 35
        versionCode = providers.gradleProperty("lxVersionCode").get().toInt()
        versionName = providers.gradleProperty("lxVersionName").get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
        debug {
            applicationIdSuffix = ".preview"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // 与手机端共用同一把 release 密钥；材料缺失时产出 unsigned，不静默用 debug 签名
            signingConfig = if (releaseSigningReady) signingConfigs.getByName("release") else null
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // CI ships ARM watches only. Keep the normal debug APK usable on x86 emulators.
    if (providers.gradleProperty("wearArmPackages").orNull == "true") {
        splits {
            abi {
                isEnable = true
                reset()
                include("arm64-v8a", "armeabi-v7a")
                isUniversalApk = true
            }
        }
        packaging {
            jniLibs.excludes += setOf("**/x86/**", "**/x86_64/**")
        }
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperties["robolectric.pixelCopyRenderMode"] = "hardware"
            }
        }
    }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

roborazzi {
    outputDir.set(file("src/test/snapshots/images"))
}

dependencies {
    implementation(project(":core"))
    implementation(project(":playerappearance"))
    implementation(project(":wearsync"))
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    testImplementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.media3:media3-database:1.11.1")
    implementation("androidx.media3:media3-datasource:1.11.1")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("androidx.navigation3:navigation3-runtime:1.2.2")
    implementation("androidx.navigation3:navigation3-ui:1.2.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-core:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")

    // Hilt (shares :core singletons without pulling phone Material3)
    implementation("com.google.dagger:hilt-android:2.60.1")
    ksp("com.google.dagger:hilt-android-compiler:2.60.1")

    // Ktor client engine & serialization for :core providers
    implementation("io.ktor:ktor-client-okhttp:3.6.2")
    implementation("io.ktor:ktor-client-content-negotiation:3.6.2")
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.6.2")
    implementation("io.ktor:ktor-client-logging:3.6.2")

    // Coil3 for artwork/thumbnails
    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.6.3")
    implementation("com.google.zxing:core:3.5.4")

    // Wear Compose Material 3, Horologist Material 3, Ongoing Activity & ProtoLayout Material 3 Tile (no phone Material3)
    implementation("io.github.guoyujie666:wear-compose-m3-square:0.1.1")
    val wearCompose = "1.7.2"
    implementation("androidx.wear.compose:compose-foundation:$wearCompose")
    implementation("androidx.wear.compose:compose-material3:$wearCompose")
    implementation("androidx.wear.compose:compose-navigation3:$wearCompose")
    implementation("androidx.wear:wear-ongoing:1.1.0")
    implementation("androidx.wear.tiles:tiles:1.6.2")
    implementation("androidx.wear.protolayout:protolayout:1.4.2")
    implementation("androidx.wear.protolayout:protolayout-expression:1.4.2")
    implementation("androidx.wear.protolayout:protolayout-material3:1.4.2")
    debugImplementation("androidx.wear.compose:compose-ui-tooling:$wearCompose")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    val horologist = "0.8.4-alpha"
    implementation("com.google.android.horologist:horologist-media-ui-material3:$horologist")
    implementation("com.google.android.horologist:horologist-media-ui-model:$horologist")
    implementation("com.google.android.horologist:horologist-audio-ui-material3:$horologist")
    // SystemAudioRepository takes MediaRouter in its public constructor; Horologist's runtime dependency is not exposed to Kotlin compilation.
    implementation("androidx.mediarouter:mediarouter:1.8.1")
    implementation("androidx.media:media:1.8.0") // Align with the existing app/runtime media version.

    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.robolectric:robolectric:4.18.1")
    val roborazzi = "1.81.0"
    testImplementation("io.github.takahirom.roborazzi:roborazzi:$roborazzi")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:$roborazzi")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-junit-rule:$roborazzi")

    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
}
