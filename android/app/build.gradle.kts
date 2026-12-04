import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.speedo.car"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.speedo.car"
        minSdk = 26
        targetSdk = 34
        versionCode = buildNumber
        versionName = "0.5.$buildNumber"
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    signingConfigs {
        // A fixed TEST key, committed on purpose, so each new test build installs over the last one.
        // Replace with a private key (repository secret) before any public release.
        create("test") {
            storeFile = file("speedo-test.keystore")
            storePassword = "speedotest"
            keyAlias = "speedo"
            keyPassword = "speedotest"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("test")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("test")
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

    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }

    lint {
        abortOnError = false
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":llm"))
    implementation(project(":stt"))

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Map: MapLibre (BSD-2) with OpenFreeMap vector tiles (no key).
    implementation("org.maplibre.gl:android-sdk:11.8.0")
    implementation("com.google.zxing:core:3.5.3")
    // Location: Google's fused provider (same engine as Google Maps), with an Android fallback.
    implementation("com.google.android.gms:play-services-location:21.3.0")
}
