// Builds SpeedoCore.xcframework from the same Kotlin the Android app uses (android/core), plus a
// small Swift-friendly facade (src/commonMain/.../ios/Speedo.kt), and the same engine as
// JavaScript for the web app (src/jsMain/.../web/SpeedoWeb.kt). The JVM target runs the
// Android core's unit tests against this build too.
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    kotlin("multiplatform") version "2.1.0"
}

kotlin {
    jvm()
    // The web app (web/, for iPhone Safari) uses the same engine compiled to JavaScript:
    // gradle -p ios/shared jsProductionLibraryCompileSync -> build/js/packages/speedo-shared/kotlin.
    // The web app on branch speedo-ai-v10 uses this JS build: run jsProductionLibraryCompileSync, copy
    // build/js/packages/speedo-shared/kotlin/*.mjs into its engine/ folder as .js (and fix the imports).
    js {
        nodejs()
        binaries.library()
        useEsModules()
    }
    val xcf = XCFramework("SpeedoCore")
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "SpeedoCore"
            isStatic = true
            xcf.add(this)
        }
    }
    sourceSets {
        commonMain { kotlin.srcDir("../../android/core/src/main/kotlin") }
        jvmTest {
            kotlin.srcDir("../../android/core/src/test/kotlin")
            dependencies { implementation("junit:junit:4.13.2") }
        }
    }
}
