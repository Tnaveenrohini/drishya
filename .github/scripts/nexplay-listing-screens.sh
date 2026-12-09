set -euo pipefail
adb shell wm size 1080x1920
adb shell wm density 420
adb shell settings put global sysui_demo_allowed 1
adb shell am broadcast -a com.android.systemui.demo -e command enter
adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 0941
adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false
adb shell mkdir -p /sdcard/Movies
for f in sample/*; do
  adb push "$f" "/sdcard/Movies/$(basename "$f")"
  adb shell "am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d 'file:///sdcard/Movies/$(basename "$f" | sed 's/ /%20/g')'"
done
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n com.nexwavestudio.nexplay/com.drishya.player.SplashActivity
sleep 12
capture() {
  adb exec-out screencap -p > "shots/$1.png"
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb pull /sdcard/ui.xml "shots/$1.xml" >/dev/null
}
tap_text() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb pull /sdcard/ui.xml /tmp/nex-ui.xml >/dev/null
  local pt
  pt=$(python3 -c 'import xml.etree.ElementTree as E, re,sys
needle=sys.argv[1].casefold()
ns=[n for n in E.parse("/tmp/nex-ui.xml").iter("node") if any(needle==n.get(k,"").casefold() for k in ("text","content-desc"))]
if ns:
 x,y,u,v=map(int,re.findall(r"\d+",ns[-1].get("bounds")));print((x+u)//2,(y+v)//2)' "$1")
  if [ -n "$pt" ]; then adb shell input tap $pt; return 0; fi
  return 1
}
capture 01-home
if tap_text 'All videos'; then sleep 2; capture 02-library; fi
if tap_text 'Ocean Light.mp4'; then sleep 2; adb shell input tap 540 730; sleep 1; capture 03-player; adb shell input keyevent 4; sleep 2; fi
if tap_text 'Me'; then sleep 2; capture 04-settings; if tap_text 'Appearance'; then sleep 2; capture 05-appearance; fi; fi
