# Native build for the llama.cpp JNI bridge (fonebrew_llama) and the local-terminal PTY bridge
# (fonebrew_pty). Both are wired into app/build.gradle.kts via the same externalNativeBuild block
# (one CMakeLists.txt, two SHARED library targets -- AGP packages every target this file
# produces). fonebrew_llama requires the NDK and the llama.cpp submodule checked out at
# ./llama.cpp; fonebrew_pty has no external dependency beyond bionic's POSIX pty calls.

cmake_minimum_required(VERSION 3.22.1)
project(fonebrew_llama LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# CRITICAL: the Android debug variant builds native code at -O0, which makes
# llama.cpp 10-50x slower. Force real optimization regardless of build type, and
# enable the arm64 CPU features the target SoC has — dotprod + i8mm give
# the big speedups for quantized matmul. (These instructions require a modern
# arm64 core; this app targets such devices and gates downloads by spec.)
add_compile_options(-O3 -march=armv8.2-a+dotprod+i8mm+fp16)

# The same commit must give the same bytes wherever it is built (docs/reproducible-builds.md): no path
# of the build machine in the library, and no id made from one.
add_compile_options(-ffile-prefix-map=${CMAKE_SOURCE_DIR}=src -ffile-prefix-map=${CMAKE_BINARY_DIR}=build
    -ffile-prefix-map=${CMAKE_ANDROID_NDK}=ndk)
add_link_options(-Wl,--build-id=none)

# --- llama.cpp build options (set before add_subdirectory) ---
# GGML_NATIVE must be OFF when cross-compiling (no -march=native on the host CPU).
set(GGML_NATIVE      OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP      OFF CACHE BOOL "" FORCE)  # NDK has no libomp by default
set(LLAMA_CURL       OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS    OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS    OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER   OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS    OFF CACHE BOOL "" FORCE)

add_subdirectory(llama.cpp)

add_library(fonebrew_llama SHARED llama_jni.cpp)

find_library(log-lib log)

target_link_libraries(fonebrew_llama
    llama
    ${log-lib})

# On-device embeddings (semantic search): a separate translation unit in the SAME library, so it
# shares the one llama.cpp build and the -march flags above. Own context + mutex; see the file.
target_sources(fonebrew_llama PRIVATE llama_embed_jni.cpp)

# The PTY bridge is plain C/C++ against bionic -- no llama.cpp/GGML dependency, so it isn't
# affected by the -march tuning above (harmless either way; it's a tiny, non-hot-path file).
add_library(fonebrew_pty SHARED pty_exec.cpp)

target_link_libraries(fonebrew_pty
    ${log-lib})
