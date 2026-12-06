import re, subprocess, time
import xml.etree.ElementTree as ET
from pathlib import Path
def adb(*a): return subprocess.check_output(['adb',*a],text=True,timeout=30)
def state():
    adb('shell','uiautomator','dump','/sdcard/nex-seven-wifi.xml')
    try:
        s=adb('shell','cat','/sdcard/nex-seven-wifi.xml')
        Path('qa-output/wifi-last.xml').write_text(s)
        return list(ET.fromstring(s).iter('node'))
    except (subprocess.CalledProcessError,ET.ParseError): return []
def wait(fn):
    end=time.monotonic()+50
    while time.monotonic()<end:
        v=next((v for v in state() if fn(v)),None)
        if v is not None: return v
    raise AssertionError('No expected Wi-Fi sender control')
def tap(v):
    x,y,X,Y=map(int,re.findall(r'\d+',v.get('bounds')))
    adb('shell','input','tap',str((x+X)//2),str((y+Y)//2))
wait(lambda n:n.get('resource-id','').endswith(':id/video_name'))
opts=wait(lambda n:n.get('resource-id','').endswith(':id/item_more') or n.get('content-desc','').casefold()=='more options' and n.get('resource-id','').endswith(':id/item_more'))
tap(opts)
tap(wait(lambda n:n.get('text')=='Share over Wi-Fi'))
wait(lambda n:n.get('text')=='Share video over Wi-Fi')
wait(lambda n:'This direct transfer is not encrypted' in n.get('text',''))
wait(lambda n:n.get('text','').casefold()=='start sharing' and n.get('enabled')=='true')
print('NEX_WIFI_UI_PASS selected-video sender and explicit start disclosure visible',flush=True)
