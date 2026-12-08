package com.drishya.player

import android.content.Context
import android.os.SystemClock
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/** User-approved optional trackers. Ranking uses real announces, never background probes. */
internal object PublicTorrentTrackers {
    private const val LIMIT = 4
    private const val STALE_MS = 7 * 24 * 60 * 60 * 1000L
    private val urls = listOf(
        "http://tracker.opentrackr.org:1337/announce",
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://open.demonii.com:1337/announce",
        "udp://open.tracker.cl:1337/announce",
        "http://open.tracker.cl:1337/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://tracker.qu.ax:6969/announce",
        "http://tracker.qu.ax:6969/announce",
        "udp://tracker-udp.gbitt.info:80/announce",
        "udp://tracker.bittor.pw:1337/announce",
        "udp://tracker.startwork.cv:1337/announce",
        "udp://tracker.corpscorp.online:80/announce",
        "http://tracker2.dler.org:80/announce",
        "http://tracker.dler.com:6969/announce",
        "udp://tracker.dler.org:6969/announce",
        "http://tracker.dler.org:6969/announce",
        "udp://tracker2.dler.org:80/announce",
        "udp://tracker.tryhackx.org:6969/announce",
        "udp://tracker.theoks.net:6969/announce",
        "udp://tracker.ducks.party:1984/announce",
        "udp://tracker.nyaa.vc:6969/announce",
        "udp://explodie.org:6969/announce",
        "udp://tracker.t-rb.org:6969/announce",
        "udp://tracker.ixuexi.click:6969/announce",
        "udp://tracker.edkj.club:6969/announce",
        "https://tracker.aburaya.live:443/announce",
        "https://track3r.site:443/announce",
        "https://t1.hloli.org:443/announce",
        "http://tracker.edkj.club:6969/announce",
        "udp://tracker.peerfect.org:6969/announce",
        "udp://tracker.opentrackr.com:6969/announce",
        "udp://tracker.ilibr.org:6969/announce",
        "udp://mail.segso.net:6969/announce",
        "udp://tracker.gmi.gd:6969/announce",
        "http://tracker.renfei.net:8080/announce",
        "udp://tracker.farted.net:6969/announce",
        "udp://retracker01-msk-virt.corbina.net:80/announce",
        "https://tracker.pmman.tech:443/announce",
        "https://ht.therarbg.to:443/announce",
        "udp://t.overflow.biz:6969/announce",
        "udp://bittorrent-tracker.e-n-c-r-y-p-t.net:1337/announce",
        "http://t.overflow.biz:6969/announce",
        "udp://evan.im:6969/announce",
        "udp://tracker.wildkat.net:6969/announce",
        "udp://tracker.004430.xyz:1337/announce",
        "https://tracker.nekomi.cn:443/announce",
        "https://004430.xyz:443/announce",
        "http://004430.xyz:80/announce",
        "udp://tracker.skynetcloud.site:6969/announce",
        "udp://tracker.filemail.com:6969/announce",
        "udp://tr4ck3r.duckdns.org:6969/announce",
        "udp://ns575949.ip-51-222-82.net:6969/announce",
        "udp://martin-gebhardt.eu:25/announce",
        "http://tracker.mywaifu.best:6969/announce",
        "udp://seedpeer.net:6969/announce",
        "udp://open.ftorrent.com:443/announce",
        "https://tracker.7471.top:443/announce",
        "https://tr.nyacat.pw:443/announce",
        "http://tracker.dhitechnical.com:6969/announce",
        "http://tr.nyacat.pw:80/announce",
        "udp://tracker.fnix.net:6969/announce",
        "udp://admin.52ywp.com:6969/announce",
        "https://tracker.gcrenwp.top:443/announce",
        "https://open.ftorrent.com:443/announce",
        "http://tracker.23794.top:6969/announce",
        "udp://tracker.torrents.observer:80/announce",
        "udp://tracker.okade.pro:1337/announce",
        "udp://tracker.nyaa.net:6969/announce",
        "udp://tracker.k.vu:6969/announce",
        "udp://tracker.evergarden.uk:1914/announce",
        "udp://tracker.cn.nyaa.net:6969/announce",
        "udp://tr.btube3.com:2010/announce",
        "udp://t2.itrus.su:1212/announce",
        "udp://opentracker.lain.moscow:6969/announce",
        "udp://kolankoalastree.newtrackon.co.nz:1337/announce",
        "udp://anime-tracker.aruku.kro.kr:8081/announce",
        "https://tracker.zhuqiy.com:443/announce",
        "https://tracker.foreverpirates.co:443/announce",
        "http://tracker.zhuqiy.dgj055.icu:80/announce",
        "http://tracker.okade.pro:1337/announce",
        "http://tr.highstar.shop:80/announce",
        "http://opentracker.lain.moscow:6969/announce",
        "udp://whybother.torrentonline.cc:42069/announce",
        "udp://tracker.playground.ru:6969/announce",
        "udp://t1.itrus.su:1212/announce",
        "udp://ipv4announce.sktorrent.eu:6969/announce",
        "udp://archive.torrentonline.cc:42069/announce",
        "https://t.213891.xyz:443/announce",
        "http://1337.abcvg.info:80/announce",
    )
    private val watched = ConcurrentHashMap.newKeySet<String>()
    private val started = ConcurrentHashMap<String, Long>()

    private fun prefs(context: Context) =
        context.getSharedPreferences("nexplay_tracker_observations", Context.MODE_PRIVATE)

    fun select(context: Context, existing: Set<String>): List<String> {
        val p = prefs(context)
        val now = System.currentTimeMillis()
        val usedHosts = HashSet<String>()
        fun score(url: String): Int {
            val stats = p.getString(url, null)?.split('|') ?: return 0
            if (stats.size != 4) return 0
            val observed = stats[0].toLongOrNull() ?: return 0
            if (now - observed !in 0..STALE_MS) return 0
            if (stats[1] == "0") return -250
            val peers = stats[2].toIntOrNull() ?: 0
            val latency = stats[3].toIntOrNull() ?: 0
            return (if (peers > 0) 300 else -25) + peers.coerceIn(0, 50) * 4 -
                (latency / 50).coerceIn(0, 100)
        }
        return urls.filterNot { it in existing }
            .sortedByDescending(::score)
            .filter { usedHosts.add(URI(it).host) }
            .take(LIMIT)
    }

    fun watch(url: String) {
        watched.add(url)
    }

    fun onAnnounce(url: String) {
        if (url in watched) started[url] = SystemClock.elapsedRealtime()
    }

    fun onResult(context: Context, url: String, peers: Int?) {
        if (url !in watched) return
        val latency = started.remove(url)?.let { (SystemClock.elapsedRealtime() - it).coerceIn(0L, 30_000L) } ?: 0L
        val seenAt = System.currentTimeMillis()
        val success = if (peers == null) 0 else 1
        prefs(context).edit().putString(url, "$seenAt|$success|${peers ?: 0}|$latency").apply()
    }
}
