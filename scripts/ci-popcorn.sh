#!/usr/bin/env bash
# CI only: popcorn download screen, Wi-Fi only, status clip / GIF, recap, backup.
set -u
PKG=com.nexwavestudio.nexplay; A=com.drishya.player; OUT=pop; mkdir -p $OUT
D=/data/data/$PKG; HASH=$(cat hash.txt); NAME="Filmi Play sample video.mp4"
PART=${1:-a}
adb root >/dev/null; sleep 3
adb shell settings put global hide_error_dialogs 1; adb shell am force-stop com.google.android.apps.nexuslauncher
adb shell mkdir -p /sdcard/Movies/Trips
for i in 1 2 3; do ffmpeg -loglevel error -y -f lavfi -i "mandelbrot=s=1280x720:r=25:start_scale=$((i*2)):inner=convergence" -f lavfi -i "sine=frequency=$((200+i*90)):duration=40" -t 40 -c:v libx264 -pix_fmt yuv420p -c:a aac "Goa $i.mp4"; adb push -q "Goa $i.mp4" "/sdcard/Movies/Trips/Goa $i.mp4"; done
adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1
for p in READ_MEDIA_VIDEO READ_MEDIA_AUDIO POST_NOTIFICATIONS; do adb shell pm grant $PKG android.permission.$p || true; done
sleep 5
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "SHOT $1"; }
tapt() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > u.xml; python3 - "$1" <<'PY' > pt.txt
import re,sys
for n in re.findall(r'<node[^>]*>',open('u.xml',errors='ignore').read()):
    if re.search(r'(?:text|content-desc|resource-id)="[^"]*'+re.escape(sys.argv[1]),n):
        a=list(map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups())); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
PY
  if [ -s pt.txt ]; then echo "TAP $1 $(cat pt.txt)"; adb shell input tap $(cat pt.txt); else echo "MISS $1"; return 1; fi; }
main() { adb shell input keyevent BACK; adb shell input keyevent BACK; adb shell input keyevent HOME; adb shell am force-stop $PKG; adb shell am force-stop com.android.intentresolver; adb shell am start -n "$PKG/$A.MainActivity" --es debug_screen "$1" >/dev/null; sleep "${2:-9}"; }
dl() { adb shell am force-stop $PKG; adb shell am start -n "$PKG/$A.DownloaderActivity" --ei "${TABKEY:-tab}" 1 >/dev/null; sleep 5; tapt Torrents || tapt "టొరెంట్స్"; sleep 4; }
adb logcat -c
tapt Wait
if [ "$PART" = a ]; then

main recap; shot recap_en; adb shell input keyevent BACK
adb shell cmd locale set-app-locales $PKG --locales te; main recap; shot recap_te
adb shell cmd locale set-app-locales $PKG --locales en
main playlist 7; main backup 8; adb logcat -d -s NexBackup:I | tail -3; adb shell "head -c 900 $D/files/debug-backup.json"; echo
main clip; shot clip_status; tapt "Make and share"; sleep 25; shot clip_after
main clip; adb shell input tap 770 1429; sleep 2; shot clip_gif; tapt "Make and share"; sleep 30; shot gif_after
adb shell "ls -la '/sdcard/Movies/Filmi Play' '/sdcard/Pictures/Filmi Play'"
adb pull -q "/sdcard/Pictures/Filmi Play" gifs; adb pull -q "/sdcard/Movies/Filmi Play" clips
for f in gifs/*.gif clips/*.mp4; do [ -f "$f" ] && ffprobe -v error -show_entries stream=codec_name,width,height,nb_frames,duration -of csv "$f"; done
main me 7; shot me; adb shell input swipe 540 1900 540 300 400; sleep 2; adb shell input swipe 540 1900 540 300 400; sleep 2; shot me2

fi
if [ "$PART" = b ]; then
# a torrent whose file is 42 % there
U=$(adb shell stat -c %u $D); 
seed() { adb shell am force-stop $PKG; adb shell mkdir -p "$D/files/torrent-payloads/$HASH" "$D/files/torrents"
  adb push -q "$1" "$D/files/torrent-payloads/$HASH/x"; adb shell "mv '$D/files/torrent-payloads/$HASH/x' '$D/files/torrent-payloads/$HASH/$NAME'"
  adb push -q demo.torrent "$D/files/torrents/$HASH.torrent"
  printf '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map><string name="src">%s</string></map>\n' "/data/user/0/$PKG/files/torrents/$HASH.torrent" > t.xml
  adb push -q t.xml $D/shared_prefs/torrents.xml; adb shell "chown -R $U:$U $D/files $D/shared_prefs; restorecon -R $D"; }
seed part.bin; dl; shot dl_list
adb shell input tap 400 1092; sleep 2; shot pop_paused
adb shell input tap 540 2180; sleep 6; shot pop_run1; sleep 0.6; shot pop_run2
adb shell input tap 540 2180; sleep 3; shot pop_paused2
adb shell input tap 540 2180; sleep 2
adb shell input keyevent BACK; sleep 2; shot dl_running
adb shell input tap 1010 215; adb shell svc wifi disable; sleep 6; shot dl_waitwifi
adb shell cmd connectivity get-default-network 2>/dev/null | head -2; adb shell svc wifi enable; sleep 8; shot dl_wifiback; adb shell input tap 1010 215
adb shell cmd locale set-app-locales $PKG --locales te; dl; adb shell input tap 400 1092; sleep 1; adb shell input tap 540 2180; sleep 4; shot pop_te
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 5; shot pop_land; adb shell settings put system user_rotation 0
adb shell cmd locale set-app-locales $PKG --locales en
seed "share/$NAME"; dl; adb shell input tap 400 1092; sleep 2; adb shell input tap 540 2180; sleep 1; for i in 1 2 3; do shot pop_done$i; sleep 1; done
# direct link, slow server on the CI host
adb shell am force-stop $PKG; adb shell am start -n "$PKG/$A.DownloaderActivity" -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "https://raw.githubusercontent.com/mediaelement/mediaelement-files/master/big_buck_bunny.mp4" >/dev/null; sleep 10; shot link1
tapt dl_go || tapt "Download Original" || tapt "Download"; sleep 3; tapt "I agree" || true; sleep 5; shot link2
adb shell input swipe 540 1800 540 900 300; sleep 1; tapt "big_buck_bunny.mp4\""; sleep 2; shot link3; sleep 8; shot link4
fi
tail -5 seed.log
echo "CRASHES:"; adb logcat -d -b crash | tail -40
for f in $OUT/*.png; do ffmpeg -loglevel error -y -i "$f" -vf "scale=iw/2:-1" -q:v 4 "${f%.png}.jpg"; echo "IMG_BEGIN $(basename ${f%.png}.jpg)"; base64 -w 3000 "${f%.png}.jpg" | sed 's/^/IMG| /'; echo "IMG_END"; done
g=$(ls gifs/*.gif 2>/dev/null | head -1); [ -n "$g" ] && { echo "IMG_BEGIN out.gif"; base64 -w 3000 "$g" | sed 's/^/IMG| /'; echo IMG_END; }
exit 0
