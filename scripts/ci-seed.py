"""CI only: make a torrent of a Creative Commons film and seed it to the emulator (host 10.0.2.2)."""
import sys, time, os
import libtorrent as lt

path = sys.argv[1]            # file to share
mode = sys.argv[2]            # "make" writes magnet_local.txt + demo.torrent, "seed" seeds it
d = os.path.dirname(os.path.abspath(path))
if mode == "make":
    fs = lt.file_storage(); lt.add_files(fs, os.path.abspath(path))
    t = lt.create_torrent(fs); lt.set_piece_hashes(t, d)
    data = lt.bencode(t.generate()); open("demo.torrent", "wb").write(data)
    info = lt.torrent_info(data)
    open("magnet_local.txt", "w").write(lt.make_magnet_uri(info) + "&x.pe=10.0.2.2:6881")
    print(open("magnet_local.txt").read())
else:
    ses = lt.session({"listen_interfaces": "0.0.0.0:6881", "enable_dht": False, "enable_lsd": False,
                      "enable_upnp": False, "enable_natpmp": False, "upload_rate_limit": 700_000,
                      "allow_multiple_connections_per_ip": True})
    ses.add_torrent({"ti": lt.torrent_info("demo.torrent"), "save_path": d, "flags": lt.torrent_flags.seed_mode})
    while True:
        time.sleep(15)
        for h in ses.get_torrents():
            s = h.status(); print("SEED", s.num_peers, "peers", s.upload_rate, "B/s", flush=True)
