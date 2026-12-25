#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Uses the window with a real pointer and keyboard on a virtual screen, against the stand-in core, and
# reads from what the window asked for whether it worked: tools/use.sh <program>
# Needs xvfb-run, xdotool and openbox.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
if [ -z "${USE_INSIDE:-}" ]; then USE_INSIDE=1 QT_QPA_PLATFORM=xcb exec timeout 60 xvfb-run -a -s "-screen 0 1000x1100x24" "$0" "$@"; fi
log=$(mktemp)
openbox >/dev/null 2>&1 &
sleep 1
FONEBREW_CORE="python3 $here/fake_core.py" FAKE_LOG=$log "$1" 2>/dev/null &
app=$!
trap 'kill $app' EXIT
sleep 2
w=$(xdotool search --onlyvisible --pid $app | tail -1)
xdotool windowactivate "$w"
sleep 0.4
tap() { xdotool mousemove --window "$w" "$1" "$2"; sleep 0.1; xdotool click 1; sleep 0.5; }
swipe() {
  xdotool mousemove --window "$w" "$1" "$2" mousedown 1
  for i in 1 2 3 4 5 6 7 8; do xdotool mousemove --window "$w" $(($1 + ($3 - $1) * i / 8)) $(($2 + ($4 - $2) * i / 8)); sleep 0.02; done
  xdotool mouseup 1; sleep 0.8
}
asked() { if grep -q "$2" "$log"; then echo "ok  $1"; else echo "FAILED  $1"; cat "$log"; exit 1; fi; }
tap 180 800
xdotool type --delay 15 "Hello there"
xdotool key Return
sleep 0.8
asked "a typed message is sent with Return" '"text": "Hello there"}, "id": "[0-9]*", "op": "chat.send"'
swipe 60 400 330 400
tap 160 415
asked "a swipe brings Chats, and a tap there opens one" '"op": "chat.open"'
swipe 200 60 200 600
asked "a swipe down brings To-do" '"topic": "todo"'
