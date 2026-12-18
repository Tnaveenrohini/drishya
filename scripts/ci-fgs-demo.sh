#!/usr/bin/env bash
# CI only: record the Play Console foreground-service demo (mediaPlayback + dataSync) on an emulator.
set -u
PKG=com.nexwavestudio.nexplay
A=com.drishya.player
OUT=demo; mkdir -p "$OUT"

dump() { rm -f ui.xml; adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull -q /sdcard/ui.xml ui.xml >/dev/null 2>&1; }
ui_log() { dump; python3 - "$1" <<'PY'
import sys, xml.etree.ElementTree as ET
try: root = ET.parse("ui.xml").getroot()
except Exception: print("UI|", sys.argv[1], "(no dump)"); raise SystemExit
for n in root.iter("node"):
    t, d, r = n.get("text",""), n.get("content-desc",""), n.get("resource-id","").split("/")[-1]
    if t or d or r or n.get("class","").endswith("ImageButton"):
        print("UI|", sys.argv[1], "|", n.get("package","")[-12:], "|", r, "|", t[:400] if n.get("class","").endswith("EditText") else t[:50], "|", d[:40], "|", n.get("class","").split(".")[-1], "|", n.get("bounds"))
PY
}
# find: attr value [nth] -> "x y"
find() { dump; python3 - "$@" <<'PY'
import sys, re, xml.etree.ElementTree as ET
attr, val = sys.argv[1], sys.argv[2]; nth = int(sys.argv[3]) if len(sys.argv) > 3 else 0
try: root = ET.parse("ui.xml").getroot()
except Exception: raise SystemExit
hits = []
if attr in ("trbtn", "trcard", "contains"):
    parent = {c: p for p in root.iter() for c in p}
    def under(n, rid):
        while n is not None:
            if n.get("resource-id","").endswith(":id/" + rid): return True
            n = parent.get(n)
        return False
    for n in root.iter("node"):
        if attr == "trbtn" and n.get("class","").endswith("ImageButton") and under(n, "tr_list"): pass
        elif attr == "trcard" and parent.get(n) is not None and parent[n].get("resource-id","").endswith(":id/tr_list"): pass
        elif attr == "contains" and val.lower() in (n.get("text","") + " " + n.get("content-desc","")).lower(): pass
        else: continue
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds"))); hits.append(((x1+x2)//2, (y1+y2)//2))
    if len(hits) > nth: print(*hits[nth])
    raise SystemExit
for n in root.iter("node"):
    v = n.get(attr, "")
    ok = (attr == "resource-id" and v.endswith(":id/" + val)) or (attr == "class" and v == val) \
         or (attr not in ("resource-id", "class") and v.strip().lower() == val.lower())
    if ok:
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds"))); hits.append(((x1+x2)//2, (y1+y2)//2))
if len(hits) > nth: print(*hits[nth])
PY
}
tap() { local b; b=$(find "$@"); if [ -n "$b" ]; then adb shell input tap $b; echo "TAP $* at $b"; return 0; fi; echo "MISS $*"; return 1; }
tt() { tap text "$1" || tap content-desc "$1"; }
longtap() { local b; b=$(find "$@"); [ -n "$b" ] && adb shell input swipe $b $b 1200 && echo "LONG $* at $b"; }
shade() { adb shell input swipe 540 5 540 1100 400; sleep 1; adb shell cmd statusbar expand-notifications; sleep 2; }
pct() { adb shell dumpsys notification --noredact > notif.txt 2>/dev/null; grep -oE "android.progress=[A-Za-z]+ \([0-9]+\)" notif.txt | grep -oE "[0-9]+" | sort -n | tail -1; }
notif_log() { adb shell dumpsys notification --noredact | grep -E "pkg=com.nexwave|android.title=|android.text=|android.progress" | head -30 | sed "s/^/NOTIF| $1 /"; }
playing() { adb shell dumpsys media_session | grep -qE "state=PLAYING|state=PlaybackState \{state=3"; }
# keep tapping "I agree" until no legal dialog is left (the app can stack two)
agree() { local seen=0; for i in 1 2 3 4 5 6 7 8; do if tt "I agree"; then seen=1; sleep 2; elif [ $seen = 1 ] || [ $i -ge 4 ]; then return 0; else sleep 2; fi; done; }
ours() { adb shell dumpsys window | grep -E "mCurrentFocus" | grep -q "$PKG"; }
rec_start() { adb shell "screenrecord --bit-rate 8000000 --time-limit 175 /data/local/tmp/$1.mp4" & REC=$!; sleep 1; }
rec_stop() { adb shell pkill -INT screenrecord; wait $REC 2>/dev/null; sleep 2; adb pull -q "/data/local/tmp/$1.mp4" "$OUT/$1.mp4" && echo "REC $1 $(stat -c %s "$OUT/$1.mp4")"; }

