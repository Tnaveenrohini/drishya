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
        val screen = startActivitySync(Intent(c, DownloaderActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
                }
                "restore" -> {
                    check(DownloadStore.startDirect(c, media) == DownloadStart.SAVED)
                    check(FetchService.existing(c, hls) == DownloadStart.SAVED)
                    TorrentEngine.ensure(c)
                    val handle = checkNotNull(TorrentEngine.find(hash))
                    waitFor("torrent restored without requesting payload") { handle.status().isFinished }
                    val saved = File(handle.savePath(), "nex-fixture.bin")
                    check(saved.readBytes().contentEquals(data))
                    check(TorrentEngine.addMagnet(c, magnet) == TorrentEngine.AddResult.EXISTS)
                    TorrentEngine.remove(c, handle, deleteFiles = false)
                    check(saved.exists() && !TorrentEngine.hasSaved(c))
                }
                "removed" -> {
                    TorrentEngine.ensure(c)
                    check(!TorrentEngine.hasSaved(c) && TorrentEngine.handles.isEmpty()) {
                        "Removal was not durable: saved=" + TorrentEngine.hasSaved(c) + ", handles=" + TorrentEngine.handles.size
                    }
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
