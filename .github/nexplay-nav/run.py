from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

out=Path('qa-output'); out.mkdir(exist_ok=True)
pkg='com.flikk.player'
launcher=pkg+'/com.drishya.player.SplashActivity'
labels=('Videos','Music','Network','Me')

def adb(*args):
    return subprocess.check_output(['adb',*args],text=True,timeout=25)

def bounds(node):
    return tuple(map(int,re.findall(r'\d+', node.get('bounds'))))

def screen():
    adb('shell','rm','-f','/sdcard/nexnav.xml')
    dump=adb('shell','uiautomator','dump','/sdcard/nexnav.xml')
    try:
        xml=adb('shell','cat','/sdcard/nexnav.xml')
        nodes=list(ET.fromstring(xml).iter('node'))
    except (subprocess.CalledProcessError, ET.ParseError):
        print('UI not ready, retrying',dump.strip(),flush=True)
        return []
    (out/'last-screen.xml').write_text(xml)
    return nodes

def get_state(selected,title):
    deadline=time.monotonic()+65
    while time.monotonic()<deadline:
        n=screen()
        entries=[next((v for v in n if v.get('content-desc')==k and v.get('clickable')=='true'),None) for k in labels]
        heading=next((v for v in n if v.get('resource-id')==pkg+':id/big_title'),None)
        if all(e is not None for e in entries) and heading is not None and heading.get('text')==title and [k for k,e in zip(labels, entries) if e.get('selected')=='true']==[selected]:
            b=[bounds(e) for e in entries]
            assert all(bb[2]-bb[0]>=96 and bb[3]-bb[1]>=96 for bb in b), b
            assert all(b[i][2]<=b[i+1][0] for i in range(3)), b
            assert len({(bb[1],bb[3]) for bb in b})==1,b
            assert min(bb[0] for bb in b)>20 and max(bb[2] for bb in b)<700,b
            assert max(bb[3] for bb in b)<1600,b
            return dict(zip(labels, entries))
        time.sleep(.35)
    snap('00-failed-state')
    print(adb('shell','dumpsys','activity','activities')[-7000:],flush=True)
    raise AssertionError(f'Expected {selected} selected and title {title}; prior hierarchy saved')

def tap(node):
    x1,y1,x2,y2=bounds(node)
    adb('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2))

def snap(name):
    (out/(name+'.png')).write_bytes(subprocess.check_output(['adb','exec-out','screencap','-p'],timeout=20))

try:
    adb('shell','input','keyevent','KEYCODE_WAKEUP')
    adb('shell','wm','dismiss-keyguard')
    adb('shell','wm','size','720x1600')
    adb('shell','wm','density','320')
    adb('shell','cmd','uimode','night','no')
    adb('install','-r','-g','app/build/outputs/apk/debug/app-debug.apk')
    adb('shell','pm','grant',pkg,'android.permission.READ_MEDIA_VIDEO')
    adb('shell','pm','grant',pkg,'android.permission.READ_MEDIA_AUDIO')
    adb('shell','am','start','-W','-n',launcher,'--ez','nav_qa_seed','true')
    state=get_state('Videos','NexPlay')
    snap('01-light-home')
    for label,title in [('Music','Music'),('Network','Network'),('Me','Me'),('Videos','NexPlay')]:
        tap(state[label])
        state=get_state(label,title)
    adb('shell','cmd','uimode','night','yes')
    adb('shell','am','force-stop',pkg)
    adb('shell','am','start','-W','-n',launcher)
    get_state('Videos','NexPlay')
    snap('02-dark-home')
    print('NEX_NAV_PASS four tab transitions, selected states, 48dp targets and 360dp light/dark layouts',flush=True)
finally:
    (out/'logs.txt').write_text(adb('logcat','-d','-v','brief','-s','AndroidRuntime:E','*:S'))
