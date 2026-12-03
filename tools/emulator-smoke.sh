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

adb shell am start -W -n "$pkg/.MainActivity" > "$out/start.txt" 2>&1
sleep 5;  shot 01-launch
tapf 50 60; sleep 1; shot 02-tap-1
tapf 50 60; sleep 2; shot 03-tap-2
for i in 1 2 3 4 5 6; do tapf 50 60; sleep 0.4; done
sleep 4;  shot 04-after-taps
adb shell input keyevent KEYCODE_BACK; sleep 1.5; shot 05-after-back
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell am start -n "$pkg/.MainActivity" > /dev/null 2>&1; sleep 5; shot 06-resumed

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
