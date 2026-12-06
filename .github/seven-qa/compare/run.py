"""Android 14 UI smoke for Compare, run from fixture directory with app at Home."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

def adb(*args):
    return subprocess.check_output(['adb', *args], text=True, timeout=30)

def nodes():
    try:
        adb('shell','rm','-f','/sdcard/nexcompare.xml')
        adb('shell','uiautomator','dump','/sdcard/nexcompare.xml')
        xml=adb('shell','cat','/sdcard/nexcompare.xml')
        Path('compare-ui.xml').write_text(xml)
        return list(ET.fromstring(xml).iter('node'))
    except (subprocess.CalledProcessError, ET.ParseError):
        return []

def find(key, value, timeout=28, enabled=None):
    until=time.monotonic()+timeout
    while time.monotonic()<until:
        result=next((n for n in nodes() if (value.fullmatch(n.get(key,'')) is not None if isinstance(value,re.Pattern) else n.get(key,'').casefold()==value.casefold())
                     and (enabled is None or n.get('enabled')==str(enabled).lower())), None)
        if result is not None:
            return result
    raise AssertionError(f'{key} {value!r} not found; inspect compare-ui.xml')

def tap(n, x_fraction=.5):
    x1,y1,x2,y2=map(int,re.findall(r'\d+',n.attrib['bounds']))
    adb('shell','input','tap',str(int(x1+(x2-x1)*x_fraction)),str((y1+y2)//2))

def pick(button, fixture):
    tap(find('text',button))
    try:
        tap(find('text',fixture,timeout=7))
        return
    except AssertionError:
        # DocumentsUI often starts in Recents and local media pushed by ADB
        # may appear in Downloads before populating the Video collection.
        tap(find('content-desc','Show roots'))
    tap(find('text','Downloads'))
    tap(find('text',fixture))

for name in ('NexCompare-Left.mp4','NexCompare-Right.mp4'):
    adb('push',name,f'/sdcard/Download/{name}')
    adb('shell','am','broadcast','-a','android.intent.action.MEDIA_SCANNER_SCAN_FILE',
        '-d',f'file:///sdcard/Download/{name}')
tap(find('resource-id','com.flikk.player:id/btn_menu'))
tap(find('text','Compare two videos'))
find('text','Play both',enabled=False)
pick('Choose left video','NexCompare-Left.mp4')
pick('Choose right video','NexCompare-Right.mp4')
find('text','Play both',enabled=True)
find('text','0:00 / 0:22')
tap(find('text','Audio: Left'))
tap(find('text','Audio: Right'))
find('text','Audio: Muted')
tap(find('content-desc','Seek both videos'), x_fraction=.42)
find('text',re.compile(r'0:(?:07|08|09|10|11) / 0:22'),timeout=12)
def check_log(marker, timeout=12):
    end=time.monotonic()+timeout
    while time.monotonic()<end:
        log=adb('logcat','-d','-s','NexCompareQA:I','*:S')
        if marker in log:
            return
        time.sleep(.25)
    raise AssertionError(f'Playback observation not found: {marker}')

play=find('text','Play both',enabled=True)
adb('logcat','-c')
tap(play)
check_log('BOTH_PLAYING',timeout=16)
# UiAutomator cannot reliably get an idle window while a shared timer updates.
# Click the same transport button to pause and check its real paused state.
tap(play)
check_log('USER_PAUSED')
find('text','Play both',enabled=True)
tap(play)
find('text','0:22 / 0:22',timeout=40)
find('text','Play both',enabled=True)
print('NEX_COMPARE_PASS picks, audio selection, stable shared seek, synchronized playback, pause and shortest duration',flush=True)
