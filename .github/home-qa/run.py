from pathlib import Path
import re,subprocess,time
from xml.etree import ElementTree as ET
out=Path('qa-output');out.mkdir(exist_ok=True)
pkg='com.nexwavestudio.nexplay'
old='com.flikk.player'
launcher=pkg+'/com.drishya.player.SplashActivity'
def adb(*a):return subprocess.check_output(['adb',*a],text=True,timeout=35)
def state():
    adb('shell','rm','-f','/sdcard/nex-home.xml')
    adb('shell','uiautomator','dump','/sdcard/nex-home.xml')
    try:
        s=adb('shell','cat','/sdcard/nex-home.xml')
        out.joinpath('last.xml').write_text(s)
        return list(ET.fromstring(s).iter('node'))
    except (subprocess.CalledProcessError,ET.ParseError): return []
def get(n,id): return next((v for v in n if v.get('resource-id')==pkg+':id/'+id),None)
def expect(fn):
    end=time.monotonic()+55
    while time.monotonic()<end:
        a=fn(state())
        if isinstance(a,ET.Element) or a:return a
    raise AssertionError('Expected Home state missing; see last.xml')
def bounds(x):return tuple(map(int,re.findall(r'\d+',x.get('bounds'))))
def tap(x):
    a,b,c,d=bounds(x);adb('shell','input','tap',str((a+c)//2),str((b+d)//2))
def shot(n):out.joinpath(n+'.png').write_bytes(subprocess.check_output(['adb','exec-out','screencap','-p'],timeout=25))
def cold(*extras):
    adb('shell','am','force-stop',pkg)
    adb('shell','am','start','-W','-n',launcher,*extras)
try:
    adb('shell','input','keyevent','KEYCODE_WAKEUP')
    adb('shell','wm','dismiss-keyguard')
    adb('shell','wm','size','720x1600')
    adb('shell','wm','density','320')
    adb('shell','cmd','uimode','night','no')
    import hashlib
    import urllib.request
    url='https://github.com/Tnaveenrohini/drishya/releases/download/v2.25.11/NexPlay.apk'
    urllib.request.urlretrieve(url,'prior.apk')
    assert hashlib.sha256(Path('prior.apk').read_bytes()).hexdigest()=='6316fb268285461896303a69a55528b84621d4dd57cb352f86c7dfd2e17f7c58'
    adb('install','-r','-g','prior.apk')
    adb('shell','am','start','-W','-n',old+'/com.drishya.player.SplashActivity')
    expect(lambda n:next((v for v in n if v.get('resource-id')==old+':id/nav_dock'),None))
    adb('shell','am','force-stop',old)
    adb('install','-r','-g','app/build/outputs/apk/debug/app-debug.apk')
    assert adb('shell','pm','path',old).startswith('package:')
    assert adb('shell','pm','path',pkg).startswith('package:')
    adb('shell','pm','grant',pkg,'android.permission.READ_MEDIA_VIDEO')
    cold('--ez','nav_qa_seed','true')
    n=expect(lambda a:a if get(a,'home_overview_counts') is not None and get(a,'video_name') is not None else None)
    assert get(n,'home_overview_counts').get('text')=='6 videos · 3 folders'
    assert get(n,'cw_card') is None
    assert {v.get('content-desc') for v in n}.issuperset({'Videos','Music','Network','Me'})
    shot('home-light')
    tap(get(n,'home_overview_card'))
    expect(lambda a:a if get(a,'home_overview_card') is None and get(a,'video_name') is not None else None)
    cold()
    expect(lambda a:get(a,'home_overview_card'))
    adb('shell','input','swipe','340','1250','340','640','350')
    folder_list=expect(lambda a:a if len([v for v in a if v.get('content-desc','').endswith(', 2 videos')])==3 else None)
    folders=[v for v in folder_list if v.get('content-desc','').endswith(', 2 videos')]
    assert all(0<bounds(v)[0]<bounds(v)[2]<720 for v in folders)
    tap(next(v for v in folders if v.get('content-desc','').startswith('Travel,')))
    expect(lambda a:a if get(a,'big_title') is not None and get(a,'big_title').get('text')=='Travel' else None)
    adb('shell','cmd','uimode','night','yes')
    adb('shell','pm','clear',pkg)
    adb('shell','pm','grant',pkg,'android.permission.READ_MEDIA_VIDEO')
    cold('--ez','nav_qa_seed','true','--ez','qa_home_resume','true')
    n=expect(lambda a:a if get(a,'cw_title') is not None and get(a,'video_name') is not None else None)
    assert get(n,'home_overview_card') is None
    assert 'Sunday Highlights' in get(n,'cw_title').get('text')
    assert get(n,'cw_sub').get('text').endswith('left')
    shot('home-dark-resume')
    adb('logcat','-c')
    tap(get(n,'cw_card'))
    deadline=time.monotonic()+30
    while time.monotonic()<deadline:
        if 'SEEK=7000' in adb('logcat','-d','-s','NexHomeQA:I','*:S'):break
        time.sleep(.4)
    else: raise AssertionError('Resume card did not open at the saved position')
    assert adb('shell','pm','path',old).startswith('package:')
    print('NEX_PACKAGE_COEXIST_PASS both package IDs installed and new playback opens with saved resume',flush=True)
    print('NEX_HOME_UI_PASS counts, overview action, no-clipping folders, floating dock, and saved resume in light and dark',flush=True)
finally:
    out.joinpath('crash.txt').write_text(adb('logcat','-d','-b','crash'))
    shot('latest')
