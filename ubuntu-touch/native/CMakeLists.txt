# SPDX-License-Identifier: GPL-3.0-or-later
# llama.cpp and the Android app's own two files on top of it, built for Ubuntu Touch. Nothing is copied:
# the same sources and the same pinned llama.cpp as the Android build (core-engine/src/main/cpp).
cmake_minimum_required(VERSION 3.16)
project(fonebrew_native LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
if(NOT CMAKE_BUILD_TYPE)
  set(CMAKE_BUILD_TYPE Release)
endif()

# One library per kind of processor. The window reads what the phone has and picks (app/src/main.cpp).
set(FONEBREW_MARCH "" CACHE STRING "What to give -march")
if(FONEBREW_MARCH)
  add_compile_options(-march=${FONEBREW_MARCH})
endif()
add_compile_options(-O3 -ffile-prefix-map=${CMAKE_SOURCE_DIR}=src -ffile-prefix-map=${CMAKE_BINARY_DIR}=build)
add_link_options(-Wl,--build-id=none)

set(core "${CMAKE_CURRENT_SOURCE_DIR}/../../core-engine/src/main/cpp")
foreach(off GGML_NATIVE GGML_OPENMP LLAMA_CURL LLAMA_BUILD_TESTS LLAMA_BUILD_EXAMPLES LLAMA_BUILD_TOOLS LLAMA_BUILD_SERVER BUILD_SHARED_LIBS)
  set(${off} OFF CACHE BOOL "" FORCE)
endforeach()
if(CMAKE_SYSTEM_PROCESSOR MATCHES "x86_64|amd64")
  # llama.cpp switches these on by itself for x86, whatever -march says.
  string(FIND "${FONEBREW_MARCH}" "v3" v3)
  foreach(x GGML_AVX GGML_AVX2 GGML_FMA GGML_F16C GGML_BMI2)
    if(v3 GREATER -1)
      set(${x} ON CACHE BOOL "" FORCE)
    else()
      set(${x} OFF CACHE BOOL "" FORCE)
    endif()
  endforeach()
endif()
add_subdirectory("${core}/llama.cpp" llama.cpp EXCLUDE_FROM_ALL)

set(JNI "" CACHE PATH "The folder that has jni.h")
add_library(fonebrew_llama SHARED "${core}/llama_jni.cpp" "${core}/llama_embed_jni.cpp")
target_include_directories(fonebrew_llama PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}" "${JNI}" "${JNI}/linux")
target_link_libraries(fonebrew_llama PRIVATE llama)
# Only what Java calls is seen from outside.
target_link_options(fonebrew_llama PRIVATE -Wl,--exclude-libs,ALL -s)
