#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Builds the pinned llama.cpp for one platform into one library, once. Usage: build.sh iphonesimulator|iphoneos
set -eu
here=$(cd "$(dirname "$0")" && pwd); sdk=${1:-iphonesimulator}; src="$here/../../core-engine/src/main/cpp/llama.cpp"; out="$here/../build/llama/$sdk"; lib="$out/libfonebrew_llama_cpp.a"
[ -f "$src/CMakeLists.txt" ] || { echo "error: llama.cpp isn't here. Run: git submodule update --init core-engine/src/main/cpp/llama.cpp"; exit 1; }
[ -f "$lib" ] && exit 0
# A simulator has no graphics chip llama.cpp can rely on, so there it stays on the processor.
metal=OFF; [ "$sdk" = iphoneos ] && metal=ON
export PATH="$PATH:/opt/homebrew/bin:/usr/local/bin"; unset SDKROOT || true
cmake -S "$src" -B "$out/work" -G "Unix Makefiles" -DCMAKE_BUILD_TYPE=Release -DCMAKE_SYSTEM_NAME=iOS -DCMAKE_OSX_SYSROOT="$sdk" -DCMAKE_OSX_ARCHITECTURES=arm64 -DCMAKE_OSX_DEPLOYMENT_TARGET=17.0 \
  -DBUILD_SHARED_LIBS=OFF -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF -DGGML_BLAS=OFF -DGGML_METAL=$metal -DGGML_METAL_EMBED_LIBRARY=ON -DLLAMA_CURL=OFF \
  -DLLAMA_BUILD_COMMON=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_TOOLS=OFF -DLLAMA_BUILD_SERVER=OFF -DCMAKE_XCODE_ATTRIBUTE_CODE_SIGNING_ALLOWED=NO
cmake --build "$out/work" --target llama -j "$(sysctl -n hw.ncpu)"
libtool -static -o "$lib" $(find "$out/work" -name '*.a')
