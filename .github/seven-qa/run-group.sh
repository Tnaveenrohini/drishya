#!/usr/bin/env bash
set -u
mkdir -p qa-output
trap 'adb logcat -d -b crash >qa-output/crash.txt || true; adb exec-out screencap -p >qa-output/final.png || true' EXIT
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
if [ "$1" = compare ]; then
  adb install -r -g app/build/outputs/apk/debug/app-debug.apk
  adb shell am start -W -n com.flikk.player/com.drishya.player.SplashActivity
  (cd .github/seven-qa/compare; python3 run.py)
  ret=$?
  cp .github/seven-qa/compare/compare-ui.xml qa-output/ 2>/dev/null || true
  exit "$ret"
elif [ "$1" = library ]; then
  ret=0
  python3 .github/seven-qa/search/run.py || ret=1
  adb shell am force-stop com.flikk.player
  adb shell am start -W -n com.flikk.player/com.drishya.player.SplashActivity
  python3 .github/seven-qa/wifi_screen.py || ret=1
  adb shell am force-stop com.flikk.player
  adb shell am start -W -n com.flikk.player/com.drishya.player.SplashActivity
  (cd .github/seven-qa/compare; python3 run.py) || ret=1
  cp .github/seven-qa/compare/compare-ui.xml qa-output/ 2>/dev/null || true
  exit "$ret"
else
  ret=0
  /usr/bin/python3 .github/seven-qa/pip/run.py || ret=1
  adb shell am force-stop com.flikk.player
  python3 .github/seven-qa/player_tools.py || ret=1
  exit "$ret"
fi
