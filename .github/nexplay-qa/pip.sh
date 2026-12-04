set -euo pipefail
mkdir -p qa-output
capture() {
  adb shell dumpsys activity activities > qa-output/activities.txt || true
  adb shell dumpsys media_session > qa-output/media-session.txt || true
  adb logcat -d -v brief > qa-output/logcat.txt || true
}
trap capture EXIT
pkg=com.flikk.player
activity=com.drishya.player.PlayerActivity
adb shell pm list features | grep -F 'android.software.picture_in_picture'
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb shell appops set "$pkg" PICTURE_IN_PICTURE allow
adb shell mkdir -p /sdcard/Movies
adb push smoke1080.mp4 /sdcard/Movies/NexPlaySmoke1080.mp4
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Movies/NexPlaySmoke1080.mp4
adb shell am start -W -a android.intent.action.VIEW -n "$pkg/$activity" -d file:///sdcard/Movies/NexPlaySmoke1080.mp4 -t video/mp4
# Find Media3's PLAYING state before leaving the player.
playing() {
  adb shell dumpsys media_session | awk '
    /package=com\.flikk\.player[[:space:]]*$/ { nexplay=1; next }
    /package=/ { nexplay=0 }
    nexplay && /state=PlaybackState \{state=(PLAYING\(3\)|3),/ { print; found=1 }
    END { exit !found }
  '
}
for _ in {1..12}; do
  if playing >/dev/null; then break; fi
  sleep 1
done
playing
adb shell input keyevent KEYCODE_HOME
pinned() {
  adb shell dumpsys activity activities | grep -E 'windowingMode=pinned|mode=pinned|mWindowingMode=PINNED|windowingMode=2'
}
for _ in {1..8}; do
  if pinned >/dev/null; then break; fi
  sleep 1
done
pinned
adb shell dumpsys activity activities > qa-output/pinned-details.txt
grep -F "$pkg/$activity" qa-output/pinned-details.txt
sleep 2
playing
adb exec-out screencap -p > qa-output/floating-window.png
echo "Playback continued in a pinned Android window after Home."
