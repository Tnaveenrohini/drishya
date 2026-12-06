"""Run in an Android 14 runner, with a QA-instrumented debug APK built by fixture.sh."""
from pathlib import Path
from io import BytesIO
import re, subprocess, time
from PIL import Image

pkg='com.flikk.player'
out=Path('qa-output'); out.mkdir(exist_ok=True)
def adb(*a):
    return subprocess.check_output(['adb',*a],timeout=25)
def log():
    return adb('logcat','-d','-s','NexPipQA:I','AndroidRuntime:E','*:S').decode()
def wait(pattern,timeout=35):
    for _ in range(timeout*2):
        r=re.search(pattern,log())
        if r: return r
        time.sleep(.5)
    raise AssertionError(f'missing {pattern}: {log()}')
def snap(name):
    b=adb('exec-out','screencap','-p')
    (out/(name+'.png')).write_bytes(b)
    return Image.open(BytesIO(b)).convert('RGB')

try:
    adb('install','-r','-g','app/build/outputs/apk/debug/app-debug.apk')
    adb('logcat','-c')
    adb('shell','wm','dismiss-keyguard')
    adb('shell','am','start','-W','-n',pkg+'/com.drishya.player.PlayerActivity','--ez','qa_pip_caption_fixture','true')
    wait('video-frame')
    wait('caption-cue')
    adb('shell','input','keyevent','KEYCODE_HOME')
    bounds=wait(r'pip=true cue=true actual=true bounds=(-?\d+),(-?\d+),(\d+),(\d+)')
    x,y,w,h=map(int,bounds.groups())
    assert w>40 and h>30,(w,h)
    image=snap('pip-caption-visible')
    # Solid blue video fixture cannot account for bright white/neutral caption pixels.
    # Limit to the bottom-center of the real player viewport, away from app chrome.
    region=image.crop((x+w//5, y+h*17//25, x+w*4//5, y+h*9//10))
    white=sum(min(r,g,b)>200 and max(r,g,b)-min(r,g,b)<30 for r,g,b in region.getdata())
    assert white>=8,f'Expected caption glyphs within PiP, found {white} white pixels'
    print('NEX_PIP_SUBTITLES_PASS real PiP with active subtitle cue and rendered caption pixels')
finally:
    (out/'pip-caption-log.txt').write_text(log())
