import os
from pathlib import Path
import subprocess, tempfile, sys
root=Path(__file__).resolve().parents[2]/'app'/'src'/'main'/'assets'/'signal'
html=(root/'dashboard.html').read_text()
parts=['Video','Music','Downloads']
svgs=''.join((root/f'05-Signal-Grid-{n}.svg').read_text().replace('<svg ',f'<svg id="{n.lower()}" hidden="hidden" ',1) for n in parts)
journey="""
<script>
const check=(ok,label)=>{if(!ok)throw new Error(label)};
const mini={title:'Current song',artist:'Local artist',playing:true};
const w=(mode,fields,progress=0,playing=false,extra={})=>renderSignal({mode,fields,progress,playing,mini,...extra});
const only=(id)=>[...document.querySelectorAll('main > svg')].filter(x=>!x.hasAttribute('hidden')).map(x=>x.id).join()==id;
const contains=(id,s)=>document.getElementById(id).textContent.includes(s);
try {
  w('video',{4:'Local <video>',5:'0:10',6:'1:30',13:'Next locally'},.5,false,{hasVideo:true});
  check(only('video'),'one active screen, video');
  check(document.querySelector('#video a[aria-label="Resume featured video"]')!==null,'native resume action');
  check(contains('video','Current song'),'mini-player on video');
  check(contains('video','Local <video>'),'file labels are text, not markup');
  check(document.querySelector('#video [data-progress] rect:nth-child(2)').getAttribute('width')==175,'live seek meter');
  check(document.querySelector('#video a[aria-label="Video tracks"]').getAttributeNS(X,'href')==='signal://ui/tracks','track shortcut');
  w('music',{3:'Local audio',4:'0:08 / 2:10'},0,true);
  check(only('music'),'one active screen, music');
  check(document.querySelector('#music [data-play-state]').getAttribute('stroke-width')==='4','music pause state');
  w('music',{3:'Local audio'},0,false);
  check(document.querySelector('#music [data-play-state]').getAttribute('stroke-width')==='0','music play state');
  w('downloads',{6:'0.13',8:'0.08'},.5,false,{active:[{name:'Current transfer',pct:50,speed:'130 KB/s',eta:'1:10',action:'Pause'}],completed:{name:'Finished file',playable:true,seeding:true}});
  check(only('downloads'),'one active screen, downloads');
  check(contains('downloads','Current transfer')&&contains('downloads','Finished file'),'transfer labels');
  check(contains('downloads','130 KB/s')&&contains('downloads','ETA 1:10'),'measured speed and ETA');
  check(contains('downloads','Seeding')&&document.querySelector('#downloads a[aria-label="Play completed file"]'),'play plus separate seeding badge');
  check(contains('downloads','Current song')&&document.querySelector('#downloads a[aria-label="Open music queue"]'),'mini-player persists with queue shortcut');
  w('downloads',{},0,false,{active:[{name:'Paused job',pct:32,action:'Resume',speed:'—',eta:'—'}],completed:{name:'Document',playable:false,seeding:false},mini:null});
  check(document.querySelector('#downloads a[aria-label="Resume transfer 1"]')&&document.querySelector('#downloads a[aria-label="Open completed file"]'),'resume and non-media open');
  check(!document.querySelector('#downloads [data-mini-player]'),'mini-player hidden with no current song');
  check(document.querySelector('#downloads a[aria-label="Add torrent"]').getAttributeNS(X,'href')==='signal://ui/torrent','torrent action');
  check(document.querySelector('#downloads a[aria-label="Add social link"]').getAttributeNS(X,'href')==='signal://ui/social','social action');
  document.body.setAttribute('data-check','PASS');
} catch(e){ document.body.setAttribute('data-check', e.toString()); }
</script>
"""
with tempfile.TemporaryDirectory() as tmp:
 d=Path(tmp);f=d/'verify.html';f.write_text(html.replace('@@SCREENS@@',svgs)+journey)
 proc=subprocess.run([os.environ.get('CHROMIUM','chromium'),'--headless','--no-sandbox','--disable-gpu','--no-first-run',f'--user-data-dir={d}/profile','--dump-dom',f.as_uri()],capture_output=True,text=True,timeout=30)
 if 'data-check="PASS"' not in proc.stdout:
  import re
  print(re.findall(r'<body[^>]*>',proc.stdout),proc.stderr[-2000:]);sys.exit(1)
 print('Signal Grid DOM smoke test passed: video, music, downloads, live fields, navigation actions.')
