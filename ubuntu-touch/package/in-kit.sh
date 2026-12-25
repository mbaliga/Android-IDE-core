#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Clickable runs this inside the Ubuntu Touch kit (see ../clickable.yaml). It compiles the window and the
# model library and lays out the package in $INSTALL_DIR. parts.sh has to have run before.
set -euo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
parts=$here/build/parts/$ARCH
[ -d "$parts/jre" ] || { echo "Run package/parts.sh first."; exit 1; }
jobs=$(nproc)

cmake -S "$here/app" -B "$BUILD_DIR/window" -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$INSTALL_DIR"
cmake --build "$BUILD_DIR/window" -j"$jobs"
cmake --install "$BUILD_DIR/window" --strip

# Each name is one that app/src/main.cpp looks for, from the plainest to the fastest.
case $ARCH in
  arm64) kinds="plain:armv8-a dot:armv8.2-a+dotprod+fp16 i8mm:armv8.2-a+dotprod+i8mm+fp16" ;;
  amd64) kinds="plain:x86-64 avx2:x86-64-v3" ;;
esac
for k in $kinds; do
  name=${k%%:*} march=${k#*:}
  # The older kit's compiler doesn't know every kind.
  if ! echo 'int main(){}' | "${CXX:-c++}" -march="$march" -x c++ -c -o /dev/null - 2>/dev/null; then echo "no $name with this compiler"; continue; fi
  cmake -S "$here/native" -B "$BUILD_DIR/model-$name" -DFONEBREW_MARCH="$march" -DJNI="$parts/jni"
  cmake --build "$BUILD_DIR/model-$name" --target fonebrew_llama -j"$jobs"
  mkdir -p "$INSTALL_DIR/core/model/$name"
  cp "$BUILD_DIR/model-$name/libfonebrew_llama.so" "$INSTALL_DIR/core/model/$name/"
done

cp -a "$parts/jars" "$parts/jre" "$parts/tools" "$parts/fonebrew.jsa" "$INSTALL_DIR/core/"
cp -a "$parts/licences" "$INSTALL_DIR/licences"
cp "$here/../LICENSE" "$INSTALL_DIR/licences/fonebrew.txt"
cp "$here/../NOTICE" "$INSTALL_DIR/licences/notice.txt"
cp "$here/../core-engine/src/main/cpp/llama.cpp/LICENSE" "$INSTALL_DIR/licences/llama.cpp.txt"
cp "$here/../docs/licenses/plus-jakarta-sans-OFL.txt" "$INSTALL_DIR/licences/plus-jakarta-sans.txt"
cp "$here/package/fonebrew.png" "$here/package/fonebrew.desktop" "$here/package/fonebrew.apparmor" "$INSTALL_DIR/"
sed "s/@VERSION@/$(cat "$here/VERSION")/" "$here/package/manifest.json" >"$INSTALL_DIR/manifest.json"
chmod -R u+w "$INSTALL_DIR"
