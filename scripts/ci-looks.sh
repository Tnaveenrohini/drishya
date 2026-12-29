#!/usr/bin/env bash
# CI only: the five looks of the Torrents page.
set -u
PKG=com.nexwavestudio.nexplay; A=com.drishya.player; mkdir -p pop; D=/data/data/$PKG
PART=${1:-dark}
adb root >/dev/null; sleep 3
adb shell settings put global hide_error_dialogs 1; adb shell am force-stop com.google.android.apps.nexuslauncher
for p in READ_MEDIA_VIDEO READ_MEDIA_AUDIO POST_NOTIFICATIONS; do adb shell pm grant $PKG android.permission.$p || true; done
[ "$PART" = te ] && adb shell wm density 480
shot() { adb exec-out screencap -p > "pop/$1.png"; echo "SHOT $1"; }
tapt() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > u.xml; python3 - "$1" <<'PY' > pt.txt
import re,sys
for n in re.findall(r'<node[^>]*>',open('u.xml',errors='ignore').read()):
    if re.search(r'(?:text|content-desc|resource-id)="[^"]*'+re.escape(sys.argv[1]),n):
        a=list(map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups())); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
PY
  if [ -s pt.txt ]; then echo "TAP $1 $(cat pt.txt)"; adb shell input tap $(cat pt.txt); else echo "MISS $1"; return 1; fi; }
# where a view is, for pages that never sit still (uiautomator cannot read those)
place() { adb shell dumpsys activity top > top.txt; P=$(python3 - "$1" <<'PY'
import re,sys
st=[];hit=''
for l in open('top.txt',errors='ignore'):
    m=re.match(r'( *)\S+\{\S+ \S+ \S+ (-?\d+),(-?\d+)-(-?\d+),(-?\d+)(?: #\S+ (\S+?))?[} ]',l)
    if not m: continue
    d=len(m[1]); a,b,c,e=map(int,m.groups()[1:5])
    while st and st[-1][0]>=d: st.pop()
    x,y=(st[-1][1],st[-1][2]) if st else (0,0)
    st.append((d,x+a,y+b))
    if m[6] and m[6].endswith('id/'+sys.argv[1]): hit=f'{x+(a+c)//2} {y+(b+e)//2}'
print(hit)
PY
); echo "PLACE $1 $P"; }
prefs() { # look
  { echo "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map>"; [ "$PART" = light ] && echo '<int name="theme_mode" value="1" />'; [ -n "$1" ] && echo "<string name=\"torrent_look\">$1</string>"; echo "</map>"; } > s.xml
  adb push -q s.xml $D/shared_prefs/settings.xml; own; }
own() { adb shell "chown -R $U:$U $D/files $D/shared_prefs; restorecon -R $D"; }
page() { adb shell am force-stop $PKG; prefs "$1"; adb shell am start -n "$PKG/$A.DownloaderActivity" --ei tab 2 >/dev/null; sleep "${2:-7}"; }
adb shell am start -n "$PKG/$A.MainActivity" >/dev/null; sleep 6; adb shell am force-stop $PKG
[ "$PART" = te ] && adb shell cmd locale set-app-locales $PKG --locales te
U=$(adb shell stat -c %u $D | tr -d '\r'); adb shell mkdir -p $D/files/torrents
put() { local h=$1 n=$2 f=$3; adb shell mkdir -p "$D/files/torrent-payloads/$h"; adb push -q "$f" "$D/files/torrent-payloads/$h/x"; adb shell "mv '$D/files/torrent-payloads/$h/x' '$D/files/torrent-payloads/$h/$n'"; adb push -q tor/$h.torrent $D/files/torrents/$h.torrent; }
SRC=""
for want in Goa Pelli Beach; do IFS='|' read -r h n <<< "$(grep $want tor/list.txt)"; s=$(stat -c %s "share/$n"); case $want in Goa) k=38;; Pelli) k=64;; Beach) k=100;; esac
  head -c $((s*k/100)) "share/$n" > part.bin; [ $want = Beach ] && LATE="$h|$n" || { put $h "$n" part.bin; SRC="$SRC/data/user/0/$PKG/files/torrents/$h.torrent&#10;"; }; done
