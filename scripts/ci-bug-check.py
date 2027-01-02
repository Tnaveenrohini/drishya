"""CI only: drives the real app on an emulator and prints what it does. Changes nothing in the app."""
import re, subprocess, sys, time, os, base64, glob, threading, http.server
PKG, A = "com.nexwavestudio.nexplay", "com.drishya.player"
D = f"/data/data/{PKG}"
os.makedirs("pop", exist_ok=True)

def adb(*a, t=60, raw=False):
    try:
        r = subprocess.run(["adb", *a], capture_output=True, timeout=t)
        return r.stdout if raw else (r.stdout + r.stderr).decode("utf8", "ignore")
    except subprocess.TimeoutExpired:
        return b"" if raw else "TIMEOUT"
def sh(c, t=60): return adb("shell", c, t=t)
def say(*a): print(time.strftime("%M:%S"), *a, flush=True)
def zz(s): time.sleep(s)

class N(dict):
    @property
    def xy(s): a = s["b"]; return (a[0]+a[2])//2, (a[1]+a[3])//2
def ui(tries=4):
    for _ in range(tries):
        sh("rm -f /sdcard/u.xml"); sh("uiautomator dump /sdcard/u.xml", 30); x = sh("cat /sdcard/u.xml")
        if "Application Not Responding" in x or "isn&apos;t responding" in x or "isn't responding" in x:
            say("ANR-BOX", re.findall(r'text="([^"]*respond[^"]*)"', x)); sh("input keyevent ENTER"); zz(2); continue
        out = []
        for n in re.findall(r"<node[^>]*>", x):
            g = lambda k: (re.search(k + r'="([^"]*)"', n) or [0, ""])[1].replace("&amp;", "&").replace("&#10;", " ")
            b = list(map(int, re.findall(r"\d+", g("bounds"))))
            if len(b) == 4: out.append(N(t=g(" text"), d=g("content-desc"), id=g("resource-id").split("/")[-1], b=b, sel=g("selected"), pkg=g("package"), cls=g("class")))
        if out: return out
        zz(1)
    return []
def texts(u=None, n=40):
    u = ui() if u is None else u
    return " | ".join([x["t"] or x["d"] for x in u if (x["t"] or x["d"])][:n])[:900]
def find(w, u=None, id=None):
    u = ui() if u is None else u
    if id: return [x for x in u if x["id"] == id and (not w or w in x["t"] or w in x["d"])]
    return [x for x in u if w in (x["t"], x["d"])] or [x for x in u if w.lower() in (x["t"] + "|" + x["d"]).lower()]
def tapxy(x, y, w=1.5): sh(f"input tap {x} {y}"); zz(w)
def tap(w=None, w8=2, id=None, last=False, quiet=False):
    for _ in range(3):
        u = ui(); f = find(w, u, id)
        if f:
            n = f[-1 if last else 0]; tapxy(*n.xy, w8); return True
        zz(1)
    if not quiet: say("MISS", w, id, "::", texts(u))
    return False
def hold(x, y, ms=900): sh(f"input swipe {x} {y} {x} {y} {ms}"); zz(1.5)
def back(w=1.5): sh("input keyevent BACK"); zz(w)
def home(w=1.5): sh("input keyevent HOME"); zz(w)
def shot(n):
    open(f"pop/{n}.png", "wb").write(adb("exec-out", "screencap", "-p", raw=True)); say("SHOT", n)
def stop():
    if "Chooser" in top() or "Resolver" in top(): back(1)
    for p in ("com.android.intentresolver", PKG): sh(f"am force-stop {p}")
    zz(1)
def launch(w=6): sh(f"am start -n {PKG}/{A}.MainActivity"); zz(w)
def dbg(s, w=6): stop(); sh(f"am start -n {PKG}/{A}.MainActivity --es debug_screen '{s}'"); zz(w)
def top(): return (re.findall(r"topResumedActivity=.*?/([\w.]+)", sh("dumpsys activity activities")) or ["?"])[0].split(".")[-1]
def pid(): return sh(f"pidof {PKG}").strip()
def media():
    s = sh("dumpsys media_session"); i = s.find(f"package={PKG}")
    if i < 0: return "no-session"
    p = s[i:i+2500]
    st = re.search(r"state=PlaybackState \{state=(\w+)(?:\(\d+\))?, position=(-?\d+).*?speed=([\d.]+)", p)
    d = re.search(r"description=([^\n]*)", p)
    return f"{st[1]} pos={int(st[2])/1000:.1f}s x{st[3]} [{d[1][:60] if d else ''}]" if st else "no-state"
def crash(tag=""):
    c = sh("logcat -d -b crash")
    f = [l for l in c.splitlines() if "AndroidRuntime" in l or "libc" in l]
    if f: say("CRASH", tag); print("\n".join(f[:28]), flush=True); adb("logcat", "-b", "crash", "-c")
    return bool(f)
def log(pat, n=12):
    return [l[:230] for l in adb("logcat", "-d", "-v", "time", t=90).splitlines() if re.search(pat, l)][-n:]
def clearlog(): adb("logcat", "-c")
def vid(name, kind="video"):
    s = sh(f"content query --uri content://media/external/{kind}/media --projection _id:_display_name")
    m = [re.search(r"_id=(\d+)", l)[1] for l in s.splitlines() if name in l]
    return f"content://media/external/{kind}/media/{m[0]}" if m else None
def play(*names, w=6, kind="video", act="PlayerActivity", index=0, extra=""):
    us = [vid(n, kind) or "missing" for n in names]
    sh(f"am start -n {PKG}/{A}.{act} --esal uris '{','.join(us)}' --esal titles '{','.join(names)}' --ei index {index} {extra}"); zz(w)
def pref(file, **kv):
    """Write settings the way the app stores them; the app must be stopped."""
    x = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map>"
    for k, v in kv.items():
        if isinstance(v, bool): x += f'<boolean name="{k}" value="{str(v).lower()}" />'
        elif isinstance(v, int): x += f'<int name="{k}" value="{v}" />'
        elif isinstance(v, (list, set)): x += f'<set name="{k}">' + "".join(f"<string>{i}</string>" for i in v) + "</set>"
        else: x += f'<string name="{k}">{v}</string>'
    open("s.xml", "w").write(x + "</map>"); adb("push", "-q", "s.xml", f"{D}/shared_prefs/{file}.xml")
    sh(f"chown {UID}:{UID} {D}/shared_prefs/{file}.xml; restorecon -R {D}/shared_prefs")
