#!/usr/bin/env bash
# Runs inside an Android emulator (started by reactivecircus/android-emulator-runner): installs the debug APK, launches it,
# takes screenshots at a few moments and dumps the log. Usage: tools/emulator-smoke.sh <apk> <out-dir>
# It never fails the job on a crash by itself; it writes a verdict file and the caller decides.
set -uo pipefail
apk="$1"; out="$2"
mkdir -p "$out"
pkg=app.arcskip

adb install -r "$apk" > "$out/install.txt" 2>&1 || { cat "$out/install.txt"; echo "INSTALL FAILED" > "$out/verdict.txt"; exit 1; }
adb logcat -c
size=$(adb shell wm size | tail -1 | sed 's/.*: //' | tr -d '\r')
w=${size%x*}; h=${size#*x}
echo "screen ${w}x${h}" > "$out/info.txt"
adb shell getprop ro.product.model >> "$out/info.txt"

shot() { adb exec-out screencap -p > "$out/$1.png"; }
tapf() { adb shell input tap "$(( w * $1 / 100 ))" "$(( h * $2 / 100 ))"; }

# the system's "Viewing full screen" tip would cover the game and dim it; mark it as already seen
adb shell settings put secure immersive_mode_confirmations confirmed > /dev/null 2>&1 || true
adb shell am start -W -n "$pkg/.MainActivity" > "$out/start.txt" 2>&1
sleep 5;  shot 01-menu
tapf 50 72; sleep 1.5; shot 02-howto
adb shell input keyevent KEYCODE_BACK; sleep 1
tapf 50 66; sleep 1.5; shot 03-settings
adb shell input keyevent KEYCODE_BACK; sleep 1
tapf 50 52; sleep 3; shot 04-play-start
for i in 1 2 3 4 5 6; do tapf 50 60; sleep 0.7; done
shot 05-playing
adb shell input keyevent KEYCODE_BACK; sleep 1.5; shot 06-paused
adb shell input keyevent KEYCODE_BACK; sleep 5; shot 07-resumed
sleep 22; shot 08-later
sleep 12; shot 09-gameover
adb shell input keyevent KEYCODE_BACK; sleep 2; shot 10-back-to-menu
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell am start -n "$pkg/.MainActivity" > /dev/null 2>&1; sleep 5; shot 11-returned

adb logcat -d > "$out/logcat.txt" 2>&1
if grep -q "FATAL EXCEPTION" "$out/logcat.txt"; then
  echo "CRASH" > "$out/verdict.txt"
  grep -A 25 "FATAL EXCEPTION" "$out/logcat.txt" | head -60 > "$out/crash.txt"
elif ! adb shell pidof "$pkg" > /dev/null 2>&1; then
  echo "NOT RUNNING" > "$out/verdict.txt"
else
  echo "RUNNING" > "$out/verdict.txt"
fi
cat "$out/verdict.txt"
