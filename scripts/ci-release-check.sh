#!/usr/bin/env bash
# CI only: the shrunk (R8) build on a real Android system: opening page, every page, playback, crashes.
set -u
PKG=com.nexwavestudio.nexplay; A=com.drishya.player; mkdir -p pop; PART=$1
adb root >/dev/null; sleep 3
adb shell settings put global hide_error_dialogs 1; adb shell settings put secure immersive_mode_confirmations confirmed
for p in READ_MEDIA_VIDEO READ_MEDIA_AUDIO POST_NOTIFICATIONS; do adb shell pm grant $PKG android.permission.$p; done
for f in media/*.m[pk][4v]; do adb push -q "$f" /sdcard/Movies/; done
adb shell mkdir -p /sdcard/Music; for f in media/*.mp3; do adb push -q "$f" /sdcard/Music/; done
adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1
shot() { adb exec-out screencap -p > pop/$1.png; echo "SHOT $1 pid=$(adb shell pidof $PKG)"; }
open() { adb shell am force-stop $PKG; adb shell am start -n $PKG/$A.MainActivity ${1:+--es debug_screen "$1"} >/dev/null; sleep ${2:-6}; }
id() { adb shell content query --uri content://media/external/$1/media --projection _id:_display_name | grep "$2" | sed -E 's/.*_id=([0-9]+).*/\1/' | head -1; }
pos() { adb shell dumpsys media_session | grep -A25 "$PKG" | grep -m1 -oE 'state=PlaybackState \{state=[A-Z_]*\(?[0-9]*\)?, position=[0-9]+'; }
open "" 8; adb shell am force-stop $PKG
if [ $PART = open ]; then
  sleep 2
  adb shell "screenrecord --time-limit 9 /sdcard/open.mp4 & sleep 1.5; monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; wait"; sleep 1
  adb pull -q /sdcard/open.mp4 pop/open.mp4
  adb shell input keyevent HOME; sleep 2; adb shell input swipe 540 2000 540 600 300; sleep 3; shot launcher
  for l in te hi ta; do adb shell cmd locale set-app-locales $PKG --locales $l; for s in home me downloads; do open $s 6; shot ${l}_$s; done; done
elif [ $PART = pages ]; then
  for s in home folders allvideos playlists music albums me looks recap downloads playback song; do open $s 6; shot p_$s; done
  adb shell am force-stop $PKG; adb shell am start -n $PKG/$A.DownloaderActivity >/dev/null; sleep 6; shot p_downloader
  adb shell am start -n $PKG/$A.DownloaderActivity --ei tab 2 >/dev/null; sleep 6; shot p_torrents
else
  for n in Goa Pelli; do i=$(id video "$n"); echo "$n id=$i"; adb shell am force-stop $PKG
    adb shell am start -n $PKG/$A.PlayerActivity -a android.intent.action.VIEW -d content://media/external/video/media/$i -t video/mp4 >/dev/null; sleep 9; pos; sleep 5; pos; adb shell input tap 540 1000; sleep 1; shot v_$n; done
  open "" 7; shot v_home_after
  for k in 1 2 3 4; do adb logcat -c; open song 9; pos; sleep 4; pos; [ $k = 1 ] && shot v_song; echo "SONG LOG $k"; adb logcat -d -v time | grep -iE "ExoPlayer|PlaybackExc|AudioSink|AudioTrack|MediaCodec.*rror|Caused by" | grep -v "D/" | cut -c1-220 | head -12; done
fi
echo "CRASHES:"; adb logcat -d -b crash | tail -60
adb logcat -d -v brief | grep -iE "ANR in|FATAL|nexplay.*died" | tail
# Small contact sheets into the log, where they can be read without downloading.
cd pop
[ -f open.mp4 ] && ffmpeg -loglevel error -y -ss 1.5 -i open.mp4 -vf "fps=5,scale=200:-1,tile=9x4" -frames:v 1 -q:v 5 sheet_open.jpg
python3 - <<'PY'
import glob
from PIL import Image
fs=sorted(glob.glob('*.png')); ims=[]
for f in fs:
    i=Image.open(f).convert('RGB'); h=640; ims.append(i.resize((i.width*h//i.height,h)))
rows=[ims[i:i+7] for i in range(0,len(ims),7)]
s=Image.new('RGB',(max(sum(i.width+8 for i in r) for r in rows),648*len(rows)),(90,90,90))
for y,r in enumerate(rows):
    x=0
    for i in r: s.paste(i,(x,y*648)); x+=i.width+8
s.save('sheet_pages.jpg',quality=80); print('ORDER',fs)
PY
for f in sheet_*.jpg; do echo "IMG_BEGIN $f"; base64 -w 3000 $f | sed 's/^/IMG| /'; echo IMG_END; done
exit 0