def getpref(file): return sh(f"cat {D}/shared_prefs/{file}.xml")
def rot(r, w=4): sh("settings put system accelerometer_rotation 0"); sh(f"settings put system user_rotation {r}"); zz(w)
def rows(u=None): return [x["t"] for x in (u or ui()) if x["id"] == "video_name"]

def setup():
    adb("root"); zz(3); adb("wait-for-device")
    for k in ("animator_duration_scale", "transition_animation_scale", "window_animation_scale"): sh(f"settings put global {k} 0")
    sh("settings put secure immersive_mode_confirmations confirmed"); sh("settings put global hide_error_dialogs 1")
    sdk = int(sh("getprop ro.build.version.sdk").strip() or 0); say("SDK", sdk)
    for p in ("READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO", "POST_NOTIFICATIONS") if sdk >= 33 else ("READ_EXTERNAL_STORAGE",): sh(f"pm grant {PKG} android.permission.{p}")
    for s, d in (("bulk", "Movies/Bulk"), ("show", "Movies/Show"), ("films", "Movies"), ("bad", "Movies/Bad"), ("one", "Movies/Lonely"), ("songs", "Music")):
        sh(f"mkdir -p /sdcard/{d}")
        for f in sorted(glob.glob(f"media/{s}/*")): adb("push", "-q", f, f"/sdcard/{d}/")
    if sdk >= 30: sh("content call --method scan_volume --uri content://media --arg external_primary", 90)
    else:
        for f in sh("find /sdcard/Movies /sdcard/Music -type f").splitlines(): sh(f"am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d 'file://{f.strip()}'")
    zz(3); launch(9); say("FIRST", top(), texts()); stop()
    global UID; UID = sh(f"stat -c %u {D}").strip()
    say("VIDEOS", sh("content query --uri content://media/external/video/media --projection _display_name:duration").count("Row"))
    say("BAD", [l for l in sh("content query --uri content://media/external/video/media --projection _display_name:duration").splitlines() if "broken" in l])
    say("AUDIO", sh("content query --uri content://media/external/audio/media --projection _display_name:duration:title:album"))
    return sdk

