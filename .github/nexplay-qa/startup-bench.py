import pathlib
import re
import statistics
import subprocess
import time
import xml.etree.ElementTree as ET

pkg = 'com.flikk.player'
out = pathlib.Path('qa-output')
launcher = pkg + '/com.drishya.player.SplashActivity'


def adb(*args):
    return subprocess.check_output(['adb', *args], text=True, timeout=15)


def marker(name, timeout=16):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        log = adb('logcat', '-d', '-v', 'brief', '-s', 'NexBench:I', '*:S')
        found = re.search(r'\b' + name + r'=(\d+)', log)
        if found:
            return int(found.group(1))
        time.sleep(.1)
    raise RuntimeError(f'No {name} marker: {log}')


def measure():
    adb('shell', 'am', 'force-stop', pkg)
    adb('logcat', '-c')
    adb('shell', 'am', 'start', '-n', launcher)
    opened = marker('OPEN')
    library = marker('LIBRARY')
    return opened, library


def play():
    # The accelerated launch can make the MediaStore callback beat window focus.
    # Wait for the current display hierarchy, not coordinates from the preflight.
    for attempt in range(3):
        adb('shell', 'uiautomator', 'dump', '/sdcard/nexbench-live.xml')
        xml = adb('shell', 'cat', '/sdcard/nexbench-live.xml')
        (out / 'last-clickable.xml').write_text(xml)
        root = ET.fromstring(xml)
        match = next((n for n in root.iter('node')
                      if n.get('resource-id') == pkg + ':id/video_name'
                      and n.get('text') == 'NexPlayBench1080.mp4'), None)
        if match is not None:
            bounds = re.findall(r'\d+', match.get('bounds'))
            x1, y1, x2, y2 = map(int, bounds)
            adb('shell', 'input', 'tap', str((x1+x2)//2), str((y1+y2)//2))
            return marker('FIRST_FRAME')
        time.sleep(.25)
    raise RuntimeError('The test video never became visible and tappable')


adb('shell', 'input', 'keyevent', 'KEYCODE_WAKEUP')
adb('shell', 'wm', 'dismiss-keyguard')
for key in ('window_animation_scale','transition_animation_scale','animator_duration_scale'):
    adb('shell', 'settings', 'put', 'global', key, '1')

results = {}
try:
    for name in ('before', 'after'):
        adb('install', '-r', '-g', str(out / (name + '.apk')))
        adb('shell', 'pm', 'grant', pkg, 'android.permission.READ_MEDIA_VIDEO')
        if name == 'before':
            adb('logcat', '-c')
            adb('shell', 'am', 'start', '-n', launcher, '--ez', 'nexbench_seed', 'true')
            marker('SEED', timeout=15)
            marker('LIBRARY')
        else:
            measure()
        adb('shell','uiautomator','dump','/sdcard/nexbench.xml')
        xml = adb('shell','cat','/sdcard/nexbench.xml')
        (out / (name + '.xml')).write_text(xml)
        button = next(n for n in ET.fromstring(xml).iter('node') if n.get('resource-id') == pkg+':id/video_name' and n.get('text') == 'NexPlayBench1080.mp4')
        samples = []
        for i in range(5):
            opened, library = measure()
            frame = play()
            assert opened < library < frame
            samples.append((library-opened, frame-opened, frame-library))
            print(f'{name} #{i+1}: app-to-library={library-opened}ms app-to-first-frame={frame-opened}ms library-to-frame={frame-library}ms', flush=True)
        results[name] = [statistics.median(x) for x in zip(*samples)]
    old, new = results['before'], results['after']
    msg = f'Median of 5 cold process launches; library / first frame / library-to-frame ms\nBefore: {old}\nAfter: {new}\n'
    (out / 'medians.txt').write_text(msg)
    print(msg, flush=True)
    assert old[0] - new[0] >= 2500, msg
    assert old[1] - new[1] >= 2500, msg
finally:
    (out / 'activities.txt').write_text(adb('shell', 'dumpsys', 'activity', 'activities'))
    (out / 'last-logcat.txt').write_text(adb('logcat', '-d', '-v', 'brief', '-s', 'NexBench:I', 'AndroidRuntime:E', '*:S'))
