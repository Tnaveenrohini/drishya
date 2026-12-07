from pathlib import Path
import re,subprocess,time
from xml.etree import ElementTree as ET
out=Path('qa-output');out.mkdir(exist_ok=True)
pkg='com.flikk.player'
launcher=pkg+'/com.drishya.player.SplashActivity'
def adb(*a):return subprocess.check_output(['adb',*a],text=True,timeout=35)
def state():
    adb('shell','rm','-f','/sdcard/nex-dock.xml')
    adb('shell','uiautomator','dump','/sdcard/nex-dock.xml')
    try:
        s=adb('shell','cat','/sdcard/nex-dock.xml')
        out.joinpath('last.xml').write_text(s)
        return list(ET.fromstring(s).iter('node'))
    except (subprocess.CalledProcessError,ET.ParseError):return []
def expect(fn):
    end=time.monotonic()+52
    while time.monotonic()<end:
        a=fn(state())
        if isinstance(a,ET.Element) or a:return a
    raise AssertionError('Expected navigation state missing; inspect last.xml')
def node(n,attr,s): return next((v for v in n if v.get(attr,'').casefold()==s.casefold()),None)
def bound(v):return tuple(map(int,re.findall(r'\d+',v.get('bounds'))))
def tap(v):
    a,b,c,d=bound(v);adb('shell','input','tap',str((a+c)//2),str((b+d)//2))
def shot(n):out.joinpath(n+'.png').write_bytes(subprocess.check_output(['adb','exec-out','screencap','-p'],timeout=25))
def launch():
    adb('shell','am','force-stop',pkg)
    adb('shell','am','start','-W','-n',launcher)
def logs():return adb('logcat','-d','-s','NexDockQA:I','AndroidRuntime:E','*:S')
def chosen(label):
    return expect(lambda n:next((v for v in n if v.get('content-desc')==label and v.get('selected')=='true'),None))
try:
    adb('shell','input','keyevent','KEYCODE_WAKEUP')
    adb('shell','wm','dismiss-keyguard')
    adb('shell','wm','size','640x1600')
    adb('shell','wm','density','320')
    adb('shell','cmd','uimode','night','no')
    adb('shell','settings','put','system','font_scale','1.30')
    adb('shell','settings','put','global','animator_duration_scale','5')
    adb('install','-r','-g','app/build/outputs/apk/debug/app-debug.apk')
    adb('shell','pm','grant',pkg,'android.permission.READ_MEDIA_VIDEO')
    adb('shell','pm','grant',pkg,'android.permission.READ_MEDIA_AUDIO')
    launch()
    before=bound(chosen('Videos'))
    adb('logcat','-c')
    tap(expect(lambda n:node(n,'content-desc','Music')))
    chosen('Music')
    tap(expect(lambda n:node(n,'content-desc','Me')))
    me=chosen('Me')
    assert bound(me)[1:4:2] == before[1:4:2]
    end=time.monotonic()+4
    while 'MID_GLIDE' not in logs() and time.monotonic()<end: time.sleep(.3)
    assert 'MID_GLIDE' in logs(),logs()
    # All four adjacent controls must have even, usable targets at 320dp.
    screen=state()
    cells=[bound(node(screen,'content-desc',k)) for k in ['Videos','Music','Network','Me']]
    widths=[c-a for a,_,c,_ in cells]
    assert min(widths) >= 96 and max(widths)-min(widths) <= 2,cells
    assert all(left[2] < right[0] for left,right in zip(cells,cells[1:])),cells
    shortcuts=[node(screen,'content-desc',k) for k in ['Recent','Downloads','Private folder','Playlists']]
    assert all(v is not None for v in shortcuts)
    a,b,c,d=[bound(v) for v in shortcuts]
    assert a[1] == b[1] and c[1] == d[1] and a[3] < c[1],(a,b,c,d)
    assert a[0] == c[0] and b[0] == d[0] and a[2]-a[0] >= 240,(a,b,c,d)
    assert all("WRAP_SHORTCUT " + name not in logs() for name in ['Recent','Downloads','Private folder','Playlists']),logs()
    assert all("SINGLE_SHORTCUT " + name in logs() for name in ['Recent','Downloads','Private folder','Playlists']),logs()
    heading=node(screen,'text','Navigation button colour')
    secondary=node(screen,'text','Match app theme')
    assert heading is not None and secondary is not None
    assert bound(heading)[0]==bound(secondary)[0] and bound(heading)[3] <= bound(secondary)[1]
    shot('nexplay-me-320dp')
    tap(heading)
    choices=expect(lambda n:n if node(n,'text','Mint Green') is not None else None)
    for label in ['Match app theme','Royal Violet','Ocean Blue','Mint Green','Rose Pink','Amber Gold']:
        assert node(choices,'text',label) is not None,label
    shot('nexplay-colours')
    tap(node(choices,'text','Mint Green'))
    expect(lambda n:node(n,'text','Mint Green'))
    assert 'COLOR=mint:ff006350' in logs(),logs()
    tap(expect(lambda n:node(n,'content-desc','Network')))
    chosen('Network')
    expect(lambda n:node(n,'text','Network'))
    tap(expect(lambda n:node(n,'content-desc','Videos')))
    chosen('Videos')
    shot('nexplay-mint')
    adb('shell','cmd','uimode','night','yes')
    adb('shell','settings','put','global','animator_duration_scale','0')
    launch()
    chosen('Videos')
    adb('logcat','-c')
    tap(expect(lambda n:node(n,'content-desc','Music')))
    chosen('Music')
    log=logs()
    assert 'COLOR=mint:ff80e9c9' in log,log
    assert 'ANIM_START' not in log and 'MID_GLIDE' not in log,log
    print('NEX_UI_POLISH_PASS 320dp at 130% font: aligned four targets, full settings labels, stacked colour value, routing',flush=True)
    print('NEX_DOCK_COLOR_PASS animated capsule, manual accent, light/dark restart persistence and disabled motion',flush=True)
finally:
    out.joinpath('dock-log.txt').write_text(logs())
    shot('last')