# ------------------------------------------------------------------ parts
def nav():
    say("== N1 list place after a video")
    dbg("allvideos", 7)
    for _ in range(4): sh("input swipe 540 1800 540 700 300"); zz(.8)
    zz(1); a = rows(); say("before", a); shot("n1_before")
    n = find("", None, "video_name"); n = n[len(n)//2]; tapxy(*n.xy, 6); say("open", top(), media()); back(3); b = rows(); say("after back", b, "SAME" if a == b else "MOVED"); shot("n1_after")
    for _ in range(4): sh("input swipe 540 1800 540 700 300"); zz(.8)
    zz(1); a = rows(); home(3); launch(4); b = rows(); say("home+return", a, b, "SAME" if a == b else "MOVED")
    say("== N2 long press in the middle of the list")
    for _ in range(4): sh("input swipe 540 1800 540 700 300"); zz(.8)
    zz(1); a = rows(); n = find("", None, "video_name"); n = n[len(n)//2]; say("hold", n["t"]); hold(*n.xy); b = rows(); say("after hold", a, b, "SAME" if a == b else "MOVED"); shot("n2"); say(texts()); back()
    say("== N3 turn the phone on Music")
    stop(); launch(7); say("home", texts()); tap("Music", 3); m0 = texts(); say("music", m0); shot("n3_music")
    rot(1); say("landscape", texts()); shot("n3_land"); rot(0); say("portrait again", texts()); shot("n3_back"); tap("Music", 3); say("after tapping Music", texts()); shot("n3_tapmusic")
    tap("Videos", 2); tap("Music", 3); say("Videos then Music", texts(n=14))
    say("== N5 app closed by Android in the background")
    stop(); launch(7); tap("Music", 3); home(2); sh(f"am kill {PKG}"); zz(2); say("pid after kill", pid()); sh(f"monkey -p {PKG} -c android.intent.category.LAUNCHER 1"); zz(7); say("returned", texts(n=14)); tap("Music", 3); say("tap Music", texts(n=14)); shot("n5")
    say("== N4 turn the phone inside a folder")
    stop(); launch(7); tap("Folders", 3); say(texts()); tap("Show", 3); say("folder", rows(), texts(n=12)); rot(1); rot(0); say("after turning", rows()[:3], texts(n=14)); shot("n4")
    say("== N6 delete the only video of a folder")
    dbg("folder:Lonely", 7); say(rows(), texts(n=10)); tap(None, 2, id="item_more"); say("menu", texts()); tap("Delete", 3); say("dialog", texts()); tap("Allow", 4, quiet=True) or tap("Delete", 4, last=True); say("after delete", texts()); shot("n6")
    crash("nav")

def video():
    say("== V1 broken video on its own")
    clearlog(); play("broken film", w=12); say(top(), media()); a = len(log("Playback error", 9999)); zz(12); b = len(log("Playback error", 9999)); say("errors after 12s / 24s", a, b); shot("v1"); print("\n".join(log("Playback error|ExoPlaybackException|Caused by", 8))); stop()
    say("== V1b broken video between good ones")
    clearlog(); play("Show S01E01", "broken film", "Show S01E02", w=5, index=1); zz(8); say(top(), media(), len(log("Playback error", 9999))); stop()
    say("== V2 one video reaches its end")
    play("bulk 01", w=4)
    for _ in range(8): say(media()); zz(2)
    shot("v2"); stop()
    say("== V3 next episode card")
    play("Show S01E01", "Show S01E02", w=3)
    for _ in range(14): u = ui(1); say(media(), [x["t"] for x in u if x["id"].startswith("up_next") and x["t"]]); zz(1)
    shot("v3"); stop()
    say("== V4 play once")
    pref("settings", play_mode=2); play("bulk 01", "bulk 02", "bulk 03", w=3)
    for _ in range(9): say(media()); zz(2)
    say("pref", re.findall(r'play_mode" value="\d"', getpref("settings"))); stop()
    say("== V4b play the next video = off")
    pref("settings", pb_auto_next=False); play("bulk 01", "bulk 02", w=3)
    for _ in range(7): say(media()); zz(2)
    stop(); pref("settings", pb_auto_next=True)
    say("== V5 next video quickly after Back")
    for d in (.1, .3, .5, .8, 1.2, .2, .4, .6):
        dbg("allvideos", 6); u = [x for x in ui() if x["id"] == "video_name"]
        if len(u) < 4: say("rows?", texts()); continue
        x1, x2 = u[1], u[3]
        sh(f"input tap {x1.xy[0]} {x1.xy[1]}"); zz(5); m1 = media()
        sh(f"input keyevent BACK; sleep {d}; input tap {x2.xy[0]} {x2.xy[1]}"); zz(3); m2 = media(); zz(3); say("gap", d, "| first", m1, "| then", m2, "|", media(), top())
    say("== V6 song quickly after a video")
    for d in (.2, .6, 1.0):
        stop(); play("Show S01E01", w=5); sh(f"input keyevent BACK; sleep {d}"); play("Godari gattu", kind="audio", act="MusicActivity", w=5); say("gap", d, media(), top())
    stop()
    say("== V7 Home makes a small window")
    play("Show S01E01", w=5); home(4); say(top(), "pinned" if "mWindowingMode=pinned" in sh("dumpsys activity activities") or "windowingMode=pinned" in sh("dumpsys activity activities") else "no small window", media()); shot("v7"); stop()
    say("== V8 http video address")
    clearlog(); sh(f"am start -n {PKG}/{A}.PlayerActivity -a android.intent.action.VIEW -d 'http://10.0.2.2:8088/films/Goa%20trip.mp4' -t video/mp4"); zz(10); say(top(), media()); shot("v8"); print("\n".join(log("leartext|Playback error|Caused by", 6))); stop()
    crash("video")

def music():
    say("== M1 a song that cannot be read in the queue")
    clearlog(); S = ["Vennela paata", "broken song", "Godari gattu", "Rain on the roof"]
    play(*S, kind="audio", act="MusicActivity", w=6); say(top(), media()); shot("m1_ok")
    sh("input keyevent MEDIA_NEXT"); zz(6); say("after next", media()); zz(5); say(media()); shot("m1_bad"); say(texts()); print("\n".join(log("Playback error|Caused by", 5)))
    sh("input keyevent MEDIA_PLAY"); zz(4); say("after headset play", media())
    tap("Play", 4, quiet=True); say("after Play on the page", media()); tap("Queue", 3, quiet=True); say(texts()); tap("Godari gattu", 4, last=True); say("after picking a song", media()); stop()
    say("== M1b the broken song first, then the mini bar")
    play("broken song", "Godari gattu", kind="audio", act="MusicActivity", w=6); say(media()); back(3); say(top(), texts()); shot("m1b")
    stop()
    say("== M2 speed from a video to a song")
    play("Goa trip", w=5); sh("input keyevent MEDIA_PAUSE"); zz(1); tapxy(1200, 300, 1); say(texts()); tap("Speed", 2, quiet=True) or tap(None, 2, id="chip_speed"); say("speed panel", texts()); tap("2×", 2, quiet=True) or tap("2x", 2, quiet=True) or tap("2.0", 2, quiet=True); sh("input keyevent MEDIA_PLAY"); zz(2); say(media()); shot("m2_speed")
    tapxy(1200, 300, 1); tap(None, 3, id="btn_minimize"); say("small player", top(), media()); shot("m2_mini"); play("Godari gattu", kind="audio", act="MusicActivity", w=5); say("song", media()); shot("m2_song"); stop()
    say("== M3 Stop on the notification, then Play")
    play("Godari gattu", "Rain on the roof", kind="audio", act="MusicActivity", w=6); say(media()); sh("cmd statusbar expand-notifications"); zz(3); say(texts()); shot("m3_shade"); tap("Stop", 3, quiet=True) or say("no Stop seen"); sh("cmd statusbar collapse"); zz(2); say("stopped", media(), top()); tap("Play", 4, quiet=True); say("after Play", media(), texts(n=12)); shot("m3_after"); back(3); say("home", top(), texts(n=12)); shot("m3_home")
    tap(None, 4, id="mini_play", quiet=True); say("mini play", media()); stop()
    say("== M4 turn the phone on the song page")
    play("Godari gattu", "Rain on the roof", kind="audio", act="MusicActivity", w=6); rot(1); say(media(), top(), texts()); shot("m4_land"); rot(0); say(media(), texts()); stop()
    say("== M5 songs hidden by their name")
    dbg("music", 7); say(texts(n=40)); shot("m5")
    say("== M6 song with the screen off")
    play("Godari gattu", "Rain on the roof", kind="audio", act="MusicActivity", w=5); sh("input keyevent POWER"); zz(40); say("40 s later", media()); sh("input keyevent WAKEUP"); sh("wm dismiss-keyguard"); zz(2); say(media(), top()); stop()
    crash("music")

def export():
    for s in ("shrink", "audio", "clip"):
        say("== X turn the phone during", s); clearlog(); dbg(s, 5); say(texts()); shot(f"x_{s}"); rot(1, 3); say("pid", pid(), texts(n=10)); rot(0, 3); zz(15); say("pid", pid(), top()); print("\n".join(log("WindowLeaked|has leaked window|not attached", 4))); crash(s); stop()
    say("== X saving finishes without turning"); dbg("shrink", 5); zz(40); say(top(), texts(n=12)); shot("x_done"); crash("shrink plain"); stop()
    say("saved", sh("ls -la '/sdcard/Movies/Filmi Play' '/sdcard/Music/Filmi Play'"))
    say("== P a private video on the home-screen widget")
    u = vid("Goa trip"); pref("private", uris=[u]); dbg("allvideos", 6); say("listed?", "Goa trip" in texts(n=80)); stop()
    play("Goa trip", w=14); back(3); stop(); say("widget remembers", re.findall(r'last_\w+"[^<]*<?', getpref("widgets"))[:4], sh(f"grep -l 'Goa trip' {D}/shared_prefs/*.xml"))
    dbg("widgets", 6); say(texts()); shot("p_widget"); stop()
    say("recent + home", ); launch(7); say(texts()); shot("p_home"); stop()
    say("== PIN wrong tries survive closing the app?"); dbg("pin", 6); say(texts()); shot("pin"); stop()
    say("== B backup"); clearlog(); dbg("backup", 9); print("\n".join(log("NexBackup", 3))); stop()
    for s in ("me", "playback", "recap", "compare", "nas", "kids", "kidsoff", "newpl", "vmenu", "hmenu", "theme", "colour", "playlist"):
        dbg(s, 5); rot(1, 3); rot(0, 3); ok = pid(); say("turned on", s, "pid", ok, top()); crash(s)
    crash("export")

def web():
    class H(http.server.SimpleHTTPRequestHandler):
        def __init__(s, *a, **k): super().__init__(*a, directory="media", **k)
        def log_message(s, *a): pass
    threading.Thread(target=http.server.ThreadingHTTPServer(("0.0.0.0", 8088), H).serve_forever, daemon=True).start()

def send(text, w=6): sh(f"am start -n {PKG}/{A}.DownloaderActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '{text}'"); zz(w)
def dl(sdk=34):
    say("== D1 download a link")
    URL = "https://raw.githubusercontent.com/mediaelement/mediaelement-files/master/big_buck_bunny.mp4"
    send(URL, 9); say(texts()); shot("d1"); tap(None, 1, id="dl_go")
    for _ in range(8): say(texts(n=30)[-260:]); zz(2)
    shot("d1_list"); say("files", sh("ls -laR /sdcard/Movies | grep -i -B3 bunny")); crash("link")
    say("== D1b hold a finished download, 6 tries")
    u = ui(); n = find("big_buck", u)
    say([(x["t"], x["id"], x["b"]) for x in n])
    if n:
        ok = 0
        for _ in range(6):
            hold(*n[-1].xy, 700); t = texts(n=60); opened = "Remove" in t or "Delete" in t or "Cancel" in t; ok += opened
            say("hold ->", "menu" if opened else "nothing"); 
            if opened: back(1)
        say("menus opened", ok, "of 6"); shot("d1_hold")
    say("== D1c tap plays it"); tapxy(*(n[-1].xy if n else (540, 1200)), 6); say(top(), media()); stop()
    if sdk < 30: return
    say("== D2 take away a running stream download")
    send("https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8", 12); say(texts()); shot("d2"); tap(None, 3, id="dl_go"); zz(3); say(texts()); u = ui(); n = [x for x in u if "%" in x["t"]]; say([(x["t"], x["b"]) for x in n])
    for _ in range(8):
        u = ui(); n = [x for x in u if "%" in x["t"]]
        if not n: break
        hold(*n[0].xy, 700); t = texts(n=60)
        if "Remove" in t or "Cancel" in t: break
    say(texts()); shot("d2_menu"); tap("Remove", 3, quiet=True) or tap("Cancel", 3, quiet=True); say("removed?", texts())
    for _ in range(6): zz(15); say("still working:", re.findall(r"FetchService", sh(f"dumpsys activity services {PKG}"))[:1], sh("ls -la '/sdcard/Movies/Filmi Play' 2>/dev/null; du -s " + D + "/cache")[-300:])
    shot("d2_end"); stop(); crash("hls")
def torrent():
    import libtorrent as lt, struct
    os.makedirs("share/Village Film 2024", exist_ok=True)
    os.system("cp 'media/films/Goa trip.mp4' 'share/Village Film 2024/Village.Film.2024.1080p.mp4'")
    open("share/Village Film 2024/Village.Film.2024.1080p.te.srt", "w").write("1\n00:00:01,000 --> 00:00:09,000\nNamaste\n")
    fs = lt.file_storage(); lt.add_files(fs, os.path.abspath("share/Village Film 2024")); t = lt.create_torrent(fs, 0, lt.create_torrent.v1_only)
    lt.set_piece_hashes(t, os.path.abspath("share")); t.add_tracker("http://10.0.2.2:6969/announce"); data = lt.bencode(t.generate()); ti = lt.torrent_info(data); h = str(ti.info_hash()); open("demo.torrent", "wb").write(data)
    class T(http.server.BaseHTTPRequestHandler):
        def do_GET(s):
            b = b"d8:intervali20e5:peers6:" + bytes([10, 0, 2, 2]) + struct.pack(">H", 6881) + b"e"
            s.send_response(200); s.send_header("Content-Length", str(len(b))); s.end_headers(); s.wfile.write(b)
        def log_message(s, *a): pass
    threading.Thread(target=http.server.ThreadingHTTPServer(("0.0.0.0", 6969), T).serve_forever, daemon=True).start()
    ses = lt.session({"listen_interfaces": "0.0.0.0:6881", "enable_dht": False, "enable_lsd": False, "enable_upnp": False, "enable_natpmp": False, "enable_outgoing_utp": False, "enable_incoming_utp": False, "allow_multiple_connections_per_ip": True, "min_reconnect_time": 1, "max_failcount": 1000})
    H = ses.add_torrent({"ti": ti, "save_path": os.path.abspath("share"), "flags": lt.torrent_flags.seed_mode}); H.set_upload_limit(900_000)
    say("== T1 download our own two-file torrent", h, [ti.files().file_path(i) for i in range(ti.num_files())])
    magnet = lt.make_magnet_uri(ti) + "&x.pe=10.0.2.2:6881"
    send(magnet, 8); say(texts()); shot("t1"); tap("Agree", 3, quiet=True) or tap("Continue", 3, quiet=True) or tap("OK", 3, quiet=True); say(texts())
    fwd = 0
    for i in range(40):
        zz(5); s = H.status(); done = f"/sdcard/Movies/Filmi Play"
        if i % 3 == 0: say("peers", s.num_peers, "sent", s.total_upload // 1000, "KB |", texts(n=30)[-300:])
        if i == 4 and s.total_upload == 0:
            for j, q in enumerate(sorted(set(re.findall(r":(\d+)\s", "\n".join(l for l in sh("ss -ltnp").splitlines() if "nexplay" in l))))): adb("forward", f"tcp:{7100+j}", f"tcp:{q}"); H.connect_peer(("127.0.0.1", 7100 + j)); fwd += 1
            say("dialling in", fwd)
        if "Village" in sh(f"ls '{done}' 2>/dev/null"): break
    shot("t1_done"); say("published", sh("ls -laR '/sdcard/Movies/Filmi Play'")); zz(6)
    say("left in the app", sh(f"find {D}/files/torrent-payloads {D}/files/torrents -type f"), "srt anywhere:", sh("find /sdcard /data/data/" + PKG + " -name '*.srt' 2>/dev/null"))
    say("== T2 Watch on the notification"); home(2); sh("cmd statusbar expand-notifications"); zz(3); say(texts()); shot("t2_shade"); clearlog()
    if not (tap("Watch", 9, quiet=True) or tap("Watch now", 9, quiet=True)):
        say("no Watch seen, using its address"); sh("cmd statusbar collapse"); sh(f"am start -n {PKG}/{A}.DownloaderActivity --ei tab 2 --es play_hash {h}"); zz(9)
    say(top(), media(), texts()); shot("t2_after"); print("\n".join(log("Toast|NotificationService.*toast", 4)))
    say("== T3 tapping the torrent notification while the link page is open"); stop(); sh(f"am start -n {PKG}/{A}.DownloaderActivity --ei tab 0"); zz(5); say([(x["t"], x["sel"]) for x in ui() if x["t"] in ("Link", "Torrent", "Video link", "Torrents")]); sh(f"am start -n {PKG}/{A}.DownloaderActivity --ei tab 2 -f 0x20000000"); zz(3); say(texts(n=12)); shot("t3")
    crash("torrent")

def monkey():
    seed = int(os.environ.get("SEED", "1"))
    for k in range(3):
        s = seed * 100 + k; stop(); launch(4); say("== monkey", s)
        o = sh(f"monkey -p {PKG} -s {s} --throttle 120 --pct-syskeys 0 --pct-appswitch 4 --pct-rotation 3 --ignore-security-exceptions -v 3500", 560); print("\n".join(o.splitlines()[-6:]))
        for l in o.splitlines():
            if re.search("CRASH|ANR|Exception", l): print(l[:200])
        crash(f"monkey {s}"); rot(0, 1); home()
    print("\n".join(log("ANR in|FATAL", 8)))

def old(sdk):
    say("== pages on this Android")
    for s in ("", "folders", "allvideos", "playlists", "music", "downloads", "me", "playback", "vmenu", "recap"):
        dbg(s, 6) if s else (stop(), launch(7)); say(s or "home", top(), texts(n=14)); shot(f"o_{s or 'home'}"); crash(s)
    for n in ("Goa trip", "Show S01E01"): stop(); play(n, w=7); say(n, top(), media()); shot("o_v_" + n[:3]); crash(n)
    stop(); play("Godari gattu", "Rain on the roof", kind="audio", act="MusicActivity", w=6); say(media()); shot("o_song"); home(2); say("background", media()); stop(); crash("song")
    dl(sdk)
    if sdk < 30:
        say("== delete a video"); dbg("folder:Lonely", 7); tap(None, 2, id="item_more"); tap("Delete", 3); say(texts(n=14)); tap("Delete", 4, last=True, quiet=True); say("after", texts(n=14), sh("ls /sdcard/Movies/Lonely")); shot("o_delete"); crash("delete")
        say("== save a small copy"); dbg("shrink", 45); say(texts(n=12)); shot("o_shrink"); say(sh("ls -laR '/sdcard/Movies/Filmi Play'")); crash("shrink")

def shade_stop():
    sh("cmd statusbar expand-notifications"); zz(3); shot("shade"); tapxy(975, 903, 3); sh("cmd statusbar collapse"); zz(2)

def again1():
    say("== V5 next video after Back, with what Android opened")
    for d in (.3, .8, 1.5, 2.5, 4):
        for k in (1, 2):
            dbg("allvideos", 7); u = [x for x in ui() if x["id"] == "video_name"]; x1, x2 = u[1], u[3]
            sh(f"input tap {x1.xy[0]} {x1.xy[1]}"); zz(6); m1 = media(); clearlog()
            sh(f"input keyevent BACK; sleep {d}; input tap {x2.xy[0]} {x2.xy[1]}"); zz(2); a = top(); zz(5)
            say("gap", d, "| first", m1, "| top after 2 s", a, "after 7 s", top(), media()); shot(f"v5_{d}_{k}")
            print("\n".join("   " + l[:170] for l in log(r"START u0.*nexplay|wm_finish_activity|ExoPlayerImpl.*(Init|Release)|Playback error|Displayed.*nexplay", 9)))
    stop()
    say("== V3 one episode on its own: normal, then Play once")
    for mode in (0, 2):
        pref("settings", play_mode=mode); play("Show S01E01", w=20)
        for i in range(8): say("mode", mode, media()); zz(1); (i == 4) and shot(f"v3_{mode}")
        stop()
    say("== V9 a long film reaches its end")
    pref("settings", play_mode=0); play("Show S01E01", w=5)
    for _ in range(12): sh("input keyevent MEDIA_FAST_FORWARD"); say(media()); zz(2)
    stop()

def again2():
    S = ["Vennela paata", "broken song", "Godari gattu", "Rain on the roof"]
    say("== M1 skip into the bad song, then try everything")
    play(*S, kind="audio", act="MusicActivity", w=6); sh("input keyevent MEDIA_NEXT"); zz(5); say("bad song", media())
    tap(None, 3, id="m_play"); say("Play", media()); tap(None, 3, id="m_next"); say("Next", media(), texts(n=8)); tap(None, 3, id="m_play"); say("Play again", media()); shot("m1_next")
    tap("Queue", 3, last=False); u = [x for x in ui() if x["t"] == "Rain on the roof"]; say([x["b"] for x in u]); u and tapxy(*u[0].xy, 4); say("picked Rain", media(), texts(n=6)); shot("m1_pick")
    back(2); stop()
    say("== M1 reopening the app after that"); launch(6); tap("Music", 3); tap("Godari gattu", 5, last=True); say("fresh start plays", top(), media()); stop()
    say("== M5 a song deleted while it waits in the queue")
    play("Vennela paata", "1947", "Godari gattu", kind="audio", act="MusicActivity", w=6); u = vid("1947", "audio"); say("delete", sh(f"content delete --uri {u}"), sh("rm -f '/sdcard/Music/1947.mp3'")); sh("input keyevent MEDIA_NEXT"); zz(5); say(media()); tap(None, 3, id="m_play"); say("Play", media()); shot("m5_deleted"); stop()
    say("== M3 Stop on the notification, then Play on the song page")
    play("Godari gattu", "Rain on the roof", kind="audio", act="MusicActivity", w=6); shade_stop(); say("stopped", media(), top()); shot("m3_stopped"); tap(None, 4, id="m_play"); say("Play", media()); shot("m3_play"); stop()
    say("== M3b the same through the small bar on the Music page")
    launch(6); tap("Music", 3); tap("Godari gattu", 5, last=True); say(top(), media()); back(3); say(top(), texts(n=30)); shot("m3b_page"); shade_stop(); say("stopped", media()); say(texts(n=16)); tap("Play", 4, quiet=True); say("Play on the disc", media()); shot("m3b_play"); stop()
    say("== M2 default speed 2x for videos, then a song")
    pref("settings", pb_speed=5); play("Show S01E01", w=6); say("video", media()); back(3); play("Godari gattu", kind="audio", act="MusicActivity", w=5); say("song after Back", media()); stop()
    play("Show S01E01", w=6); tapxy(1200, 540, 1); tapxy(360, 100, 4); say("small player", top(), media()); shot("m2_small"); play("Godari gattu", kind="audio", act="MusicActivity", w=5); say("song while the small player is open", media()); shot("m2_song"); stop()
    say("== H http address in the Downloader"); send("http://10.0.2.2:8088/show/Show%20S01E01.mp4", 9); say(texts()); shot("h_dl"); tap(None, 1, id="dl_go", quiet=True); zz(8); say(texts(n=40)[-250:]); stop()
    crash("again2")

def again3():
    say("== S Make smaller on an already small video")
    for name in ("bulk 01", "Alone", "Goa trip"):
        say(name, sh(f"ls -l /sdcard/Movies/*/'{name}.mp4' /sdcard/Movies/'{name}.mp4' 2>/dev/null"))
    dbg("shrink", 5); zz(14); shot("s_done"); print("\n".join(log("Toast", 3))); stop(); say(sh("ls -l '/sdcard/Movies/Filmi Play'"))
    say("== P a private video on the home-screen widget")
    u = vid("Goa trip"); pref("private", uris=[u]); play("Goa trip", w=14); back(3); stop(); dbg("widgets", 7); say(texts(n=12)); shot("p_widget"); stop(); launch(7); say("home", texts()); shot("p_home"); stop(); dbg("search:goa", 6); say("search", texts()); stop()
    say("== R turning the phone on every page")
    for s in ("me", "playback", "recap", "compare", "nas", "kids", "kidsoff", "newpl", "vmenu", "hmenu", "theme", "colour", "playlist", "pin", "downloads", "folders", "music"):
        clearlog(); dbg(s, 5); rot(1, 3); shot(f"r_{s}"); rot(0, 3); say(s, "pid", pid() or "DEAD", top()); crash(s)
    stop()
    say("== B backup"); clearlog(); dbg("backup", 9); print("\n".join(log("NexBackup", 3))); stop()
    say("== F very large letters"); sh("settings put system font_scale 1.3"); sh("wm density 480")
    for s in ("home", "music", "me", "downloads", "vmenu", "playback"): dbg(s, 6); shot(f"f_{s}"); crash(s)
    sh("settings put system font_scale 1.0"); sh("wm density reset"); crash("again3")

def again4():
    """Enter on the keyboard in every text box: the key itself and the phone keyboard's own button."""
    def box(name, n=0):
        u = [x for x in ui() if x["cls"].endswith("EditText")]; say(name, "boxes", [(x["id"], x["t"], x["b"]) for x in u])
        return u[n] if len(u) > n else None
    def press(name, prep, n=0):
        for how in ("key", "soft"):
            clearlog(); prep(); b = box(name, n)
            if not b: continue
            tapxy(*b.xy, 2); sh("input text abc"); zz(1); shot(f"k_{name}_{how}")
            sh("input keyevent ENTER") if how == "key" else tapxy(985, 2215, 1)
            zz(3); say(name, how, "pid", pid() or "DEAD", top()); shot(f"k_{name}_{how}_after"); crash(f"{name} {how}")
    press("downloads_link", lambda: dbg("downloads", 7))
    def dlr(tab): stop(); sh(f"am start -n {PKG}/{A}.DownloaderActivity --ei tab {tab}"); zz(6)
    press("link", lambda: dlr(0)); press("magnet", lambda: dlr(2))
    def q():
        stop(); play("Godari gattu", "Rain on the roof", kind="audio", act="MusicActivity", w=6); sh("input keyevent MEDIA_PAUSE"); zz(1); tap("Queue", 3); tap(None, 2, id="m_search", quiet=True)
    press("queue_search", q)
    press("search", lambda: dbg("search:b", 6)); press("newpl", lambda: dbg("newpl", 6)); press("nas", lambda: dbg("nas", 6)); press("nas2", lambda: dbg("nas", 6), 1); stop()
    say("== Downloads page: type a link, page redraws by itself?")
    dbg("downloads", 7); b = box("dl")
    if b: tapxy(*b.xy, 2); sh("input text https://example.com/a.mp4"); zz(12); box("dl after 12 s"); shot("k_typed")
    crash("again4")

def again5():
    say("== old Android, storage writing never allowed"); stop(); sh(f"pm revoke {PKG} android.permission.WRITE_EXTERNAL_STORAGE"); say(sh(f"dumpsys package {PKG} | grep -E 'EXTERNAL_STORAGE.*granted'"))
    send("https://raw.githubusercontent.com/mediaelement/mediaelement-files/master/big_buck_bunny.mp4", 9); tap(None, 2, id="dl_go"); zz(14); shot("w_link"); print("\n".join(log("SecurityException|DownloadManager|WRITE_EXTERNAL", 8))); say(texts(n=40)[-260:]); say(sh("ls -laR '/sdcard/Movies/Filmi Play'"))
    stop(); dbg("shrink", 30); shot("w_shrink"); say("shrink", sh("ls -la '/sdcard/Movies/Filmi Play'"), texts(n=8)); crash("shrink"); stop()
    dbg("audio", 20); shot("w_audio"); say("audio", sh("ls -la '/sdcard/Music/Filmi Play'"), texts(n=8)); crash("audio"); stop()

def wins(): return len(re.findall(r"Window #\d+ Window\{[^}]*" + re.escape(PKG), sh("dumpsys window windows")))
def again6():
    say("== D1b hold a finished download, 12 tries"); Y = 1146
    send("https://raw.githubusercontent.com/mediaelement/mediaelement-files/master/big_buck_bunny.mp4", 9); tap(None, 1, id="dl_go"); zz(10); shot("d_list"); base = wins(); ok = 0
    for i in range(12):
        sh(f"input swipe 640 {Y} 640 {Y} 650"); time.sleep(.6); n = wins(); ok += n > base; say("hold", i, "opened" if n > base else "nothing"); (i < 2) and shot(f"d_hold{i}")
        if n > base: back(1)
        zz(.37 * (i % 4))
    say("holds that worked", ok, "of 12"); ok = 0
    for i in range(12):
        sh(f"input swipe 640 {Y} 640 {Y} 120"); zz(2); t = top(); ok += t == "PlayerActivity"
        if t == "PlayerActivity": back(2)
        zz(.31 * (i % 4))
    say("finger-length taps that opened the film", ok, "of 12"); stop()
    say("== D2 take away a running stream download")
    send("https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8", 12); shot("s_ready"); tap(None, 4, id="dl_go"); shot("s_running"); base = wins()
    F = lambda: sh("ls -l '/sdcard/Movies/Filmi Play' 2>/dev/null; ls -l " + D + "/cache | grep fetch_").strip()
    say(F())
    for i in range(20):
        sh(f"input swipe 640 {Y} 640 {Y} 650"); time.sleep(.6)
        if wins() > base: say("menu after", i + 1, "tries"); break
        zz(.3)
    shot("s_menu"); tap("Remove", 2, quiet=True) or say("no Remove", texts()); shot("s_removed")
    for _ in range(14): zz(12); say("after removing:", F().replace("\n", " | ")[-230:], "| service", "FetchService" in sh(f"dumpsys activity services {PKG}"))
    shot("s_end"); crash("again6")

def again7():
    say("== R1 page closes while a small copy is made (dark mode switches)")
    for s in ("shrink", "audio", "clip"):
        clearlog(); dbg(s, 4); p0 = pid(); sh("cmd uimode night yes"); zz(2); sh("cmd uimode night no"); zz(14); say(s, "pid same", p0 == pid(), top()); shot(f"u_{s}"); crash(s); stop()
    say(sh("ls -l '/sdcard/Movies/Filmi Play' '/sdcard/Music/Filmi Play'"))
    say("== R2 recordings stay hidden, songs stay")
    for n in ("PTT-20240101-WA0001", "Voice 001", "Call recording Ravi_240101", "9876543210", "Recording 12"):
        sh(f"cp '/sdcard/Music/Godari gattu.mp3' '/sdcard/Music/{n}.mp3'")
    sh("mkdir -p '/sdcard/Music/Call Recordings'; cp '/sdcard/Music/1947.mp3' '/sdcard/Music/Call Recordings/Amma.mp3'")
    sh("content call --method scan_volume --uri content://media --arg external_primary", 90); zz(3)
    dbg("music", 7); say(texts(n=60)); shot("r_songs"); stop()
    say("== R3 pages in Hindi, Tamil, Telugu")
    for l in ("hi", "ta", "te"):
        stop(); sh(f"cmd locale set-app-locales {PKG} --locales {l}")
        for s in ("home", "me", "playback", "recap", "compare", "kids", "vmenu", "downloads", "allvideos"):
            dbg(s, 5); shot(f"{l}_{s}"); crash(f"{l} {s}")
        sh(f"am start -n {PKG}/{A}.DownloaderActivity --ei tab 2"); zz(5); shot(f"{l}_torrent")
    sh(f"cmd locale set-app-locales {PKG} --locales en"); stop()
    say("== R4 back from a folder keeps the place in the folder list and All videos")
    dbg("allvideos", 7)
    for _ in range(4): sh("input swipe 540 1800 540 700 300"); zz(.8)
    zz(1); a = rows(); rot(1); rot(0); b = rows(); say("turned", a, b, "SAME" if a == b else "MOVED"); shot("r4")
    crash("again7")

def again8():
    say("== N1 list place after a video"); 
    def down(n=4):
        for _ in range(n): sh("input swipe 540 1800 540 700 300"); zz(.8)
        zz(1)
    dbg("allvideos", 7); down(); a = rows(); shot("n1_before"); n = find("", None, "video_name"); n = n[len(n)//2]; tapxy(*n.xy, 6); say("open", n["t"], top()); back(3); b = rows(); say("after back", a, b, "SAME but the watched one" if [x for x in a if x != n["t"]] == [x for x in b if x in a and x != n["t"]] else "MOVED"); shot("n1_after")
    down(); a = rows(); n = find("", None, "video_name"); n = n[len(n)//2]; y = n.xy[1]; hold(*n.xy); b = find(n["t"], None, "video_name"); say("hold", n["t"], "at", y, "then at", b and b[0].xy[1], a, rows()); shot("n2"); tap("Cancel", 2); c = find(n["t"], None, "video_name"); say("after Cancel at", c and c[0].xy[1], rows()); shot("n2_cancel")
    for _ in range(9): sh("input swipe 540 700 540 1900 200"); zz(.4)
    say("top", rows()); n = find("", None, "video_name"); hold(*n[1].xy); say("ticked at the top", rows()); back()
    say("== N4 turn the phone inside a folder"); dbg("folder:Show", 7); a = rows(); rot(1); shot("n4_land"); rot(0); say(a, rows(), texts(n=8)); back(2); say("back", texts(n=10)); stop()
    say("== M1 reopening the app, then a song"); launch(6); tap("Music", 3); tap("Call me maybe", 5, last=True); say("plays", top(), media()); back(3); say(top(), texts(n=14)); shot("m3b_page"); shade_stop(); say("stopped", media()); tap("Play", 4, quiet=True); say("Play on the disc", media()); shot("m3b_play"); stop()
    say("== R2 recordings stay hidden, songs stay")
    for n in ("PTT-20240101-WA0001", "Voice 001", "Call recording Ravi_240101", "9876543210", "Recording 12", "Record break"): subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", "media/songs/1947.mp3", "-map_metadata", "-1", "-c", "copy", f"media/{n}.mp3"]); adb("push", "-q", f"media/{n}.mp3", "/sdcard/Music/")
    sh("content call --method scan_volume --uri content://media --arg external_primary", 90); zz(3); say("titles", re.findall(r"title=([^\n]*)", sh("content query --uri content://media/external/audio/media --projection title")))
    dbg("music", 7); u = []
    for _ in range(3): u += [x["t"] for x in ui() if x["t"]]; sh("input swipe 540 1800 540 900 300"); zz(1)
    say("shown", [w for w in ("songs", "PTT", "Voice 001", "Call rec", "98765", "Recording 12", "Record break", "1947", "Call me maybe", "Voice of heart") if any(w in t for t in u)], [t for t in u if t.endswith(" songs")]); stop()
    say("== D2 take away a running stream download")
    send("https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8", 12); sh("input swipe 540 1800 540 700 300"); zz(1); tap("1080P", 1, quiet=True); sh("input swipe 540 1800 540 900 300"); zz(1); shot("s_ready"); tap(None, 5, id="dl_go")
    F = lambda: (sh("ls -l '/sdcard/Movies/Filmi Play' 2>/dev/null; ls -l " + D + "/cache | grep fetch_").strip().replace("\n", " | ")[-200:], "service", "FetchService" in sh(f"dumpsys activity services {PKG}"))
    say(texts(n=40)[-200:], F()); shot("s_running"); r = [x for x in ui() if "x36" in x["t"]]; say([(x["t"], x["b"]) for x in r])
    if r: hold(*r[-1].xy, 800); shot("s_menu"); say(texts(n=12)); tap("Remove", 3, quiet=True); shot("s_removed"); say("removed", texts(n=40)[-160:])
    for _ in range(5): zz(8); say(F())
    stop()
    say("== S Make smaller on a middle-sized video"); sh("rm -rf /sdcard/Movies/Bulk /sdcard/Movies/Show /sdcard/Movies/Bad '/sdcard/Movies/Goa trip.mp4'"); sh("content call --method scan_volume --uri content://media --arg external_primary", 90); zz(3)
    say(sh("ls -l /sdcard/Movies/Lonely")); dbg("shrink", 60); say(top()); shot("s_done"); say(sh("ls -l '/sdcard/Movies/Filmi Play'")); crash("again8")

def again9():
    say("== V9 skipping past the end"); play("Show S01E02", w=5)
    for _ in range(3): sh("input keyevent MEDIA_FAST_FORWARD"); zz(1)
    for _ in range(6): say(media()); zz(2)
    shot("v9"); sh("input keyevent MEDIA_PLAY"); zz(4); say("Play after the end", media()); stop()
    say("== D2 take away a slow stream download")
    os.makedirs("media/hls", exist_ok=True); subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", "media/films/Goa trip.mp4", "-c", "copy", "-hls_time", "4", "-hls_list_size", "0", "-hls_segment_filename", "media/hls/s%03d.ts", "media/hls/slow.m3u8"])
    class S(http.server.SimpleHTTPRequestHandler):
        def __init__(s, *a, **k): super().__init__(*a, directory="media/hls", **k)
        def log_message(s, *a): pass
        def copyfile(s, src, out):
            while True:
                b = src.read(65536)
                if not b: break
                out.write(b); time.sleep(.05)
    threading.Thread(target=http.server.ThreadingHTTPServer(("0.0.0.0", 8089), S).serve_forever, daemon=True).start()
    send("http://10.0.2.2:8089/slow.m3u8", 10); shot("s_ready"); tap(None, 6, id="dl_go")
    F = lambda: (sh("ls -l '/sdcard/Movies/Filmi Play' 2>/dev/null; ls -l " + D + "/cache | grep fetch_").strip().replace("\n", " | ")[-200:], "service", "FetchService" in sh(f"dumpsys activity services {PKG}"))
    say(texts(n=40)[-120:], F()); r = [x for x in ui() if "slow" in x["t"]]; say([(x["t"], x["b"]) for x in r])
    if r: hold(*r[-1].xy, 800); tap("Remove", 3, quiet=True); shot("s_removed"); say("removed", texts(n=40)[-100:])
    for _ in range(6): zz(8); say(F())
    say("the same link again"); send("http://10.0.2.2:8089/slow.m3u8", 10); tap(None, 6, id="dl_go"); say(texts(n=40)[-120:], F())
    for _ in range(9):
        zz(10); a = F(); say(a)
        if not a[2]: break
    stop()
    say("== S Make smaller on a middle-sized video"); sh("rm -rf /sdcard/Movies/Bulk /sdcard/Movies/Show /sdcard/Movies/Bad '/sdcard/Movies/Filmi Play' '/sdcard/Movies/Goa trip.mp4'"); sh("content call --method scan_volume --uri content://media --arg external_primary", 90); zz(3)
    say(sh("ls -l /sdcard/Movies/Lonely")); dbg("shrink", 60); say(top()); shot("s_done"); say(sh("ls -l '/sdcard/Movies/Filmi Play'")); crash("again9")

P = sys.argv[1]; SDK = setup(); web()
try: {"nav": nav, "video": video, "music": music, "export": export, "dl": dl, "torrent": torrent, "monkey": monkey, "old": lambda: old(SDK), "again1": again1, "again2": again2, "again3": again3, "again4": again4, "again5": again5, "again6": again6, "again7": again7, "again8": again8, "again9": again9}[P]()
except Exception: import traceback; traceback.print_exc(); shot("zz_error")
say("FINISHED"); crash("end"); print("\n".join(log(r"ANR in|Fatal signal|Process " + PKG + r".*has died", 8)))
for f in sorted(glob.glob("pop/*.png")):
    j = f[:-4] + ".jpg"; subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", f, "-vf", "scale=iw/3:-1", "-q:v", "6", j])
    if os.path.exists(j):
        print("IMG_BEGIN", os.path.basename(j)); b = base64.b64encode(open(j, "rb").read()).decode()
        for i in range(0, len(b), 3000): print("IMG|", b[i:i+3000])
        print("IMG_END", flush=True)
