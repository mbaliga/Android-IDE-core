#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Gathers what the package needs besides C++, for the processor this runs on: the core's jars, a small
# Java runtime with only the modules they use, the header the model library needs, and a shell with tools.
#   package/parts.sh          writes ubuntu-touch/build/parts/<arch>
# Needs a JDK 21 in JAVA_HOME, and apt for busybox (Ubuntu's own static build, checked by apt's signatures).
set -euo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
arch=$(dpkg --print-architecture)
to=$here/build/parts/$arch
rm -rf "$to"
mkdir -p "$to/jni" "$to/tools" "$to/licences"

cp -r "$here/core/build/jars" "$to/jars"

# What the jars ask for, as jdeps sees it, and what they only ask for by name while running.
modules=$("$JAVA_HOME/bin/jdeps" --multi-release 21 --ignore-missing-deps --print-module-deps "$to"/jars/*.jar | grep -E '^java\.[a-z.,_]+$' | tail -1)
[ -n "$modules" ] || { echo "jdeps named no modules."; exit 1; }
modules=$modules,jdk.crypto.ec,jdk.unsupported
echo "modules: $modules"
"$JAVA_HOME/bin/jlink" --add-modules "$modules" --output "$to/jre" --strip-java-debug-attributes --no-header-files --no-man-pages --compress=zip-6 --generate-cds-archive
cp -r "$JAVA_HOME/include/." "$to/jni/"

# Phones on 20.04 have glibc 2.31, and this Java has to start there too.
needs=$(find "$to/jre" -type f \( -name '*.so' -o -path '*/bin/*' \) -exec objdump -T {} + 2>/dev/null | grep -o 'GLIBC_[0-9.]*' | sort -Vu | tail -1 || true)
echo "Java: $(sed -n 's/^IMPLEMENTOR=//p' "$JAVA_HOME/release") $(sed -n 's/^JAVA_RUNTIME_VERSION=//p' "$JAVA_HOME/release"), needs ${needs:-nothing I could read}"
[ -n "$needs" ] && [ "$(printf '%s\n' "$needs" GLIBC_2.31 | sort -V | tail -1)" = GLIBC_2.31 ] || { echo "This Java is too new for 20.04."; exit 1; }

# Java keeps what it loads at every start in one file, ready to use, so Fonebrew opens sooner.
try=$(mktemp -d)
printf '%s\n' '{"op":"watch","key":"a","topic":"chat"}' '{"op":"watch","key":"b","topic":"look"}' '{"op":"watch","key":"c","topic":"chats"}' '{"op":"watch","key":"d","topic":"todo"}' '{"op":"watch","key":"e","topic":"loops"}' '{"op":"watch","key":"f","topic":"projects"}' >"$try/asks"
(cat "$try/asks"; sleep 8) | "$to/jre/bin/java" -XX:+UseSerialGC -XX:ArchiveClassesAtExit="$to/fonebrew.jsa" -Djava.awt.headless=true -Djava.io.tmpdir="$try" \
  -cp "$to/jars/fonebrew-core.jar" dev.fonebrew.ubuntu.MainKt "$try/data" "$try/cache" | cut -c1-300
rm -rf "$try"

# Ubuntu Touch lets a package run only its own programs, so the shell and the usual tools come along.
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
(cd "$work" && apt-get download busybox-static && dpkg-deb -x busybox-static_*.deb x && dpkg-deb -f busybox-static_*.deb Version >version)
cp "$work/x/bin/busybox" "$to/tools/busybox" 2>/dev/null || cp "$work/x/usr/bin/busybox" "$to/tools/busybox"
for name in $("$to/tools/busybox" --list); do [ "$name" = busybox ] || ln -s busybox "$to/tools/$name"; done
cp "$work/x/usr/share/doc/busybox-static/copyright" "$to/licences/busybox.txt"
echo "BusyBox $(cat "$work/version") as built by Ubuntu. Its source: https://launchpad.net/ubuntu/+source/busybox" >>"$to/licences/busybox.txt"
cp -rL "$to/jre/legal" "$to/licences/java"
rm -rf "$to/jre/legal"
# What the libraries' own licences ask to be passed on.
for jar in "$to"/jars/*.jar; do
  name=$(basename "$jar" .jar)
  for f in $(unzip -Z1 "$jar" | grep -iE '^(META-INF/)?(LICENSE|LICENCE|NOTICE|COPYING)[^/]*$' || true); do
    mkdir -p "$to/licences/libraries/$name"
    unzip -p "$jar" "$f" >"$to/licences/libraries/$name/$(basename "$f")"
  done
done
du -sh "$to"/*