printf '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map><string name="src">%s</string></map>\n' "$SRC" > t.xml; adb push -q t.xml $D/shared_prefs/torrents.xml; own
adb logcat -c
page "" 9
# let the host seeder in, whichever way the emulator listens
adb shell ss -ltn | tr -d '\r' | awk '{print $4}' | sort -u | head -12 | sed 's/^/LISTEN /'
PORTS=""; i=7100; for q in $(adb shell ss -ltnp | tr -d '\r' | grep nexplay | awk '{print $4}' | sed 's/.*://' | sort -u); do adb forward tcp:$i tcp:$q; adb emu redir add tcp:$((i+50)):$q; PORTS="$PORTS $i $((i+50))"; i=$((i+1)); done; echo "PORTS $PORTS"
(/usr/bin/python3 scripts/ci-push-seed.py seed $PORTS > seed.log 2>&1 &)
sleep 12; tail -4 seed.log | sed 's/^/SEED /'
shot 1_popcorn
if [ "$PART" = dark ]; then
  place dl_look; adb shell input tap $P; sleep 2; shot 0_picker; adb shell input keyevent BACK; sleep 1
  adb shell settings put global animator_duration_scale 0; tapt "Options"; sleep 2; shot 0_options; adb shell input keyevent BACK; sleep 1
  tapt 'Pause"'; sleep 2; shot 1_popcorn_paused; tapt 'Resume"'; sleep 1; tapt "On the way"; sleep 2; shot 1_way; tapt "Ready "; sleep 2; shot 1_ready
  adb shell settings put global animator_duration_scale 1
fi
k=2; for l in ring graph ticket race; do page $l 11; adb shell ss -ltnp | tr -d '\r' | grep nexplay | awk '{print $4}' | sort -u | tr '\n' ' '; shot ${k}_$l; k=$((k+1)); done
tail -3 seed.log | sed 's/^/SEED /'
if [ "$PART" = dark ]; then
  # through the picker, then a swipe
  place dl_look; adb shell input tap $P; sleep 2; adb shell settings put global animator_duration_scale 0; tapt "Speed graph"; sleep 3; shot 6_picked_graph; place tr_list; echo "$P"
  adb shell settings put global animator_duration_scale 1; page race 8; place tr_list; set -- $P; adb shell input swipe 800 $2 200 $2 300 & sleep 0.25; shot 6_swipe; wait; sleep 2; shot 6_bye
  page ticket 8; adb shell input tap 300 1100; sleep 2; shot 6_open
fi
[ "$PART" = te ] && { page popcorn 6; adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 5; shot 7_land; adb shell settings put system user_rotation 0; }
# a finished one, and the row in Me
IFS='|' read -r h n <<< "$LATE"; adb shell am force-stop $PKG; put $h "$n" "share/$n"; sed -i "s#</string>#/data/user/0/$PKG/files/torrents/$h.torrent</string>#" t.xml; adb push -q t.xml $D/shared_prefs/torrents.xml; page ring 1; for z in 1 2 3; do sleep 1; shot 8_done$z; done
adb shell am force-stop $PKG; adb shell am start -n "$PKG/$A.MainActivity" --es debug_screen me >/dev/null; sleep 8; shot 9_me
echo "CRASHES:"; adb logcat -d -b crash | tail -40
for f in pop/*.png; do ffmpeg -loglevel error -y -i "$f" -vf "scale=iw/2:-1" -q:v 3 "${f%.png}.jpg"; echo "IMG_BEGIN $(basename ${f%.png}.jpg)"; base64 -w 3000 "${f%.png}.jpg" | sed 's/^/IMG| /'; echo "IMG_END"; done
exit 0
