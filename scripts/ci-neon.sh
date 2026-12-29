#!/usr/bin/env bash
# CI only: neon buttons, still and moving, in dark and light.
set -u
PKG=com.nexwavestudio.nexplay; A=com.drishya.player; mkdir -p pop
PART=${1:-dark}
adb root >/dev/null; sleep 3
adb shell settings put global hide_error_dialogs 1; adb shell am force-stop com.google.android.apps.nexuslauncher
[ "$PART" = dark ] && adb shell cmd uimode night yes || adb shell cmd uimode night no
adb shell mkdir -p /sdcard/Movies/Trips /sdcard/Music
for i in 1 2 3; do ffmpeg -loglevel error -y -f lavfi -i "mandelbrot=s=1280x720:r=25:start_scale=$((i*2))" -f lavfi -i "sine=f=$((200+i*90))" -t 40 -c:v libx264 -preset ultrafast -pix_fmt yuv420p -c:a aac "Goa $i.mp4"; adb push -q "Goa $i.mp4" "/sdcard/Movies/Trips/Goa $i.mp4"
ffmpeg -loglevel error -y -f lavfi -i "sine=f=$((200+i*90))" -t 60 -metadata title="Song $i" -metadata artist="Test" "Song $i.mp3"; adb push -q "Song $i.mp3" "/sdcard/Music/Song $i.mp3"; done
adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1
for p in READ_MEDIA_VIDEO READ_MEDIA_AUDIO POST_NOTIFICATIONS; do adb shell pm grant $PKG android.permission.$p || true; done
sleep 5
shot() { adb exec-out screencap -p > "pop/$1.png"; echo "SHOT $1"; }
tapt() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > u.xml; python3 - "$1" <<'PY' > pt.txt
import re,sys
for n in re.findall(r'<node[^>]*>',open('u.xml',errors='ignore').read()):
    if re.search(r'(?:text|content-desc|resource-id)="[^"]*'+re.escape(sys.argv[1]),n):
        a=list(map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups())); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
PY
  if [ -s pt.txt ]; then echo "TAP $1 $(cat pt.txt)"; adb shell input tap $(cat pt.txt); else echo "MISS $1"; return 1; fi; }
main() { adb shell input keyevent HOME; adb shell am force-stop $PKG; adb shell am start -n "$PKG/$A.MainActivity" --es debug_screen "$1" >/dev/null; sleep "${2:-9}"; }
# record while tapping; keep the part of the screen around the button as a strip of frames
move() { [ $# -lt 3 ] && { echo "NOPLACE $1"; return; }; local n=$1 x=$2 y=$3; adb shell "screenrecord --time-limit 5 --bit-rate 12000000 /sdcard/r.mp4 & sleep 2; input tap $x $y; wait"; adb pull -q /sdcard/r.mp4 r_$n.mp4
  local cx=$((x-90)); [ $cx -lt 0 ] && cx=0; [ $cx -gt 900 ] && cx=900
  ffmpeg -loglevel error -y -i r_$n.mp4 -vf "crop=180:180:$cx:$((y-90)),mpdecimate=hi=200:lo=100:frac=0.01,setpts=N/30/TB,scale=120:-1,tile=14x2" -frames:v 1 "pop/move_$n.png"; echo "SHOT move_$n frames=$(ffprobe -v error -count_frames -select_streams v -show_entries stream=nb_read_frames -of csv=p=0 r_$n.mp4)"; }
spot() { tapt "$1" >/dev/null; S=$(cat pt.txt); echo "SPOT $1 $S"; }   # taps once too, to find the place
main none; adb shell am force-stop $PKG
if [ "$PART" = light ]; then F=/data/data/$PKG/shared_prefs/settings.xml; U=$(adb shell stat -c %u /data/data/$PKG)
  adb shell "[ -f $F ] || { mkdir -p /data/data/$PKG/shared_prefs; echo '<map></map>' > $F; }; sed -i -e '/name=\"theme_mode\"/d' -e 's#<map */>#<map></map>#' -e 's#</map>#<int name=\"theme_mode\" value=\"1\" /></map>#' $F; chown -R $U:$U /data/data/$PKG/shared_prefs; restorecon -R /data/data/$PKG; grep -o 'int name=\"theme_mode\"[^/]*' $F"; fi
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
adb logcat -c
main none; shot home
for t in Music Downloads Me Videos; do adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > u.xml
  P=$(python3 - "$t" <<'PY'
import re,sys
b=None
for n in re.findall(r'<node[^>]*>',open('u.xml',errors='ignore').read()):
    if 'content-desc="'+sys.argv[1]+'"' in n:
        a=list(map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups()))
        if a[1]>1900: b=((a[0]+a[2])//2,(a[1]+a[3])//2)
print(*(b or ()))
PY
); echo "DOCK $t $P"; [ -n "$P" ] && move dock_$t $P; sleep 2; shot tab_$t; done
main none; spot Search; sleep 2; main none; move search $S; shot search_open
main none; spot More; sleep 2; main none; move more $S; shot more_open
main allvideos; shot allvideos; spot "Select"; sleep 2; shot selecting; main allvideos; move select $S
main allvideos; tapt "Select"; sleep 1; adb shell input tap 540 900; sleep 1; shot selected
main playlist; shot playlist; spot Shuffle; sleep 2; main playlist; move shuffle $S
main song 10; shot song; place m_fav; F=$P; place m_shuffle; H=$P; move fav $F; shot song_fav; move fav_off $F; move mshuffle $H; shot song_end
adb shell am force-stop $PKG; adb shell am start -n "$PKG/$A.DownloaderActivity" >/dev/null; sleep 6; shot downloader; place dl_wifi; move wifi $P; shot downloader_end
# phone animations off: no movement, no crash
adb shell settings put global animator_duration_scale 0; main none; tapt Search; sleep 2; shot noanim
echo "CRASHES:"; adb logcat -d -b crash | tail -40; adb logcat -d | grep -iE "AnimatedVector.*(E|error)|Resources\$NotFound" | head
for f in pop/*.png; do case $f in *move_*) v=scale=iw:-1;; *) v="scale=iw/2:-1";; esac; ffmpeg -loglevel error -y -i "$f" -vf "$v" -q:v 3 "${f%.png}.jpg"; echo "IMG_BEGIN $(basename ${f%.png}.jpg)"; base64 -w 3000 "${f%.png}.jpg" | sed 's/^/IMG| /'; echo "IMG_END"; done
exit 0
