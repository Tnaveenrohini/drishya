#!/usr/bin/env bash
# CI only: install the debug build on an emulator with sample media and print screenshots to the log.
set -u
PKG=com.nexwavestudio.nexplay
SPLASH="$PKG/com.drishya.player.SplashActivity"
PLAYER="$PKG/com.drishya.player.PlayerActivity"
OUT=shots; mkdir -p "$OUT"

shot() {
  sleep "${2:-4}"
  adb shell screencap -p /sdcard/s.png && adb pull -q /sdcard/s.png "$OUT/$1.png" >/dev/null
  ffmpeg -loglevel error -y -i "$OUT/$1.png" -vf scale=540:-1 -q:v 5 "$OUT/$1.jpg"
  echo "SHOT_BEGIN $1"
  base64 -w 3000 "$OUT/$1.jpg" | sed 's/^/SHOT| /'
  echo "SHOT_END $1"
}
open_screen() { adb shell am start -S -n "$SPLASH" --es debug_screen "$1" >/dev/null; }

# Sample media ---------------------------------------------------------------
mk() { # name dir seconds hue size
  ffmpeg -loglevel error -y -f lavfi -i "testsrc2=size=${5:-1280x720}:rate=24" -f lavfi -i "sine=frequency=440" \
    -t "$3" -vf "hue=h=$4" -c:v libx264 -preset ultrafast -pix_fmt yuv420p -c:a aac -shortest "media/$1.mp4"
  adb shell mkdir -p "\"$2\""
  adb push -q "media/$1.mp4" "$2/$1.mp4" >/dev/null
}
mkdir -p media
mk "Araku Valley trip Day 2" /sdcard/DCIM/Camera 120 30
mk "Araku Valley trip Day 1" /sdcard/DCIM/Camera 8 60
mk "Ammamma birthday surprise" /sdcard/DCIM/Camera 6 200
mk "Temple visit morning aarti" /sdcard/DCIM/Camera 4 120 3840x2160
mk "College fest dance" "/sdcard/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video" 7 160
mk "Rain at Hussain Sagar" /sdcard/Download 5 300
mk "Short film festival" /sdcard/Movies 9 90
mk "Screen recording 2026-12-10" "/sdcard/Movies/Screen recordings" 3 0
ffmpeg -loglevel error -y -f lavfi -i "sine=frequency=330" -t 30 -metadata title="Vennela Raatri" -metadata artist="Sample Artist" media/song.mp3
adb shell mkdir -p /sdcard/Music && adb push -q media/song.mp3 /sdcard/Music/song.mp3 >/dev/null

adb shell settings put secure immersive_mode_confirmations confirmed

# First launch: permission screen --------------------------------------------
adb shell am start -n "$SPLASH" >/dev/null
adb shell settings put global animator_duration_scale 1; adb shell settings put global transition_animation_scale 1; adb shell settings put global window_animation_scale 1
shot splash 0.6
shot splash_full 1.2
shot permission 4
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell am force-stop $PKG
adb shell pm grant $PKG android.permission.READ_MEDIA_VIDEO
adb shell pm grant $PKG android.permission.READ_MEDIA_AUDIO
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS || true
adb shell pm grant $PKG android.permission.READ_MEDIA_VISUAL_USER_SELECTED || true
adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1 || true
sleep 8

open_screen home; shot home_empty 6

# Watch 20 s of the long video so Home shows Continue watching ---------------
ID=$(adb shell content query --uri content://media/external/video/media --projection _id:_display_name | grep "Day 2" | sed -E 's/.*_id=([0-9]+).*/\1/' | head -1)
echo "Long video id: $ID"
adb shell am start -n "$PLAYER" -a android.intent.action.VIEW -d "content://media/external/video/media/$ID" -t video/mp4 >/dev/null
sleep 18
adb shell input keyevent KEYCODE_MEDIA_PAUSE
shot player 1.5
for t in 0 1 2 3 9; do adb shell am start -n "$PLAYER" --ei debug_panel $t >/dev/null; shot "panel_p$t" 3; adb shell input keyevent KEYCODE_BACK; sleep 1; done
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 3
shot player_land 1.5
for t in 0 1 2 3 9; do adb shell am start -n "$PLAYER" --ei debug_panel $t >/dev/null; shot "panel_l$t" 3; adb shell input keyevent KEYCODE_BACK; sleep 1; done
adb shell settings put system user_rotation 0; sleep 2
adb shell cmd statusbar expand-notifications; sleep 3
shot notif 1
adb shell cmd statusbar collapse; sleep 1
adb shell input keyevent KEYCODE_BACK; sleep 2

# Resume check: watch, leave, kill the app, open the same video again; it must continue, not restart.
echo "RESUME_CHECK saved before kill:"; adb shell run-as $PKG cat shared_prefs/resume.xml || true
adb shell am force-stop $PKG; sleep 2
adb shell am start -n "$PLAYER" -a android.intent.action.VIEW -d "content://media/external/video/media/$ID" -t video/mp4 >/dev/null
sleep 9
echo "RESUME_CHECK session after reopen:"; adb shell dumpsys media_session | grep -iE "state=PlaybackState|position=" | head -4 || true
shot resume_check 0.5
# In-app flow: open from the list, watch, Back, open the same video again (no kill).
adb logcat -c
adb shell am start -n "$PLAYER" --esal uris "content://media/external_primary/video/media/$ID" --esal titles "Resume test" --ei index 0 >/dev/null
sleep 20
adb shell input keyevent KEYCODE_BACK; sleep 3
echo "RESUME_CHECK2 saved after back:"; adb shell run-as $PKG cat shared_prefs/resume.xml || true
adb shell am start -n "$PLAYER" --esal uris "content://media/external/video/media/$ID" --esal titles "Resume test" --ei index 0 >/dev/null
sleep 8
echo "RESUME_CHECK2 session after reopen:"; adb shell dumpsys media_session | grep -iE "state=PlaybackState|position=" | head -4 || true
echo "RESUME_CHECK2 log:"; adb logcat -d -s FilmiResume:D | tail -20
shot resume_check2 0.5
adb shell input keyevent KEYCODE_BACK; sleep 2
# And from Home's Continue watching card after another kill
adb shell am force-stop $PKG; sleep 2

adb shell input keyevent KEYCODE_HOME; sleep 2

open_screen song; shot song 7
adb shell input keyevent KEYCODE_BACK; shot home_song 4

for s in folders "folder:Camera" playlists "search:araku" music downloads me colour theme pin compare kids kidsoff nas playlist vmenu hmenu playback newpl widgets; do
  open_screen "$s"
  shot "$(echo "$s" | tr ':' '_')" 6
done

# Splash again from a warm process, so the shot catches it before Home
adb shell am start -W -n "$SPLASH" -f 0x10008000 >/dev/null
shot splash_warm 0.2

echo "===== CRASH BUFFER ====="; adb logcat -d -b crash | tail -80 || true
