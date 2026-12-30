#!/usr/bin/env bash
# CI only: every page of the new look, on a real Android system.
set -u
PKG=com.nexwavestudio.nexplay; A=com.drishya.player; mkdir -p pop; D=/data/data/$PKG
PART=${1:-pages}
adb root >/dev/null; sleep 3
adb shell settings put global hide_error_dialogs 1; adb shell settings put secure immersive_mode_confirmations confirmed
for p in READ_MEDIA_VIDEO READ_MEDIA_AUDIO POST_NOTIFICATIONS; do adb shell pm grant $PKG android.permission.$p || true; done
# The test phone's own home app sometimes hangs; its message must not cover the pages.
clear_anr() { local n; for n in 1 2 3; do adb shell dumpsys window windows | grep -q "Application Not Responding" || return 0; echo "ANR box: $(adb shell dumpsys window windows | grep -o 'Application Not Responding: [^ }]*' | head -1)"; adb shell am force-stop com.google.android.apps.nexuslauncher; sleep 1
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > u.xml; set -- $(grep -oE 'text="(Close app|Wait)"[^>]*bounds="[^"]*"' u.xml | tail -1 | grep -oE '[0-9]+' | tail -4); [ $# = 4 ] && adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); sleep 1; done; }
shot() { sleep "${2:-0}"; clear_anr; adb exec-out screencap -p > "pop/$1.png"; echo "SHOT $1"; }
still() { for k in animator_duration_scale transition_animation_scale window_animation_scale; do adb shell settings put global $k $1; done; }
tap() { local again; clear_anr; for again in 1 2 3; do adb shell rm -f /sdcard/u.xml; adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > u.xml; python3 - "$1" <<'PY' > pt.txt
import re,sys
ns=re.findall(r'<node[^>]*>',open('u.xml',errors='ignore').read())
for exact in (True,False):
    for n in ns:
        vals=re.findall(r'(?:text|content-desc|resource-id)="([^"]*)"',n)
        if any((v==sys.argv[1]) if exact else (sys.argv[1] in v) for v in vals):
            a=list(map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups())); print((a[0]+a[2])//2,(a[1]+a[3])//2); sys.exit()
PY
  if [ -s pt.txt ]; then echo "TAP $1 $(cat pt.txt)"; adb shell input tap $(cat pt.txt); sleep "${2:-2}"; return 0; fi; sleep 1; done
  echo "MISS $1: $(grep -oE '(text|content-desc)="[^"]+"' u.xml | cut -d'"' -f2 | tr '\n' '|' | cut -c1-500)"; return 1; }
OFF=0; pt() { clear_anr; adb shell input tap $1 $(($2+OFF)); sleep "${3:-2}"; }
dump() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; echo "SEEN: $(adb shell cat /sdcard/u.xml | grep -oE '(text|content-desc)="[^"]+"' | cut -d'"' -f2 | tr '\n' '|' | cut -c1-600)"; }
back() { adb shell input keyevent BACK; sleep 1.5; }
own() { adb shell "chown -R $U:$U $D/files $D/shared_prefs; restorecon -R $D"; }
theme() { echo "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><int name=\"theme_mode\" value=\"$1\" />${2:+<string name=\"torrent_look\">$2</string>}</map>" > s.xml; adb push -q s.xml $D/shared_prefs/settings.xml; own; }
open() { adb shell am force-stop $PKG; adb shell am start -n "$PKG/$A.MainActivity" ${1:+--es debug_screen "$1"} >/dev/null; sleep "${2:-6}"; }
video() { adb shell am start -n "$PKG/$A.PlayerActivity" -a android.intent.action.VIEW -d "content://media/external/video/media/$ID" -t video/mp4 >/dev/null; sleep "${1:-8}"; }
adb shell mkdir -p /sdcard/Movies /sdcard/DCIM/Camera /sdcard/Music
for f in media/*.mp4; do case "$f" in *Beach*|*Birthday*) to=/sdcard/DCIM/Camera;; *) to=/sdcard/Movies;; esac; adb push -q "$f" "$to/" ; done
for f in media/*.mp3; do adb push -q "$f" /sdcard/Music/; done
adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1
open "" 7; adb shell am force-stop $PKG; U=$(adb shell stat -c %u $D | tr -d '\r')
ID=$(adb shell content query --uri content://media/external/video/media --projection _id:_display_name | grep "Goa trip" | sed -E 's/.*_id=([0-9]+).*/\1/' | head -1); echo "ID $ID"
still 0
if [ "$PART" = pages ] || [ "$PART" = light ]; then
  M=0; [ "$PART" = light ] && { M=1; adb shell cmd locale set-app-locales $PKG --locales te; }
  theme $M; P=$PART
  video 9; back; sleep 1
  open home 6; shot ${P}_first; sleep 5; shot ${P}_first2
  for s in home folders allvideos playlists playlist music albums me looks recap pin kids kidsoff nas downloads vmenu clip; do open $s 6; shot ${P}_$s; done
  [ "$P" = pages ] && { theme 5; open me 6; shot ${P}_black; theme 0; }
  open search:goa 6; shot ${P}_search
  open playback 6; shot ${P}_playback
elif [ "$PART" = play ]; then
  theme 0; video 7; adb shell input tap 540 1000; sleep 1; shot play_1_up
  adb shell input keyevent MEDIA_PAUSE; sleep 1; pt 2288 102 2; shot play_1_options
  for x in "Subtitle look" Picture Tools; do adb shell am force-stop $PKG; video 6; adb shell input keyevent MEDIA_PAUSE; sleep 1; pt 2288 102 2; adb shell input swipe 1900 900 1900 250 400; sleep 1; tap "$x" 2; shot "play_2_${x// /}"; done
  adb shell am force-stop $PKG


  open "" 6; shot play_3_home
  open song 8; shot play_4_song; adb shell input swipe 756 485 960 900 900; sleep 1; shot play_4_seek; tap Lyrics; shot play_4_lyrics; tap Song; tap Queue; shot play_4_queue; back; back; sleep 1; shot play_5_pill
  open allvideos 6; adb shell input swipe 540 900 541 901 900; sleep 1; shot play_6_hold; back
  open kids 6; open "" 5; shot play_7_kids
else
  adb shell mkdir -p $D/files/torrents
  put() { local h=$1 n=$2 f=$3; adb shell mkdir -p "$D/files/torrent-payloads/$h"; adb push -q "$f" "$D/files/torrent-payloads/$h/x"; adb shell "mv '$D/files/torrent-payloads/$h/x' '$D/files/torrent-payloads/$h/$n'"; adb push -q tor/$h.torrent $D/files/torrents/$h.torrent; }
  SRC=""
  for want in Goa Pelli Beach; do IFS='|' read -r h n <<< "$(grep $want tor/list.txt)"; s=$(stat -c %s "share/$n"); case $want in Goa) k=38;; Pelli) k=64;; Beach) k=100;; esac
    head -c $((s*k/100)) "share/$n" > part.bin; put $h "$n" part.bin; SRC="$SRC/data/user/0/$PKG/files/torrents/$h.torrent&#10;"; done
  printf '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map><string name="src">%s</string></map>\n' "$SRC" > t.xml; adb push -q t.xml $D/shared_prefs/torrents.xml
  M=0; [ "$PART" = loads2 ] && { M=1; adb shell cmd locale set-app-locales $PKG --locales te; }
  theme $M; open downloads 12; shot ${PART}_1
  # The status bar is not equally tall on every start; the yellow Paste button tells how far the page moved.
  ffmpeg -loglevel error -y -i pop/${PART}_1.png -vf "crop=1:900:880:0" -pix_fmt rgb24 -f rawvideo col.raw
  OFF=$(python3 -c "
d=open('col.raw','rb').read(); r=[y for y in range(len(d)//3) if d[y*3]>200 and 150<d[y*3+1]<225 and d[y*3+2]<110]
print((r[0]+r[-1])//2-386 if r else 0)"); echo "OFF $OFF"
  PORTS=""; i=7100; for q in $(adb shell ss -ltnp | tr -d '\r' | grep nexplay | awk '{print $4}' | sed 's/.*://' | sort -u); do adb forward tcp:$i tcp:$q; adb emu redir add tcp:$((i+50)):$q; PORTS="$PORTS $i $((i+50))"; i=$((i+1)); done; echo "PORTS $PORTS"
  /usr/bin/python3 scripts/ci-push-seed.py seed $PORTS > seed.log 2>&1 < /dev/null & SEED=$!
  python3 -m http.server 8088 -d media >/dev/null 2>&1 < /dev/null & WEB=$!
  if [ "$PART" = loads ]; then
    pt 265 1152 14; shot loads_2_going; pt 265 1152 4; shot loads_2_paused; pt 265 1152 6
    adb shell am start -n "$PKG/$A.DownloaderActivity" -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "https://raw.githubusercontent.com/mediaelement/mediaelement-files/master/big_buck_bunny.mp4" >/dev/null; sleep 9; pt 539 763 2; shot loads_5_link; sleep 10; shot loads_5_link_done
    open downloads 9; shot loads_6_ready; pt 1000 1152 2; shot loads_8_options; back
    pt 264 800 3; shot loads_9_popcorn; back; sleep 1
    pt 993 217 2; shot loads_10_wifi; open downloads 9; pt 265 1152 5; adb shell svc wifi disable; sleep 6; shot loads_10_wait; adb shell svc wifi enable; sleep 8; shot loads_11_again
    pt 784 1152 12; shot loads_7_watch; sleep 6; shot loads_7_watch2; adb shell input swipe 400 2000 500 2000 200; open downloads 9; shot loads_12_before; pt 784 1152 9; shot loads_12_pausedwatch; sleep 5; shot loads_12_pausedwatch2
  else
    open downloads 9; pt 267 1152 14; shot loads2_2; still 1
    for l in ring graph ticket race; do theme $M $l; open downloads 9; shot loads2_$l; done
    theme 0; open downloads 7; adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 4; shot loads2_land
  fi
  grep PEERS seed.log | tail -2; grep ALERT seed.log | tail -2; kill $WEB $SEED
fi
echo "CRASHES:"; adb logcat -d -b crash | tail -60
adb logcat -d -v brief | grep -iE "ANR in|FATAL|nexplay.*died" | tail -10
for f in pop/*.png; do ffmpeg -loglevel error -y -i "$f" -vf "scale=iw/2:-1" -q:v 4 "${f%.png}.jpg"; echo "IMG_BEGIN $(basename ${f%.png}.jpg)"; base64 -w 3000 "${f%.png}.jpg" | sed 's/^/IMG| /'; echo "IMG_END"; done
