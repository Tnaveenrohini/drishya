#!/usr/bin/env bash
# CI only: screenshots of the Christmas and New Year festival looks on Home.
set -u
PKG=com.nexwavestudio.nexplay; A=com.drishya.player; OUT=fest; mkdir -p $OUT
adb root >/dev/null; sleep 3
adb shell mkdir -p /sdcard/Movies/Trips
i=0; for name in "Goa Beach Trip" "Family Dinner" "Hyderabad Lights" "Birthday Cake"; do
  i=$((i+1)); ffmpeg -loglevel error -y -f lavfi -i "mandelbrot=s=1280x720:r=25:start_scale=$((i*2)):inner=convergence" -f lavfi -i "sine=frequency=$((200+i*90)):duration=20" -t 20 -c:v libx264 -pix_fmt yuv420p -c:a aac "$name.mp4"
  adb push -q "$name.mp4" "/sdcard/Movies/Trips/$name.mp4"; done
adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1
for p in READ_MEDIA_VIDEO READ_MEDIA_AUDIO POST_NOTIFICATIONS; do adb shell pm grant $PKG android.permission.$p || true; done
adb shell settings put global auto_time 0
adb shell "settings put global sysui_demo_allowed 1; am broadcast -a com.android.systemui.demo -e command enter; am broadcast -a com.android.systemui.demo -e command clock -e hhmm 1930; am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false; am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4; am broadcast -a com.android.systemui.demo -e command notifications -e visible false" >/dev/null
sleep 8
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "SHOT $1 $(stat -c %s "$OUT/$1.png")"; }
run() { # name date(MMDDhhmmYYYY) locale
  adb shell am force-stop $PKG
  adb shell date "$2.00" >/dev/null
  adb shell cmd locale set-app-locales $PKG --locales "$3" >/dev/null 2>&1
  adb shell am start -n "$PKG/$A.SplashScreenActivity" >/dev/null
  sleep 4.5; shot "${1}_a"; sleep 1.2; shot "${1}_b"; sleep 9; shot "${1}_c"
}
run christmas_en 122019302026 en
run christmas_te 122019302026 te
run newyear_en 123119302026 en
run newyear_te 123119302026 te
run newyear_hi 010110002027 hi
run normal_en 121019302026 en
adb shell date "$(date -u +%m%d%H%M%Y).00" >/dev/null
for f in $OUT/*.png; do echo "IMG_BEGIN $(basename $f)"; base64 -w 3000 "$f" | sed 's/^/IMG| /'; echo "IMG_END"; done
