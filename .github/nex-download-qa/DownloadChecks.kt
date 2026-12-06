package com.drishya.player

import android.app.Activity
import android.app.DownloadManager
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import java.io.File
import java.net.URL

class DownloadChecks : Instrumentation() {
    private var phase = ""
    private val root = "http://10.0.2.2:18765"
    private val media = LinkInfo("$root/direct.mp4", "nexqa-direct.mp4", "video/mp4", -1, false, emptyList())
    private val hls = "$root/fixture.m3u8"

    override fun onCreate(arguments: Bundle) {
        super.onCreate(arguments)
        phase = arguments.getString("phase", "add")
        start()
    }

    private fun waitFor(label: String, predicate: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 45_000
        while (SystemClock.elapsedRealtime() < end) {
            if (predicate()) return
            Thread.sleep(200)
        }
        error("Timed out: $label")
    }

    override fun onStart() {
        val c = targetContext
        // An active UI makes the foreground download services eligible to start.
        val screen = startActivitySync(Intent(c, DownloaderActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(DownloaderActivity.EXTRA_TAB, DownloaderActivity.TAB_TORRENT))
        fun checkReadyChip(expected: Int) {
            waitFor("visible Ready count: $expected") {
                var found = false
                runOnMainSync {
                    val expectedText = screen.getString(R.string.tf_ready, expected)
                    val chips = screen.findViewById<android.widget.LinearLayout>(R.id.tr_filters)
                    found = (0 until chips.childCount).any {
                        (chips.getChildAt(it) as? android.widget.TextView)?.text?.toString() == expectedText
                    }
                }
                found
            }
        }
        val report = Bundle()
        try {
            val hash = URL("$root/hash").readText().trim()
            val magnet = "magnet:?xt=urn:btih:$hash&dn=nex-fixture.bin"
            val data = URL("$root/nex-fixture.bin").readBytes()
            val torrentFile = File(c.cacheDir, "fixture.torrent").apply {
                writeBytes(URL("$root/fixture.torrent").readBytes())
            }
            val dm = c.getSystemService(DownloadManager::class.java)
            when (phase) {
                "add" -> {
                    // Seed a pre-update DownloadManager row and verify both duplicate paths.
                    val legacyId = dm.enqueue(DownloadManager.Request(Uri.parse(media.url))
                        .setTitle(media.name).setMimeType(media.mime)
                        .setDestinationInExternalPublicDir("Movies", "LotusPlay/${media.name}"))
                    val duplicate = DownloadStore.startDirect(c, media)
                    check(duplicate == DownloadStart.QUEUED || duplicate == DownloadStart.SAVED) { duplicate }
                    waitFor("direct file saved") { dm.getUriForDownloadedFile(legacyId) != null }
                    check(DownloadStore.startDirect(c, media) == DownloadStart.SAVED)
                    check(DownloadStore.ids(c) == listOf(legacyId))
                    dm.query(DownloadManager.Query()).use { check(it.count == 1) { "Duplicate direct job" } }

                    // Real HLS input, two requests, one completed output and persistent identity.
                    val start = Intent(c, FetchService::class.java).putExtra(FetchService.EXTRA_URL, hls)
                        .putExtra(FetchService.EXTRA_NAME, "NexQaHls.mp4")
                    c.startForegroundService(start)
                    c.startForegroundService(start)
                    waitFor("HLS saved") { FetchService.existing(c, hls) == DownloadStart.SAVED }
                    check(FetchService.listJobs(c).size == 1) { "Duplicate HLS job" }

                    check(TorrentEngine.addMagnet(c, "magnet:?dn=invalid") == TorrentEngine.AddResult.INVALID)
                    check(TorrentEngine.addTorrentFile(c, Uri.fromFile(torrentFile)) == TorrentEngine.AddResult.ADDED)
                    check(TorrentEngine.addMagnet(c, magnet) == TorrentEngine.AddResult.EXISTS)
                    check(TorrentEngine.addTorrentFile(c, Uri.fromFile(torrentFile)) == TorrentEngine.AddResult.EXISTS)
                    val handle = checkNotNull(TorrentEngine.find(hash))
                    check(handle.savePath().startsWith(checkNotNull(c.getExternalFilesDir("Download")).absolutePath + "/Torrents/"))
                    val peer = org.libtorrent4j.TcpEndpoint("10.0.2.2", 18766)
                    waitFor("torrent payload finished") {
                        val st = handle.status()
                        check(!st.errorCode().isError) { st.errorCode().message }
                        if (!st.isFinished && st.numPeers() == 0) handle.swig().connect_peer(peer.swig())
                        st.isFinished
                    }
                    val payload = File(handle.savePath(), "nex-fixture.bin")
                    // Piece verification can complete before the native writer flushes to disk.
                    var actual = byteArrayOf()
                    val diskDeadline = SystemClock.elapsedRealtime() + 15_000
                    do {
                        actual = if (payload.isFile) payload.readBytes() else byteArrayOf()
                        if (actual.contentEquals(data)) break
                        Thread.sleep(200)
                    } while (SystemClock.elapsedRealtime() < diskDeadline)
                    check(actual.contentEquals(data)) {
                        val st = handle.status()
                        val mismatch = (0 until minOf(actual.size, data.size)).firstOrNull { actual[it] != data[it] }
                        "Torrent bytes mismatch: disk=${actual.size}, expected=${data.size}, firstMismatch=$mismatch, " +
                            "finished=${st.isFinished}, wanted=${st.totalWanted()}, received=${st.totalWantedDone()}"
                    }
                    check(TorrentEngine.handles.size == 1)
                    val prefs = c.getSharedPreferences("torrents", Context.MODE_PRIVATE)
                    waitFor("completed snapshot saved and real payload charged once") {
                        prefs.contains("ready_$hash") && TorrentStats.today(c) == data.size.toLong()
                    }
                    val before = TorrentStats.today(c)
                    check(c.getSharedPreferences("torrent_stats", Context.MODE_PRIVATE).edit()
                        .putLong("d_" + java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
                            .format(java.util.Date()), 5_780_000_000L).commit())
                    check(TorrentStats.today(c) == before)
                    val partial = "magnet:?xt=urn:btih:da39a3ee5e6b4b0d3255bfef95601890afd80709&dn=unresolved-fixture"
                    check(TorrentEngine.addMagnet(c, partial) == TorrentEngine.AddResult.ADDED)
                }
                "restore" -> {
                    check(DownloadStore.startDirect(c, media) == DownloadStart.SAVED)
                    check(FetchService.existing(c, hls) == DownloadStart.SAVED)
                    val records = c.getSharedPreferences("torrents", Context.MODE_PRIVATE)
                        .getString("src", "").orEmpty().lineSequence().count { it.isNotBlank() }
                    check(records == 2) { "Saved records after force-stop: $records" }
                    waitFor("saved torrents rendered by opening the tab") { TorrentEngine.handles.size == 2 }
                    checkReadyChip(1)
                    val handle = checkNotNull(TorrentEngine.find(hash))
                    val saved = File(handle.savePath(), "nex-fixture.bin")
                    check(saved.readBytes().contentEquals(data))
                    val before = TorrentStats.today(c)
                    check(before == data.size.toLong()) { "Expected ${data.size} actual downloaded bytes; got $before" }
                    check(TorrentEngine.addMagnet(c, magnet) == TorrentEngine.AddResult.EXISTS)
                    repeat(3) {
                        runOnMainSync {
                            val tabs = screen.findViewById<com.google.android.material.tabs.TabLayout>(R.id.dl_tabs)
                            tabs.getTabAt(DownloaderActivity.TAB_LINK)?.select()
                            tabs.getTabAt(DownloaderActivity.TAB_TORRENT)?.select()
                        }
                        checkReadyChip(1)
                        Thread.sleep(400)
                    }
                    check(TorrentEngine.active().isEmpty()) { "Opening the tab resumed a torrent" }
                    check(TorrentEngine.handles.all {
                        it.status().flags().and_(org.libtorrent4j.TorrentFlags.PAUSED).non_zero()
                    }) { "A restored torrent was unpaused" }
                    check(TorrentStats.today(c) == before) { "Opening the tab changed Today" }
                    check(saved.renameTo(File(saved.parentFile, "fixture-temporarily-missing.bin")))
                }
                "missing" -> {
                    waitFor("both torrents restored") { TorrentEngine.handles.size == 2 }
                    checkReadyChip(0)
                    val h = checkNotNull(TorrentEngine.find(hash))
                    check(TorrentEngine.active().isEmpty() && !TorrentEngine.isReady(h, h.status()))
                    val root = File(h.savePath())
                    check(File(root, "fixture-temporarily-missing.bin").renameTo(File(root, "nex-fixture.bin")))
                    // Replicate the v2.25.3 state: a past completion notification,
                    // real files, and no new snapshot.
                    check(c.getSharedPreferences("torrents", Context.MODE_PRIVATE)
                        .edit().remove("ready_$hash").commit())
                }
                "legacy" -> {
                    waitFor("legacy torrents restored by opening the tab") { TorrentEngine.handles.size == 2 }
                    checkReadyChip(1)
                    val h = checkNotNull(TorrentEngine.find(hash))
                    check(TorrentEngine.isReady(h, h.status()))
                    check(TorrentEngine.active().isEmpty())
                    check(TorrentStats.today(c) == data.size.toLong())
                    val file = File(h.savePath(), "nex-fixture.bin")
                    check(file.readBytes().contentEquals(data))
                    TorrentEngine.remove(c, h, deleteFiles = false)
                    check(file.exists())
                }
                "removed" -> {
                    waitFor("remaining paused row") { TorrentEngine.handles.size == 1 }
                    check(TorrentEngine.find(hash) == null && TorrentEngine.active().isEmpty())
                    checkReadyChip(0)
                    check(TorrentStats.today(c) == data.size.toLong())
                }
                else -> error("Unknown phase $phase")
            }
            report.putString("stream", "NEX_QA_PASS $phase\n")
            finish(Activity.RESULT_OK, report)
        } catch (t: Throwable) {
            report.putString("stream", "NEX_QA_FAIL $phase ${t.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED, report)
        } finally {
            runOnMainSync { screen.finish() }
        }
    }
}
