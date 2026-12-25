#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Opens the window against the stand-in core on a virtual screen, runs a script of places to look at and
# saves a picture of each: tools/look.sh <program> <folder for pictures> [scene]
# CORE="java … dev.fonebrew.ubuntu.MainKt <data> <cache>" puts the real core in its place.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
program=$1 to=$2 scene=${3:-}
mkdir -p "$to"
FONEBREW_CORE="${CORE:-python3 $here/fake_core.py}" FAKE_SCENE=$scene FONEBREW_LOOK="${LOOKS:-$here/looks${scene:+-$scene}.json}" FONEBREW_LOOK_TO=$to \
  QT_QPA_PLATFORM=${QT_QPA_PLATFORM:-xcb} QT_QUICK_BACKEND=${QT_QUICK_BACKEND:-} timeout 100 xvfb-run -a -s "-screen 0 1000x1100x24" "$program"
