pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "speedo-car"
include(":core")
include(":app")
// On-device AI: llama.cpp (language model) and whisper.cpp (speech to text), each in its own
// module so their private copies of ggml never meet.
include(":llm")
include(":stt")
include(":obdprobe")
