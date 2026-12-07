// Pure Kotlin: Apple ANCS/AMS protocol parsing and destination parsing. No Android classes,
// so it is unit-tested on the JVM.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

// Platform bits (the clock) live outside src/main so the iPhone build can share src/main as is.
sourceSets { main { kotlin.srcDir("src/platform/kotlin") } }
