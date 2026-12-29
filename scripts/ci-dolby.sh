#!/usr/bin/env bash
# CI only: cut / shrink / save audio from films whose sound the phone cannot decode itself.
set -u
PART=${1:-a}
PKG=com.nexwavestudio.nexplay; A=com.drishya.player; mkdir -p pop
OLD=$(find old -name '*.apk' | head -1); NEW=$(find new -name '*.apk' | head -1)
mk() { ffmpeg -loglevel error -y -f lavfi -i "testsrc2=s=1920x1080:r=24" -f lavfi -i "sine=f=300,volume=2" -t 40 -c:v libx265 -preset ultrafast -x265-params log-level=error -pix_fmt $2 -ac 6 -c:a $3 -strict -2 "$1.mkv"; }
mk eac3 yuv420p10le eac3; mk dts yuv420p dca; mk truehd yuv420p truehd; mk ac3 yuv420p ac3
adb root >/dev/null; sleep 3
adb shell settings put global hide_error_dialogs 1; adb shell am force-stop com.google.android.apps.nexuslauncher
shot() { adb exec-out screencap -p > "pop/$1.png"; echo "SHOT $1"; }
tapt() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > u.xml; python3 - "$1" <<'PY' > pt.txt
import re,sys
for n in re.findall(r'<node[^>]*>',open('u.xml',errors='ignore').read()):
    if re.search(r'(?:text|content-desc)="[^"]*'+re.escape(sys.argv[1]),n):
        a=list(map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups())); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
PY
  if [ -s pt.txt ]; then echo "TAP $1"; adb shell input tap $(cat pt.txt); else echo "MISS $1"; fi; }
scan() { adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1; sleep 2; }
film() { adb shell "rm -rf /sdcard/Movies/* /sdcard/Music/*"; adb shell mkdir -p /sdcard/Movies/Trips; adb push -q $1.mkv "/sdcard/Movies/Trips/$1.mkv"; scan; }
screen() { adb shell input keyevent HOME; adb shell am force-stop com.android.intentresolver; adb shell am force-stop $PKG; adb shell am start -n "$PKG/$A.MainActivity" --es debug_screen $1 >/dev/null; }
result() { for i in $(seq 1 ${3:-60}); do sleep 1; adb shell "find /sdcard/Movies /sdcard/Music -type f -name '*$2'" | grep -q . && break; done; sleep 2
  adb shell "find /sdcard/Movies /sdcard/Music -type f -name '*$2'" | tr -d '\r' | while read -r f; do adb pull -q "$f" "out_$1" </dev/null; done
  if [ -f "out_$1" ]; then echo "PASS $1 after ${i}s: $(ffprobe -v error -show_entries stream=codec_name,channels,height,duration -of csv=p=0 out_$1 | tr '\n' ' ') $(ffmpeg -hide_banner -i out_$1 -vn -af volumedetect -f null - 2>&1 | grep -oE 'mean_volume.*|max_volume.*' | tr '\n' ' ')"; else echo "FAIL $1"; fi; }
setup() { adb uninstall $PKG >/dev/null 2>&1; adb install "$1" | tail -1; for p in READ_MEDIA_VIDEO READ_MEDIA_AUDIO POST_NOTIFICATIONS; do adb shell pm grant $PKG android.permission.$p; done; }
if [ "$PART" = a ]; then setup "$OLD"; film eac3; screen clip; sleep 10; tapt "Make and share"; sleep 3; shot old_toast; result OLD_eac3 _status_0.mp4 10; fi
setup "$NEW"
[ "$PART" = a ] && L="eac3 dts" || L="truehd ac3"
for f in $L; do film $f; screen clip; sleep 9; tapt "Make and share"; result clip_$f _status_0.mp4; shot clip_$f; done
if [ "$PART" = b ]; then film eac3; screen audio; result audio_eac3 .m4a; screen shrink; result shrink_eac3 _whatsapp.mp4 90; shot shrink_eac3; fi
adb logcat -d | grep -iE "ExportException|TransformerInternal.*error|MediaMuxer.*E " | tail -20
echo "CRASHES:"; adb logcat -d -b crash | tail -40
for f in pop/*.png; do ffmpeg -loglevel error -y -i "$f" -vf "scale=iw/2:-1" -q:v 4 "${f%.png}.jpg"; echo "IMG_BEGIN $(basename ${f%.png}.jpg)"; base64 -w 3000 "${f%.png}.jpg" | sed 's/^/IMG| /'; echo "IMG_END"; done
exit 0