# Sample media ----------------------------------------------------------------
ffmpeg -loglevel error -y -f lavfi -i "sine=frequency=330:duration=180" -metadata title="Sample Song" -metadata artist="Filmi Play demo" -metadata album="Demo" -c:a libmp3lame -b:a 128k "Sample Song.mp3"
adb shell mkdir -p /sdcard/Music && adb push -q "Sample Song.mp3" "/sdcard/Music/Sample Song.mp3"
for p in READ_MEDIA_VIDEO READ_MEDIA_AUDIO POST_NOTIFICATIONS READ_MEDIA_VISUAL_USER_SELECTED; do adb shell pm grant $PKG android.permission.$p || true; done
adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1 || true
adb shell settings put secure immersive_mode_confirmations confirmed
# endless in-app animations keep uiautomator from ever seeing an idle screen
adb shell settings put global animator_duration_scale 0
echo "NET host: $(nc -z -w2 127.0.0.1 6881 && echo seeder-ok) $(nc -z -w2 127.0.0.1 6969 && echo tracker-ok)"
echo "NET emu: $(adb shell 'echo | nc -w 2 10.0.2.2 6881 >/dev/null && echo seeder-ok; echo | nc -w 2 10.0.2.2 6969 >/dev/null && echo tracker-ok' 2>&1 | tr '\n' ' ')"
sleep 6

# Sample torrent: our own sample video seeded by the CI host itself (10.0.2.2 from the emulator) ----
MAG=$(cat magnet_local.txt); echo "USING $MAG"
adb shell am force-stop $PKG; adb shell pm clear $PKG >/dev/null
for p in READ_MEDIA_VIDEO READ_MEDIA_AUDIO POST_NOTIFICATIONS READ_MEDIA_VISUAL_USER_SELECTED; do adb shell pm grant $PKG android.permission.$p || true; done
adb shell rm -rf /sdcard/Download/Filmi* /sdcard/Movies/Filmi* 2>/dev/null
adb shell settings put system show_touches 1
adb shell input keyevent KEYCODE_HOME; sleep 2

# Part 1: mediaPlayback ---------------------------------------------------------
rec_start part1
adb shell am start -n "$PKG/$A.SplashScreenActivity" >/dev/null; sleep 6
ui_log home
tt "Music"; sleep 4; ui_log music
for i in 1 2 3; do tap resource-id row_name || tt "Sample Song"; sleep 5; playing && break; echo "NOT PLAYING yet"; done
ui_log nowplaying
adb shell input keyevent KEYCODE_HOME; sleep 3
echo "DIAG media_session:"; adb shell dumpsys media_session | grep -E "package=|state=PlaybackState|active=" | head -12
echo "DIAG services:"; adb shell dumpsys activity services $PKG | grep -E "ServiceRecord|isForeground|foregroundId|startRequested" | head -20
notif_log after_home
shade; sleep 2; ui_log shade1
paused=0; for i in 1 2; do tap content-desc "Pause" && paused=1 && break; sleep 1; done
# uiautomator often cannot dump the shade while the media card animates: its Pause button sits here on a 1080x2400 pixel_6
[ $paused = 1 ] || { adb shell input tap 932 735; echo "TAP media pause by position"; }; sleep 4
ui_log shade1b; playing && echo "STILL PLAYING" || echo "PAUSED OK"
adb shell cmd statusbar collapse; sleep 1; adb shell input keyevent KEYCODE_HOME; sleep 2
rec_stop part1
adb shell am force-stop $PKG

# Part 2: dataSync (torrent download) ------------------------------------------
rec_start part2
adb shell am start -n "$PKG/$A.SplashScreenActivity" >/dev/null; sleep 6
tt "Downloads"; sleep 3; ui_log downloads
tt "Open Downloader"; sleep 3; tt "Torrents"; sleep 2; ui_log downloader0
tap resource-id tr_magnet; sleep 1
adb shell input text "$(echo "$MAG" | sed 's/&/\\&/g')"; sleep 1
adb shell input keyevent KEYCODE_BACK; sleep 1; ui_log typed
tap resource-id tr_add; sleep 3; ui_log legal
agree; sleep 4
if [ -n "$(find resource-id tr_none_title)" ]; then echo "RETRY add via VIEW intent"; ui_log notadded; adb logcat -d | grep -iE "toast|nexplay|torrent" | tail -15
  adb shell am start -n "$PKG/$A.DownloaderActivity" -a android.intent.action.VIEW -d "'$MAG'" >/dev/null; sleep 4; agree; fi
sleep 8; ui_log list1; notif_log list1
adb shell input keyevent KEYCODE_HOME; sleep 3
shade; ui_log shade2; for i in 1 2 3 4; do sleep 3; echo "PCT $(pct)"; done
rec_stop part2; rec_start part3
tap contains "% ·" || tap contains "peers" || tap contains "Filmi Play"; sleep 4
if ! ours; then adb shell cmd statusbar collapse; sleep 1; adb shell am start -n "$PKG/$A.DownloaderActivity" >/dev/null; sleep 4; fi
ui_log back_in_app
if [ -z "$(find trbtn x 1)" ]; then adb shell am start -n "$PKG/$A.DownloaderActivity" >/dev/null; sleep 4; ui_log downloader; fi
sleep 4
# in-app pause: second icon button on the torrent card (play, pause, trackers)
tap trbtn x 1; sleep 5; ui_log paused; echo "PCT $(pct)"; notif_log paused
# cancel: long-press the card -> "Remove and delete files"
longtap trcard x; sleep 2; ui_log bye
if ! tt "Remove and delete files"; then b=$(find trcard x); [ -n "$b" ] && set -- $b && adb shell input swipe $1 $2 80 $2 400; sleep 2; ui_log bye2; tt "Remove and delete files"; fi
sleep 4; ui_log removed; notif_log removed
adb shell input keyevent KEYCODE_HOME; sleep 2
rec_stop part3

adb shell settings put system show_touches 0
echo "===== TORRENT LOG ====="; adb logcat -d | grep -iE "NexTorrent|libtorrent" | tail -30
echo "===== CRASH BUFFER ====="; adb logcat -d -b crash | tail -60 || true
