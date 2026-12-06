from pathlib import Path
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit
from hashlib import sha1
import re
import subprocess
import tempfile
from threading import Thread

def benc(x):
    if isinstance(x, bytes):
        return str(len(x)).encode() + b':' + x
    if isinstance(x, int):
        return f'i{x}e'.encode()
    return b'd' + b''.join(benc(k) + benc(x[k]) for k in sorted(x)) + b'e'

with tempfile.TemporaryDirectory() as tmp:
    td = Path(tmp)
    subprocess.run(['ffmpeg', '-loglevel', 'error', '-f', 'lavfi', '-i',
                    'color=c=purple:s=96x96:d=2:r=25', '-c:v', 'libx264',
                    '-pix_fmt', 'yuv420p', '-f', 'hls', '-hls_time', '1',
                    '-hls_playlist_type', 'vod', 'fixture.m3u8'], cwd=td, check=True)
    # Peerless, private torrent served entirely by the test's controlled web seed.
    payload = bytes(range(256)) * 128
    direct_hits, torrent_hits = [], []
    info = {b'name': b'nex-fixture.bin', b'length': len(payload),
            b'piece length': 16384, b'pieces': sha1(payload[:16384]).digest() * 2,
            b'private': 1}
    metainfo = benc({b'info': info, b'url-list': b'http://10.0.2.2:18765/nex-fixture.bin'})

    class Server(BaseHTTPRequestHandler):
        def do_GET(self):
            path = urlsplit(self.path).path
            if path == '/direct.mp4':
                direct_hits.append(path)
                body, kind = payload, 'video/mp4'
            elif path == '/nex-fixture.bin':
                if 'Range' in self.headers:
                    torrent_hits.append(path)
                body, kind = payload, 'application/octet-stream'
            elif path == '/hash':
                body, kind = sha1(benc(info)).hexdigest().encode(), 'text/plain'
            elif path == '/fixture.torrent':
                body, kind = metainfo, 'application/x-bittorrent'
            elif re.fullmatch(r'/fixture(?:.m3u8|\d+.ts)', path):
                body, kind = (td / path[1:]).read_bytes(), ('application/vnd.apple.mpegurl' if path.endswith('m3u8') else 'video/mp2t')
            else:
                self.send_error(404)
                return
            m = re.fullmatch(r'bytes=(\d+)-(\d*)', self.headers.get('Range',''))
            if m:
                start, end = int(m[1]), int(m[2]) if m[2] else len(body)-1
                self.send_response(206)
                self.send_header('Content-Range', f'bytes {start}-{end}/{len(body)}')
                body = body[start:end+1]
            else:
                self.send_response(200)
            self.send_header('Accept-Ranges','bytes')
            self.send_header('Content-Type', kind)
            self.send_header('Content-Length', str(len(body)))
            self.end_headers()
            self.wfile.write(body)

    server = ThreadingHTTPServer(('0.0.0.0', 18765), Server)
    Thread(target=server.serve_forever, daemon=True).start()
    subprocess.run(['adb','install','-g','app/build/outputs/apk/debug/app-debug.apk'], check=True)
    subprocess.run(['adb','install','-t','app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk'], check=True)
    transfer_counts = None
    for phase in ('add','restore','removed'):
        out = subprocess.check_output(['adb','shell','am','instrument','-w','-e','phase',phase,
                              'com.flikk.player.test/com.drishya.player.DownloadChecks'], text=True, timeout=170)
        print(out, flush=True)
        if 'NEX_QA_PASS '+phase not in out:
            subprocess.run(['adb','logcat','-d','-t','450'], check=False)
            raise SystemExit(1)
        subprocess.run(['adb','shell','am','force-stop','com.flikk.player'], check=True)
        if phase == 'add':
            transfer_counts = (len(direct_hits), len(torrent_hits))
            assert transfer_counts[0] == 1, transfer_counts
        else:
            assert transfer_counts == (len(direct_hits), len(torrent_hits)), 'Unexpected payload re-download'
