"""Smoke-test the Home and All videos filters in an English Android 14 emulator."""
import re
import subprocess
import sys
import time
from xml.etree import ElementTree as ET

pkg = "com.flikk.player"
apk = sys.argv[1] if len(sys.argv) > 1 else "app/build/outputs/apk/debug/app-debug.apk"

def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=35)

def screen():
    adb("shell", "rm", "-f", "/sdcard/nex-smart-search.xml")
    adb("shell", "uiautomator", "dump", "/sdcard/nex-smart-search.xml")
    try:
        xml = adb("shell", "cat", "/sdcard/nex-smart-search.xml")
        return list(ET.fromstring(xml).iter("node"))
    except (subprocess.CalledProcessError, ET.ParseError):
        return []

def wait_for(predicate):
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        nodes = screen()
        result = predicate(nodes)
        if isinstance(result, ET.Element) or result:
            return result
    from pathlib import Path
    Path("qa-output/search-last.xml").write_text(adb("shell", "cat", "/sdcard/nex-smart-search.xml"))
    raise AssertionError("Expected Smart Search result did not become visible")

def tap(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds", "")))
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))

def button(nodes, name, selected=None):
    return next((n for n in nodes
                 if n.get("text", "").casefold() == name.casefold()
                 and n.get("clickable") == "true"
                 and (selected is None or n.get("selected") == str(selected).lower())), None)

def video_names(nodes):
    return {n.get("text") for n in nodes if n.get("resource-id") == pkg + ":id/video_name"}

adb("install", "-r", "-g", apk)
adb("shell", "pm", "grant", pkg, "android.permission.READ_MEDIA_VIDEO")
adb("shell", "am", "start", "-W", "-n", pkg + "/com.drishya.player.SplashActivity",
    "--ez", "nex_smart_search_seed", "true")
tap(wait_for(lambda n: button(n, "1080p")))
tap(wait_for(lambda n: button(n, "Unwatched")))
home = wait_for(lambda n: n if (button(n, "1080p", True) is not None) and (button(n, "Unwatched", True) is not None)
                and "Ridge New.mp4" in video_names(n) else None)
assert "Ridge Watched.mp4" not in video_names(home)
assert "Ridge FourK.mp4" not in video_names(home)
tap(button(home, "See all") or wait_for(lambda n: button(n, "See all")))
library = wait_for(lambda n: n if (button(n, "1080p", True) is not None) and (button(n, "Unwatched", True) is not None)
                   and "Ridge New.mp4" in video_names(n) else None)
assert "Ridge Watched.mp4" not in video_names(library)
assert "Ridge FourK.mp4" not in video_names(library)
tap(next(n for n in library if n.get("resource-id")==pkg+":id/search_box"))
adb("shell", "input", "text", "camera%sridge")
adb("shell", "input", "keyevent", "KEYCODE_BACK")
results = wait_for(lambda n: n if video_names(n) == {"Ridge New.mp4"} else None)
tap(button(results, "4K") or wait_for(lambda n: button(n, "4K")))
wait_for(lambda n: video_names(n) == {"Ridge FourK.mp4"} and (button(n, "Unwatched", True) is not None)
         and (button(n, "4K", True) is not None))
print("NEX_SMART_SEARCH_PASS Home See all preserved 1080p + Unwatched; title/folder terms and 4K switch passed.")
