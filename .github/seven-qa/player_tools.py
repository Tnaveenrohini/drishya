import re, subprocess, time
import xml.etree.ElementTree as ET
from pathlib import Path
pkg='com.flikk.player'
def adb(*a): return subprocess.check_output(['adb',*a],text=True,timeout=30)
def state():
    adb('shell','rm','-f','/sdcard/nex-seven-player.xml')
    adb('shell','uiautomator','dump','/sdcard/nex-seven-player.xml')
    try:
        s=adb('shell','cat','/sdcard/nex-seven-player.xml')
        Path('qa-output/player-last.xml').write_text(s)
        return list(ET.fromstring(s).iter('node'))
    except (subprocess.CalledProcessError,ET.ParseError): return []
def wait(fn):
    end=time.monotonic()+45
    while time.monotonic()<end:
        v=next((v for v in state() if fn(v)),None)
        if v is not None: return v
    raise AssertionError('No expected player tools control')
def tap(v):
    x,y,X,Y=map(int,re.findall(r'\d+',v.get('bounds')))
    adb('shell','input','tap',str((x+X)//2),str((y+Y)//2))
def launch(name):
    adb('shell','am','force-stop',pkg)
    adb('logcat','-c')
    adb('shell','am','start','-W','-n',pkg+'/com.drishya.player.PlayerActivity','--es','qa_seven_tool',name)
def seek():
    limit=time.monotonic()+14
    while time.monotonic()<limit:
        z=adb('logcat','-d','-s','NexSevenQA:I','*:S')
        m=re.search(r'SCENE_SEEK=(\d+)',z)
        if m: return int(m.group(1))
        time.sleep(.3)
    raise AssertionError('No scene seek action')
launch('scene')
tap(wait(lambda n:n.get('class')=='android.widget.EditText'))
adb('shell','input','text','moonlit')
adb('shell','input','keyevent','KEYCODE_BACK')
tap(wait(lambda n:'Moonlit ridge' in n.get('text','')))
assert seek()==7000
print('NEX_SCENE_SEARCH_PASS matched real subtitle line and sought to 7 seconds',flush=True)
launch('grid')
tile=wait(lambda n:n.get('content-desc','').startswith('Jump to 0:'))
tap(tile)
assert 0<=seek()<75000
print('NEX_SCENE_GRID_PASS sampled local video and sought from its grid',flush=True)
launch('doctor')
wait(lambda n:'Playback Doctor' in n.get('text',''))
m=wait(lambda n:re.search(r'Rendered frames: [1-9][0-9]*',n.get('text','')))
assert re.search(r'Dropped frames: [0-9]+',m.get('text',''))
wait(lambda n:'Decoder:' in n.get('text',''))
print('NEX_PLAYBACK_DOCTOR_PASS real decoder and nonzero rendered frames observed',flush=True)
