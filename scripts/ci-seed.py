"""CI only: make a torrent of our own sample video and seed it to the emulator (host 10.0.2.2)."""
import sys, time, os
import libtorrent as lt

path = sys.argv[1]            # file to share
mode = sys.argv[2]            # "make" writes magnet_local.txt + demo.torrent, "seed" seeds it
d = os.path.dirname(os.path.abspath(path))
if mode == "make":
    fs = lt.file_storage(); lt.add_files(fs, os.path.abspath(path))
    t = lt.create_torrent(fs, 0, lt.create_torrent.v1_only); lt.set_piece_hashes(t, d); t.add_tracker("http://10.0.2.2:6969/announce")
    data = lt.bencode(t.generate()); open("demo.torrent", "wb").write(data)
    info = lt.torrent_info(data)
    open("magnet_local.txt", "w").write(lt.make_magnet_uri(info) + "&tr=http://10.0.2.2:6969/announce&x.pe=10.0.2.2:6881")
    print(open("magnet_local.txt").read())
else:
    # tiny tracker: always answers with the seeder as seen from the emulator (10.0.2.2:6881)
    import threading, http.server, struct
    class T(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            print("ANNOUNCE", self.path[:80], flush=True)
            peers = bytes([10, 0, 2, 2]) + struct.pack(">H", 6881)
            body = b"d8:intervali20e5:peers6:" + peers + b"e"
            self.send_response(200); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
        def log_message(self, *a): pass
    threading.Thread(target=http.server.ThreadingHTTPServer(("0.0.0.0", 6969), T).serve_forever, daemon=True).start()
    ses = lt.session({"listen_interfaces": "0.0.0.0:6881", "enable_dht": False, "enable_lsd": False,
                      "enable_upnp": False, "enable_natpmp": False, "upload_rate_limit": 450_000,
                      "allow_multiple_connections_per_ip": True})
    ses.add_torrent({"ti": lt.torrent_info("demo.torrent"), "save_path": d, "flags": lt.torrent_flags.seed_mode})
    while True:
        time.sleep(15)
        for h in ses.get_torrents():
            s = h.status(); print("SEED", s.num_peers, "peers", s.upload_rate, "B/s", flush=True)
