# Speedo's speech-to-text: whisper.cpp, built from a pinned release, linked statically into
# libspeedo_stt.so with its symbols kept private (so the language model's ggml never clashes).
cmake_minimum_required(VERSION 3.22.1)
project(speedo_stt LANGUAGES C CXX)

set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(WHISPER_CURL OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
endif()

include(FetchContent)
FetchContent_Declare(whisper
    URL https://github.com/ggml-org/whisper.cpp/archive/refs/tags/v1.9.6.tar.gz)  # (DOWNLOAD_EXTRACT_TIMESTAMP needs CMake 3.24; the NDK ships 3.22)
FetchContent_MakeAvailable(whisper)

add_library(speedo_stt SHARED stt_jni.cpp)
target_link_libraries(speedo_stt PRIVATE whisper log android)
target_compile_options(speedo_stt PRIVATE -O3 -fvisibility=hidden)
target_link_options(speedo_stt PRIVATE -Wl,--exclude-libs,ALL -Wl,--gc-sections)
