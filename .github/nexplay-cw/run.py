import pathlib
import re
import subprocess
import time
import xml.etree.ElementTree as ET

pkg = 'com.flikk.player'
launcher = pkg + '/com.drishya.player.SplashActivity'
out = pathlib.Path('qa-output')
out.mkdir(exist_ok=True)

def adb(*args):
    return subprocess.check_output(['adb', *args], text=True, timeout=25)

def logs():
    return adb('logcat','-d','-v','brief','-s','NexBench:I','AndroidRuntime:E','*:S')

def marker(label, timeout=40):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        entries = re.findall(r'\b' + label + r'=(\d+)', logs())
        if entries:
            return int(entries[-1])
        time.sleep(.4)
    raise AssertionError(f'No {label} marker')

def screen():
    adb('shell','uiautomator','dump','/sdcard/nexcontinue.xml')
    xml = adb('shell','cat','/sdcard/nexcontinue.xml')
    (out / 'last-screen.xml').write_text(xml)
    return list(ET.fromstring(xml).iter('node'))

def node(nodes, name, text=None):
    return next((n for n in nodes if n.get('resource-id') == f'{pkg}:id/{name}' and
                 (text is None or text == n.get('text'))), None)

def tap(n):
    assert n is not None
    x1,y1,x2,y2 = map(int,re.findall(r'\d+',n.get('bounds')))
    adb('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2))

try:
    adb('shell','input','keyevent','KEYCODE_WAKEUP')
    adb('shell','wm','dismiss-keyguard')
    adb('install','-r','-g','app/build/outputs/apk/debug/app-debug.apk')
    adb('logcat','-c')
    adb('shell','am','start','-n',launcher,'--ez','nexbench_seed','true')
    marker('SEED')
    marker('LIBRARY')
    home = screen()
    assert node(home,'cw_card') is None, 'New video must not be suggested as unfinished'
    tap(node(home,'video_name','NexPlayContinueFixture.mp4'))
    marker('FIRST_FRAME')
    assert marker('SEEK') == 0
    time.sleep(8)
    # Wake playback controls; activity back arrow exits instead of minimizing.
    bounds = adb('shell','wm','size')
    w,h = map(int,re.findall(r'(\d+)x(\d+)',bounds)[-1])
    # The fixture is landscape; display centre also works if playback stays portrait.
    xml = screen()
    player = node(xml,'player_view')
    if player is not None:
        tap(player)
    else:
        adb('shell','input','tap',str(min(w,h)//2),str(min(w,h)//2))
    controls = screen()
    back = node(controls,'btn_back')
    if back is None:
        player = node(controls,'player_view')
        if player is not None:
            tap(player)
        else:
            adb('shell','input','tap',str(min(w,h)//2),str(min(w,h)//2))
        back = node(screen(),'btn_back')
    tap(back)
    time.sleep(1)
    adb('shell','am','force-stop',pkg)
    adb('logcat','-c')
    adb('shell','am','start','-n',launcher)
    marker('LIBRARY')
    home = screen()
    assert node(home,'cw_title','NexPlayContinueFixture.mp4') is not None, 'Saved video missing on cold Home'
    assert node(home,'mini_bar') is None, 'Duplicate resume bar remained on Home'
    assert node(home,'cw_sub').get('text').endswith('left')
    (out / 'home.xml').write_bytes((out / 'last-screen.xml').read_bytes())
    (out / 'home.png').write_bytes(subprocess.check_output(['adb','exec-out','screencap','-p'],timeout=15))
    tap(node(home,'cw_card'))
    marker('FIRST_FRAME')
    pos = marker('SEEK')
    assert 5_000 < pos < 23_000, f'Unexpected resume position {pos}'
    marker('ENDED')
    controls = screen()
    back = node(controls,'btn_back')
    if back is None:
        player = node(controls,'player_view')
        if player is not None:
            tap(player)
        else:
            adb('shell','input','tap',str(min(w,h)//2),str(min(w,h)//2))
        back = node(screen(),'btn_back')
    tap(back)
    time.sleep(1)
    home = screen()
    assert node(home,'video_name','NexPlayContinueFixture.mp4') is not None, 'Not back on Home'
    assert node(home,'cw_card') is None, 'Finished video must disappear'
    print(f'NEX_CONTINUE_PASS initial empty; cold Home resume at {pos}ms; finished clears card',flush=True)
finally:
    (out / 'logcat.txt').write_text(logs())
