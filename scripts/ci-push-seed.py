"""CI only: torrents of our own sample videos. The host dials into the emulator, which cannot find us by itself."""
import glob, os, sys, time
import libtorrent as lt
os.makedirs("tor", exist_ok=True)
if sys.argv[1] == "make":
    for f in sorted(glob.glob("share/*")):
        fs = lt.file_storage(); lt.add_files(fs, os.path.abspath(f))
        t = lt.create_torrent(fs, 0, lt.create_torrent.v1_only); lt.set_piece_hashes(t, os.path.abspath("share"))
        data = lt.bencode(t.generate()); h = str(lt.torrent_info(data).info_hash())
        open(f"tor/{h}.torrent", "wb").write(data); open("tor/list.txt", "a").write(f"{h}|{os.path.basename(f)}\n")
else:
    ses = lt.session({"listen_interfaces": "0.0.0.0:6999", "enable_dht": False, "enable_lsd": False, "enable_upnp": False,
                      "enable_natpmp": False, "enable_outgoing_utp": False, "enable_incoming_utp": False, "upload_rate_limit": 320_000, "max_failcount": 1000, "min_reconnect_time": 1, "allow_multiple_connections_per_ip": True})
    ses.apply_settings({"alert_mask": lt.alert.category_t.peer_notification | lt.alert.category_t.error_notification})
    f = [x for x in glob.glob("share/*") if "Goa" in x][0]
    ti = [x for x in (lt.torrent_info(p) for p in glob.glob("tor/*.torrent")) if "Goa" in x.name()][0]
    h = ses.add_torrent({"ti": ti, "save_path": os.path.abspath("share"), "flags": lt.torrent_flags.seed_mode})
    h.set_upload_limit(350_000)
    while True:
        if h.status().num_peers == 0:
            for port in map(int, sys.argv[2:3]): h.connect_peer(("127.0.0.1", port))
        time.sleep(2)
        for a in ses.pop_alerts()[-2:]: print("ALERT", a, flush=True)
        print("PEERS", h.status().num_peers, h.status().upload_rate, flush=True)
