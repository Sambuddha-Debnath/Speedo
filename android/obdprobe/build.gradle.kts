import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// "Speedo OBD probe": a small stand-alone app, separate from Speedo, that connects to an ELM327
// adapter, finds out what the car answers, and writes everything to Download/Speedo.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.speedo.obdprobe"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.speedo.obdprobe"
        minSdk = 26
        targetSdk = 34
        versionCode = buildNumber
        versionName = "0.1.$buildNumber"
    }

    signingConfigs {
        create("test") {
            storeFile = file("../app/speedo-test.keystore")
            storePassword = "speedotest"
            keyAlias = "speedo"
            keyPassword = "speedotest"
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.getByName("test") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { buildConfig = true }

    lint { abortOnError = false }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))
}
