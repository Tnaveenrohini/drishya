#!/bin/bash
# CI only: does the phone copy install, open and play?
P=com.nexwavestudio.nexplay.test
adb install -r -g apk/*.apk
adb shell mkdir -p /sdcard/Movies/Clips; for f in media/*.mp4; do adb push -q "$f" /sdcard/Movies/Clips/; done
adb shell content call --method scan_volume --uri content://media --arg external_primary
mkdir -p pop; shot() { adb exec-out screencap -p > "pop/$1.png"; }
adb shell am start -n $P/com.drishya.player.SplashActivity; sleep 15; shot t_home; echo "pid $(adb shell pidof $P)"
adb shell input tap 400 2210; sleep 4; shot t_music
adb shell input tap 680 2210; sleep 4; shot t_downloads
adb shell input tap 900 2210; sleep 4; shot t_settings
id=$(adb shell content query --uri content://media/external/video/media --projection _id | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | tail -1)
adb shell am start -a android.intent.action.VIEW -d content://media/external/video/media/$id -t video/mp4 -n $P/com.drishya.player.PlayerActivity; sleep 8; shot t_video
echo "pid $(adb shell pidof $P)"; adb shell dumpsys media_session | grep -A12 "package=$P" | grep state=
adb logcat -d -b crash | grep -E "AndroidRuntime|libc" | head -30
for f in pop/*.png; do j=${f%.png}.jpg; ffmpeg -loglevel error -y -i $f -vf scale=iw/3:-1 -q:v 6 $j; echo "IMG_BEGIN $(basename $j)"; base64 -w 3000 $j | sed 's/^/IMG| /'; echo IMG_END; done
