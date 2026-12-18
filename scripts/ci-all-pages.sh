#!/usr/bin/env bash
# CI only: walk through every NexPlay page on an emulator with sample media and save screenshots to shots/.
set -u
PKG=com.nexwavestudio.nexplay
A=com.drishya.player
OUT=shots; mkdir -p "$OUT"
N=0

shot() { # name [wait]
  sleep "${2:-3}"
  N=$((N+1)); local f; f=$(printf "%02d_%s" "$N" "$1")
  adb shell screencap -p /sdcard/s.png && adb pull -q /sdcard/s.png "$OUT/$f.png" >/dev/null && echo "SHOT $f"
  echo "SHOT_BEGIN $f"; base64 -w 3000 "$OUT/$f.png" | sed 's/^/SHOT| /'; echo "SHOT_END $f"
  ui_summary
}
ui_summary() {
  dump; python3 - <<'PY2'
import re, xml.etree.ElementTree as ET
try: root = ET.parse("ui.xml").getroot()
except Exception: print("UI| (no dump)"); raise SystemExit
for n in root.iter("node"):
    t, d, r = n.get("text",""), n.get("content-desc",""), n.get("resource-id","").split("/")[-1]
    if t or d or r: print("UI|", r, "|", t[:40], "|", d[:40], "|", n.get("bounds"))
PY2
}
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull -q /sdcard/ui.xml ui.xml >/dev/null 2>&1; }
# tap the first node whose text / content-desc / resource-id matches
tap() { # attr value
  dump
  local b; b=$(python3 - "$1" "$2" <<'PY'
import sys, re, xml.etree.ElementTree as ET
attr, val = sys.argv[1], sys.argv[2]
try: root = ET.parse("ui.xml").getroot()
except Exception: sys.exit()
for n in root.iter("node"):
    v = n.get(attr, "")
    if (attr == "resource-id" and v.endswith(":id/" + val)) or (attr != "resource-id" and v.strip().lower() == val.lower()):
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
        print((x1 + x2) // 2, (y1 + y2) // 2); break
PY
)
  if [ -n "$b" ]; then adb shell input tap $b; echo "TAP $1=$2 at $b"; return 0; fi
  if [ "${RETRY:-0}" = 1 ] && [ "${3:-}" != again ]; then adb shell input tap ${CENTER:-540 960}; sleep 0.5; tap "$1" "$2" again; return; fi
  echo "MISS $1=$2"; return 1
}
tt() { tap text "$1" || tap content-desc "$1"; }
back() { adb shell input keyevent KEYCODE_BACK; sleep 1.5; }
scroll() { adb shell input swipe 540 1500 540 500 400; }
main() { adb shell am start -S -n "$PKG/$A.SplashActivity" >/dev/null; sleep 6; }

# Sample media ---------------------------------------------------------------
# Real sample films (Blender Foundation open movies, CC-BY) cut into short clips
BASE=https://commondatastorage.googleapis.com/gtv-videos-bucket/sample
mk() { # name dir film start seconds
  ffmpeg -loglevel error -y -ss "$4" -i "$BASE/$3.mp4" -t "$5" -c:v libx264 -preset veryfast -crf 23 -pix_fmt yuv420p -c:a aac "media/$1.mp4" || echo "MEDIA FAIL $1"
  adb shell mkdir -p "\"$2\""
  adb push -q "media/$1.mp4" "$2/$1.mp4" >/dev/null
}
mkdir -p media
mk "Sintel" /sdcard/Movies Sintel 100 150
mk "Big Buck Bunny" /sdcard/Movies BigBuckBunny 60 40
mk "Tears of Steel" /sdcard/Movies TearsOfSteel 90 30
mk "Elephants Dream" /sdcard/Movies ElephantsDream 60 25
mk "Bunny in the meadow" /sdcard/DCIM/Camera BigBuckBunny 200 12
mk "Sintel - the dragon" /sdcard/DCIM/Camera Sintel 400 15
mk "Robots at the bridge" /sdcard/Download TearsOfSteel 420 10
for s in "Vennela Raatri:330" "Godari Gattu:262" "Monsoon Melody:392"; do
  t=${s%%:*}; f=${s##*:}
  ffmpeg -loglevel error -y -f lavfi -i "sine=frequency=$f" -t 40 -metadata title="$t" -metadata artist="Sample Artist" -metadata album="Demo Album" "media/$t.mp3"
  adb shell mkdir -p /sdcard/Music; adb push -q "media/$t.mp3" "/sdcard/Music/$t.mp3" >/dev/null
done
adb shell settings put secure immersive_mode_confirmations confirmed
# Clean status bar for Play Store screenshots
adb shell settings put global sysui_demo_allowed 1
dm() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null; }
dm enter; dm clock -e hhmm 1200; dm battery -e level 100 -e plugged false
dm network -e wifi show -e level 4; dm network -e mobile show -e datatype none -e level 4; dm notifications -e visible false

# Splash + permission (first launch) ------------------------------------------
adb shell am start -n "$PKG/$A.SplashActivity" >/dev/null
shot splash 2.5
shot permission 5
adb shell am force-stop $PKG
for p in READ_MEDIA_VIDEO READ_MEDIA_AUDIO POST_NOTIFICATIONS READ_MEDIA_VISUAL_USER_SELECTED; do adb shell pm grant $PKG android.permission.$p || true; done
adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1 || true
sleep 8

# Videos / Home ---------------------------------------------------------------
main; shot home 3
scroll; shot home_scrolled 2
main; tt "All videos" && shot videos_all 3
main; tt "Playlists" && shot videos_playlists 3
main; tt "Recent" && shot videos_recent 3
main; scroll; sleep 1; tt "Camera" && shot folder_camera 3
main; tap resource-id btn_search && sleep 1 && adb shell input text sintel && shot search 3
main; tap resource-id btn_menu && shot home_menu 2; back
main; tap resource-id item_more && shot video_more 2; back

# Player ----------------------------------------------------------------------
ID=$(adb shell content query --uri content://media/external/video/media --projection _id:_display_name | grep "_display_name=Sintel.mp4" | sed -E 's/.*_id=([0-9]+).*/\1/' | head -1)
adb shell am start -n "$PKG/$A.PlayerActivity" -a android.intent.action.VIEW -d "content://media/external/video/media/$ID" -t video/mp4 >/dev/null
sleep 12; adb shell input keyevent KEYCODE_MEDIA_PAUSE; sleep 1
CENTER="960 540"; adb shell input tap 960 540; shot player 1
RETRY=1
for id in btn_more chip_speed chip_cc chip_audio btn_queue btn_cast q_sleep q_speed btn_fit; do
  tap resource-id "$id" && shot "player_$id" 2.5; back; sleep 1
done
tap resource-id btn_lock && shot player_locked 2; RETRY=0; CENTER="540 960"
adb shell am force-stop $PKG

# Home again with Continue watching -------------------------------------------
main; shot home_continue_watching 3

# Music -----------------------------------------------------------------------
tt "Music" && shot music 4
scroll; shot music_scrolled 2
tap resource-id btn_menu && shot music_menu 2; back
tt "Vennela Raatri" && shot music_player 6
tt "Lyrics" && shot music_lyrics 2
tt "Queue" && shot music_queue 2
back; back

# Downloads -------------------------------------------------------------------
main; tt "Downloads" && shot downloads 4
adb shell am start -n "$PKG/$A.DownloaderActivity" --ei tab 0 >/dev/null; shot downloader_link 4
tt "Torrents" && shot downloader_torrent 5
adb shell am force-stop $PKG

# Me + settings ---------------------------------------------------------------
main; tt "Me" && shot me 3
scroll; shot me_scrolled 2
for r in "Interface theme" "App background" "Icon colour" "Navigation button colour" "Language" "Recycle bin" "Privacy Policy" "Crash report" "Private folder" "Wi-Fi transfer"; do
  main; tt "Me" && sleep 2
  tt "$r" || { scroll; sleep 1; tt "$r"; } || continue
  shot "me_$(echo "$r" | tr 'A-Z ' 'a-z_' | tr -cd 'a-z_')" 3
  back
done
main; tap resource-id btn_menu && tt "Compare two videos" && shot compare_videos 4

echo "===== CRASH BUFFER ====="; adb logcat -d -b crash | tail -80 || true
ls "$OUT"
