// Builds SpeedoCore.xcframework from the same Kotlin the Android app uses (android/core), plus a
// small Swift-friendly facade (src/commonMain/.../ios/Speedo.kt). The JVM target runs the
// Android core's unit tests against this build too.
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    kotlin("multiplatform") version "2.1.0"
}

kotlin {
    jvm()
    // A quick non-JVM compile check of the shared code where no Kotlin/Native toolchain is available
    // (gradle -PjsCheck compileKotlinJs): it rejects java.* the same way the iOS build does.
    if (project.hasProperty("jsCheck")) js { nodejs() }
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
