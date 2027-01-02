"""CI only: pictures of every page in one language and letter size, to compare text before and after."""
import os, sys
LANG, BIG = sys.argv[1], sys.argv[2] == "1"
src = open("scripts/ci-bug-check.py").read().split("\nP = sys.argv[1]")[0]
exec(src)
SDK = setup(); web()
sh(f"cmd locale set-app-locales {PKG} --locales {LANG}")
if BIG: sh("settings put system font_scale 1.3"); sh("wm density 450")
W, H = 1080, 2400
def up(n=1, d=1100):
    for _ in range(n): sh(f"input swipe 540 1750 540 {1750-d} 350"); zz(.8)
def page(name, screen, w=5, scrolls=0):
    dbg(screen, w) if screen else (stop(), launch(6)); shot(name)
    for i in range(scrolls): up(); zz(.5); shot(f"{name}_{i+2}")
    crash(name)
sh(f"cp '/sdcard/Movies/Show/Show S01E01.mp4' '/sdcard/Movies/Show/A very long film name that does not fit on one line 2024 Telugu.mp4'")
sh("content call --method scan_volume --uri content://media --arg external_primary", 90)
play("Goa trip", w=9); back(2)
page("home", "", scrolls=2)
tapxy(390, 800 if not BIG else 900, 3); shot("time")
page("folders", "folders"); page("folder", "folder:Show"); page("all", "allvideos", 6)
hold(540, 1300); shot("tick"); back()
for s in ("playlists", "playlist", "music"): page(s, s, 6)
page("search", "search:sh", 6)
page("downloads", "downloads"); page("me", "me", scrolls=3); page("playback", "playback", scrolls=4)
for s in ("vmenu", "hmenu", "theme", "colour", "newpl", "pin", "nas", "compare", "recap", "clip"): page(s, s, 6)
page("widgets", "widgets", 7, 1)
dbg("audio", 12); shot("audio_done"); stop()
page("kids", "kids", 6); dbg("kidsoff", 5); stop()
# player
def player(name, extra="", r=0, w=8):
    stop(); rot(r, 2); play("Show S01E01", "Goa trip", w=w, extra=extra); return name
player("p"); tapxy(540, 1200 if False else 420, 1); shot("player_portrait")
rot(1, 3); tapxy(1200, 540, 1); shot("player_land"); rot(0, 1)
for t in (0, 1, 2, 3, 9):
    player(f"panel{t}", f"--ei debug_panel {t}", w=5); shot(f"panel{t}")
    if t < 4: up(1, 700); shot(f"panel{t}_2")
rot(1, 2); play("Show S01E01", "Goa trip", w=5, extra="--ei debug_panel 1"); shot("panel_land"); rot(0, 1); stop()
# songs
play("Godari gattu", "Rain on the roof", "1947", kind="audio", act="MusicActivity", w=6); shot("song"); sh("input keyevent MEDIA_PAUSE"); zz(1); tapxy(660, 1850, 3); shot("song_queue"); back(1)
play("Godari gattu", kind="audio", act="MusicActivity", w=4); tapxy(420, 1850, 3); shot("song_sleep"); stop()
# downloader
sh(f"am start -n {PKG}/{A}.DownloaderActivity --ei tab 0"); zz(5); shot("dl_empty"); stop()
send("https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8", 12); shot("dl_result"); up(); shot("dl_result_2"); stop()
send("http://10.0.2.2:8088/show/Show%20S01E01.mp4", 9); up(); tap(None, 6, id="dl_go", quiet=True); shot("dl_list"); stop()
sh(f"am start -n {PKG}/{A}.DownloaderActivity --ei tab 2"); zz(5); shot("tor_empty"); stop()
send("magnet:?xt=urn:btih:65d4e1fde1e4171586e9e936a2386af02f34b493&dn=Village+Film+2024", 8); shot("tor_terms"); tapxy(800, 1900, 1) if False else None
u = [x for x in ui() if x["id"] == "button1"]
if u: tapxy(*u[0].xy, 6)
shot("tor_row"); stop()
page("downloads_used", "downloads", 6)
# first-run page and no permission
for p in ("READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO", "READ_MEDIA_VISUAL_USER_SELECTED"): sh(f"pm revoke {PKG} android.permission.{p}")
stop(); launch(7); shot("first_run"); stop()
crash("end"); say("FINISHED")
for f in sorted(glob.glob("pop/*.png")):
    j = f[:-4] + ".jpg"; subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", f, "-vf", "scale=iw/2:-1", "-q:v", "6", j])
    if os.path.exists(j):
        print("IMG_BEGIN", os.path.basename(j)); b = base64.b64encode(open(j, "rb").read()).decode()
        for i in range(0, len(b), 3000): print("IMG|", b[i:i+3000])
        print("IMG_END", flush=True)
