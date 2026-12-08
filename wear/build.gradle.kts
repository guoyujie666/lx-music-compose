plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "cn.guoyujie666.music.compose.wear"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        // Keep the production ID aligned with the phone APK for future Wear Data Layer support.
        applicationId = "cn.guoyujie666.music.compose"
        minSdk = 30
        targetSdk = 35
        versionCode = 100003
        versionName = "0.2.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            // A sideloaded UI preview must not replace the phone app.
            applicationIdSuffix = ".wear.preview"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

dependencies {
    implementation(project(":playerappearance"))
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("androidx.navigation3:navigation3-runtime:1.2.2")
    implementation("androidx.navigation3:navigation3-ui:1.2.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-core:1.13.0")

    val wearCompose = "1.7.2"
    implementation("androidx.wear.compose:compose-foundation:$wearCompose")
    implementation("androidx.wear.compose:compose-material3:$wearCompose")
    implementation("androidx.wear.compose:compose-navigation3:$wearCompose")
    debugImplementation("androidx.wear.compose:compose-ui-tooling:$wearCompose")
    debugImplementation("androidx.compose.ui:ui-tooling")

    val horologist = "0.8.4-alpha"
    implementation("com.google.android.horologist:horologist-media-ui-material3:$horologist")
    implementation("com.google.android.horologist:horologist-media-ui-model:$horologist")
    implementation("com.google.android.horologist:horologist-audio-ui-material3:$horologist")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
}
