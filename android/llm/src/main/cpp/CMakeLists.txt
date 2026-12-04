# Speedo's language model: llama.cpp, built from a pinned release, linked statically into
# libspeedo_llm.so with its symbols kept private (so the speech library's ggml never clashes).
cmake_minimum_required(VERSION 3.22.1)
project(speedo_llm LANGUAGES C CXX)

set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    # Snapdragon 855+ (Cortex-A76 cores): dot-product and half-float instructions.
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
endif()

include(FetchContent)
FetchContent_Declare(llama
    URL https://github.com/ggml-org/llama.cpp/archive/refs/tags/b12980.tar.gz)  # (DOWNLOAD_EXTRACT_TIMESTAMP needs CMake 3.24; the NDK ships 3.22)
FetchContent_MakeAvailable(llama)

add_library(speedo_llm SHARED llm_jni.cpp)
target_link_libraries(speedo_llm PRIVATE llama log android)
target_compile_options(speedo_llm PRIVATE -O3 -fvisibility=hidden)
target_link_options(speedo_llm PRIVATE -Wl,--exclude-libs,ALL -Wl,--gc-sections)
