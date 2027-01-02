package com.drishya.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.AlertListener
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.StatsMetric
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.TorrentStatus
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.SessionStatsAlert
import org.libtorrent4j.alerts.TorrentAlert
import org.libtorrent4j.swig.error_code
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

/** libtorrent session: magnet / .torrent downloads. */
object TorrentEngine {
    @Volatile private var sm: SessionManager? = null

    private fun hexOf(h: TorrentHandle): String = try { h.infoHash().toHex() } catch (_: Throwable) { "" }
    val handles = CopyOnWriteArrayList<TorrentHandle>()
    private lateinit var app: Context
    private val readyFiles = ConcurrentHashMap<String, List<File>>()
    private val smartTrackersApplied = ConcurrentHashMap.newKeySet<String>()

    private fun prefs() = app.getSharedPreferences("torrents", Context.MODE_PRIVATE)

    enum class AddResult { ADDED, EXISTS, INVALID }

    private fun saveDir(c: Context, hash: String): File {
        // Native torrent writes belong on private internal storage, not Android's
        // emulated external storage. Read-only paths for older completed jobs are kept.
        return payloadDir(c, hash).also {
            if ((!it.isDirectory && !it.mkdirs()) || !it.canWrite()) {
                throw IOException(c.getString(R.string.tr_storage_unavailable))
            }
        }
    }

    private fun payloadDir(c: Context, hash: String) = File(c.filesDir, "torrent-payloads/$hash")

    @Synchronized
    fun ensure(c: Context): SessionManager {
        sm?.let { return it }
        app = c.applicationContext
        val s = SessionManager(false)
        s.addListener(object : AlertListener {
            override fun types(): IntArray =
                intArrayOf(AlertType.TORRENT_FINISHED.swig(), AlertType.SESSION_STATS.swig(),
                    AlertType.TRACKER_ANNOUNCE.swig(), AlertType.TRACKER_REPLY.swig(), AlertType.TRACKER_ERROR.swig())

            override fun alert(alert: Alert<*>) {
                try {
                    when (alert.type()) {
                        AlertType.SESSION_STATS -> {
                            val payload = (alert as SessionStatsAlert)
                                .value(StatsMetric.NET_RECV_PAYLOAD_BYTES_COUNTER_INDEX)
                            TorrentStats.sample(app, payload)
                        }
                        AlertType.TRACKER_ANNOUNCE -> {
                            PublicTorrentTrackers.onAnnounce((alert as org.libtorrent4j.alerts.TrackerAlert<*>).trackerUrl())
                        }
                        AlertType.TRACKER_REPLY -> {
                            val reply = alert as org.libtorrent4j.alerts.TrackerReplyAlert
                            PublicTorrentTrackers.onResult(app, reply.trackerUrl(), reply.numPeers())
                        }
                        AlertType.TRACKER_ERROR -> {
                            val error = alert as org.libtorrent4j.alerts.TrackerAlert<*>
                            PublicTorrentTrackers.onResult(app, error.trackerUrl(), null)
                        }
                        AlertType.TORRENT_FINISHED -> {
                            // The alert's own handle is freed with the alert, but publish() uses it later on
                            // another thread, so ask the session for one that belongs to us.
                            val h = s.find((alert as TorrentAlert<*>).handle().infoHash()) ?: return
                            val hex = hexOf(h)
                            if (hex.isEmpty() || readyFiles.containsKey(hex)) return
                            h.unsetFlags(TorrentFlags.AUTO_MANAGED)
                            h.pause()
                            rememberCompletion(h)
                            scan(h)
                            notifyDone(h)
                            publish(h)
                        }
                        else -> Unit
                    }
                } catch (_: Exception) {
                }
            }
        })
        s.start()
        // Restore old entries without deleting or relocating any existing payload.
        sources().forEach { src ->
            runCatching {
                parseSource(src)?.let { (params, name) -> addInternal(s, params, name, restoring = true) }
            }.onFailure { e ->
                android.util.Log.w("NexTorrent", "Saved torrent restore failed: ${e.javaClass.simpleName}")
            }
        }
        sm = s
        WifiOnly.watch(app, network)
        onNetwork()
        return s
    }

    /** "Wi-Fi only": the whole session waits on mobile data; torrents the user paused stay paused. */
    private val network: () -> Unit = { onNetwork() }

    private fun onNetwork() {
        sm?.let { s -> runCatching { if (WifiOnly.blocked(app)) s.pause() else if (s.isPaused) s.resume() } }
    }

    private fun sources(): List<String> =
        prefs().getString("src", "")!!.split('\n').filter { it.isNotBlank() }

    private fun saveSources(list: List<String>) {
        // The app can be stopped immediately after Add. Persist the queue
        // before reporting success, just as for removal.
        if (!prefs().edit().putString("src", list.distinct().joinToString("\n")).commit()) {
            throw IOException(app.getString(R.string.tr_storage_unavailable))
        }
    }

    private fun parseSource(src: String): Pair<AddTorrentParams, String>? =
        if (src.startsWith("magnet:?")) {
            val params = AddTorrentParams.parseMagnetUri(src)
            params to params.swig().getName().orEmpty()
        } else {
            val f = File(src)
            if (f.isFile) parseTorrent(TorrentInfo(f)) else null
        }

    private fun parseTorrent(info: TorrentInfo): Pair<AddTorrentParams, String>? {
        if (!info.isValid) return null
        val params = AddTorrentParams()
        params.swig().set_ti(info.swig())
        return params to info.name()
    }

    private fun hashes(params: AddTorrentParams): List<Sha1Hash> {
        val p = params.swig()
        val hashes = p.ti_ptr()?.info_hashes() ?: p.getInfo_hashes()
        // A hybrid torrent can be opened by either swarm identity.
        return buildList {
            if (hashes.has_v1()) add(Sha1Hash(hashes.get(org.libtorrent4j.swig.protocol_version.V1)))
            if (hashes.has_v2()) add(Sha1Hash(hashes.get(org.libtorrent4j.swig.protocol_version.V2)))
        }
    }

    private fun hash(params: AddTorrentParams): String = hashes(params).first().toHex()

    private fun existing(s: SessionManager, params: AddTorrentParams): Boolean =
        hashes(params).any { s.find(it)?.isValid == true }

    @Suppress("DEPRECATION")
    private fun legacyDir(name: String): File? {
        if (name.isBlank() || name == "." || name == ".." || name.contains('/') || name.contains('\\')) {
            return null
        }
        val dir = if (Build.VERSION.SDK_INT >= 30) {
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "LotusPlay Torrents")
        } else {
            app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { File(it, "Torrents") }
        }
        return dir?.takeIf { File(it, name).exists() }
    }

    private fun safeFile(root: File, relative: String): File? = runCatching {
        val file = File(root, relative).canonicalFile
        file.takeIf { it.path.startsWith(root.canonicalPath + File.separator) }
    }.getOrNull()

    private fun readReady(hex: String, root: File): List<File>? = runCatching {
        val entries = JSONArray(prefs().getString("ready_$hex", null) ?: return null)
        if (entries.length() == 0) return null
        (0 until entries.length()).map { i ->
            val entry = entries.getJSONObject(i)
            val file = safeFile(root, entry.getString("path")) ?: return null
            if (!file.isFile || file.length() != entry.getLong("size")) return null
            file
        }
    }.getOrNull()

    private fun rememberCompletion(h: TorrentHandle) {
        val hex = hexOf(h)
        val fs = h.torrentFile()?.files() ?: return
        val root = File(h.savePath())
        val entries = JSONArray()
        for (i in 0 until fs.numFiles()) {
            if (fs.padFileAt(i) || fs.fileSize(i) <= 0) continue
            val path = fs.filePath(i)
            if (safeFile(root, path) == null) return
            entries.put(JSONObject().put("path", path).put("size", fs.fileSize(i)))
        }
        if (entries.length() > 0) {
            // File sizes are validated against disk on restore, after native writes finish.
            prefs().edit().putString("ready_$hex", entries.toString()).commit()
        }
    }

    private fun legacyReady(params: AddTorrentParams, name: String, hex: String, root: File): List<File>? {
        // Trust the previous app's completion marker, not size alone: partially
        // downloaded files may have been preallocated to their final length.
        if (hex !in prefs().getStringSet("notified", emptySet()).orEmpty()) return null
        val fs = params.swig().ti_ptr()?.let { TorrentInfo(it).files() }
        if (fs != null) {
            return (0 until fs.numFiles()).filter { !fs.padFileAt(it) && fs.fileSize(it) > 0 }.map { i ->
                val file = safeFile(root, fs.filePath(i)) ?: return null
                if (!file.isFile || file.length() != fs.fileSize(i)) return null
                file
            }.takeIf { it.isNotEmpty() }
        }
        // Old magnets didn't retain metadata. Look only in the torrent's
        // own hash directory or an exact named entry in the legacy location.
        val candidate = safeFile(root, name)
        if (candidate?.isFile == true && candidate.length() > 0) return listOf(candidate)
        val folder = when {
            root.name == hex -> root
            candidate?.isDirectory == true -> candidate
            else -> return null
        }
        val rootPath = root.canonicalPath + File.separator
        return folder.walkTopDown().maxDepth(6)
            .onEnter { !it.name.startsWith('.') && (it == root || it.canonicalPath.startsWith(rootPath)) }
            .filter { it.isFile && !it.name.startsWith('.') && it.length() > 0 &&
                it.canonicalPath.startsWith(rootPath) }
            .take(512).toList().takeIf { it.isNotEmpty() }
    }

    private fun addInternal(s: SessionManager, params: AddTorrentParams, name: String,
                            restoring: Boolean = false): AddResult {
        val hex = hash(params)
        if (existing(s, params)) return AddResult.EXISTS
        val pathKey = "path_$hex"
        val savedDir = prefs().getString(pathKey, null)?.let(::File)?.takeIf { it.isDirectory }
        val wasCompleted = hex in prefs().getStringSet("notified", emptySet()).orEmpty()
        val legacy = if (restoring || wasCompleted) legacyDir(name) else null
        var dir = savedDir ?: legacy ?: saveDir(app, hex)
        val hasSnapshot = prefs().contains("ready_$hex")
        var saved = if (hasSnapshot) readReady(hex, dir) else legacyReady(params, name, hex, dir)
        if (saved == null && !hasSnapshot && legacy != null && legacy != dir) {
            val migrated = legacyReady(params, name, hex, legacy)
            if (migrated != null) {
                dir = legacy
                saved = migrated
            }
        }
        // Keep verified completed data where it is. Incomplete jobs switch
        // to private storage on the next start; never delete their old files.
        if (saved == null && dir != payloadDir(app, hex)) dir = saveDir(app, hex)
        val passive = restoring || saved != null
        if (passive) {
            // Apply before the native add so a restored magnet cannot contact
            // peers or be unpaused automatically while the screen is opening.
            val p = params.swig()
            p.setFlags(p.getFlags().or_(TorrentFlags.PAUSED).and_(TorrentFlags.AUTO_MANAGED.inv()))
        }
        params.swig().setSave_path(dir.absolutePath)
        val ec = error_code()
        // The synchronous call gives us an owned handle and the real result, not an alert
        // pointer whose memory expires on callback return.
        val handle = TorrentHandle(s.swig().add_torrent(params.swig(), ec))
        if (ec.value() != 0 || !handle.isValid) throw IOException(ec.message())
        if (saved != null) readyFiles[hexOf(handle)] = saved
        handles += handle
        prefs().edit().putString(pathKey, dir.absolutePath).apply()
        if (!passive) handle.resume()
        return AddResult.ADDED
    }

    fun hasSaved(c: Context): Boolean =
        c.getSharedPreferences("torrents", Context.MODE_PRIVATE).getString("src", "")!!.isNotBlank()

    @Synchronized
    fun addMagnet(c: Context, magnet: String): AddResult {
        if (!magnet.startsWith("magnet:?") || magnet.any { it == '\n' || it == '\r' }) return AddResult.INVALID
        val s = ensure(c)
        val (params, name) = try { parseSource(magnet) } catch (_: IllegalArgumentException) { null }
            ?: return AddResult.INVALID
        val result = addInternal(s, params, name)
        if (result == AddResult.ADDED) {
            saveSources(sources() + magnet)
        }
        return result
    }

    @Synchronized
    fun addTorrentFile(c: Context, uri: Uri): AddResult {
        val s = ensure(c)
        val bytes = try {
            c.contentResolver.openInputStream(uri)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (out.size() + n > 8 * 1024 * 1024) return AddResult.INVALID
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
        } catch (_: IOException) { null } ?: return AddResult.INVALID
        val (params, name) = runCatching { parseTorrent(TorrentInfo.bdecode(bytes)) }.getOrNull()
            ?: return AddResult.INVALID
        val hex = hash(params)
        if (existing(s, params)) return AddResult.EXISTS
        val dir = File(c.filesDir, "torrents").apply { mkdirs() }
        val f = File(dir, "$hex.torrent")
        f.writeBytes(bytes)
        val result = try {
            addInternal(s, params, name)
        } catch (e: Exception) {
            if (f.absolutePath !in sources()) f.delete()
            throw e
        }
        if (result == AddResult.ADDED) {
            saveSources(sources() + f.absolutePath)
        }
        return result
    }

    @Synchronized
    fun remove(c: Context, h: TorrentHandle, deleteFiles: Boolean) {
        val s = ensure(c)
        val hex = hexOf(h)
        if (hex.isEmpty()) return
        val matchingSources = sources().filter { src ->
            runCatching { parseSource(src)?.first?.let(::hashes)?.any { it.toHex() == hex } == true }.getOrDefault(false)
        }
        val cachedFiles = if (deleteFiles && h.torrentFile() == null) readReady(hex, File(h.savePath())) else null
        val remaining = sources() - matchingSources.toSet()
        val edit = prefs().edit().putString("src", remaining.joinToString("\n"))
        if (deleteFiles) {
            val seen = prefs().getStringSet("notified", emptySet()).orEmpty()
            edit.remove("path_$hex").remove("ready_$hex").putStringSet("notified", seen - hex)
        }
        // Acknowledged removals must survive an immediate process stop. Otherwise
        // the saved source can be restored on next launch and restart the torrent.
        if (!edit.commit()) throw IOException(c.getString(R.string.tr_storage_unavailable))
        if (deleteFiles) {
            // A restored magnet may not have its metadata in the native
            // engine. Remove its verified local files only on this explicit action.
            cachedFiles?.forEach { it.delete() }
            s.remove(h, SessionHandle.DELETE_FILES)
        } else s.remove(h)
        handles.removeAll { it === h || hexOf(it) == hex }
        readyFiles.remove(hex)
        smartTrackersApplied.remove(hex)
        matchingSources.filterNot { it.startsWith("magnet:") }.forEach { File(it).delete() }
    }

    fun active(): List<TorrentHandle> = handles.filter { h ->
        try {
            val st = h.status()
            h.isValid && !isReady(h, st) && st.flags().and_(org.libtorrent4j.TorrentFlags.PAUSED).to_int() == 0
        } catch (_: Throwable) {
            false
        }
    }

    /** Not finished, but paused (by the user or from the notification). */
    fun pausedOnes(): List<TorrentHandle> = handles.filter { h ->
        try {
            val st = h.status()
            h.isValid && !isReady(h, st) && st.flags().and_(org.libtorrent4j.TorrentFlags.PAUSED).to_int() != 0
        } catch (_: Throwable) {
            false
        }
    }

    fun pauseAll() = active().forEach { runCatching { it.unsetFlags(org.libtorrent4j.TorrentFlags.AUTO_MANAGED); it.pause() } }
    fun resumeAll() = pausedOnes().forEach { runCatching { it.setFlags(org.libtorrent4j.TorrentFlags.AUTO_MANAGED); it.resume() } }

    private fun scan(h: TorrentHandle) {
        try {
            val ti = h.torrentFile() ?: return
            val fs = ti.files()
            val root = File(h.savePath()).canonicalFile
            if (root.path.startsWith(app.filesDir.canonicalPath + File.separator)) return
            val paths = (0 until fs.numFiles()).mapNotNull { safeFile(root, fs.filePath(it))?.absolutePath }
            if (paths.isNotEmpty()) MediaScannerConnection.scanFile(app, paths.toTypedArray(), null, null)
        } catch (_: Throwable) {
        }
    }

    // ---------------------------------------------------------------- finished → Movies/Filmi Play

    /** One finished torrent that now lives in the phone's Movies/Filmi Play folder. */
    data class Published(val hex: String, val name: String, val uri: Uri, val size: Long, val at: Long)

    private val publishing = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val publisher = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val mediaExt = setOf("mp4", "mkv", "webm", "mov", "m4v", "avi", "ts", "3gp", "flv", "wmv", "mpg", "mpeg",
        "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus")

    private val subtitleExt = setOf("srt", "vtt", "ass", "ssa")

    fun published(c: Context): List<Published> {
        val raw = c.getSharedPreferences("torrents", Context.MODE_PRIVATE).getString("published", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Published(o.getString("hex"), o.getString("name"), Uri.parse(o.getString("uri")), o.optLong("size"), o.optLong("at"))
            }
        }.getOrDefault(emptyList())
    }

    fun forgetPublished(c: Context, hex: String) {
        val keep = JSONArray()
        published(c).filter { it.hex != hex }.forEach {
            keep.put(JSONObject().put("hex", it.hex).put("name", it.name).put("uri", it.uri.toString()).put("size", it.size).put("at", it.at))
        }
        c.getSharedPreferences("torrents", Context.MODE_PRIVATE).edit().putString("published", keep.toString()).apply()
    }

    /**
     * A finished torrent is copied into Movies/Filmi Play (Music/Filmi Play for songs) through MediaStore,
     * so it shows in Videos, Folders and every other app; then the private copy and the torrent are removed
     * so the space is not used twice. If there is not enough room, it stays private and playable from Downloads.
     */
    fun publish(h: TorrentHandle) {
        val hex = hexOf(h)
        if (hex.isEmpty() || !publishing.add(hex)) return
        publisher.execute {
            try {
                val root = File(h.savePath())
                val files = readyFiles[hex] ?: runCatching {
                    val fs = h.torrentFile()?.files()
                    if (fs == null) emptyList() else (0 until fs.numFiles()).mapNotNull { safeFile(root, fs.filePath(it)) }
                }.getOrDefault(emptyList())
                val media = files.filter { it.isFile && it.extension.lowercase() in mediaExt }.sortedByDescending { it.length() }
                if (media.isEmpty()) return@execute
                val need = media.sumOf { it.length() }
                val free = runCatching { android.os.StatFs(Environment.getExternalStorageDirectory().path).availableBytes }.getOrDefault(0L)
                if (free < need + 200L * 1024 * 1024) return@execute
                val done = ArrayList<Pair<File, Uri>>()
                for (f in media) {
                    val ext = f.extension.lowercase()
                    val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                        ?: if (ext in setOf("mkv", "ts", "avi", "flv", "wmv", "mpg", "mpeg")) "video/x-matroska" else "video/mp4"
                    val uri = Saver.save(app, f.name, mime, "Filmi Play") { f.inputStream() } ?: return@execute
                    done += f to uri
                    // Watched with "Watch now" while downloading? Carry the place over to the saved copy.
                    val rp = app.getSharedPreferences(Prefs.RESUME, Context.MODE_PRIVATE)
                    val old = Uri.fromFile(f).toString()
                    val at = rp.getLong(old, 0L)
                    if (at > 0) rp.edit().remove(old).putLong(PlayerHolder.resumeKey(uri.toString()), at).apply()
                }
                // The film's subtitle files go with it: the private copies are deleted below.
                files.filter { it.isFile && it.extension.lowercase() in subtitleExt }.forEach { Saver.saveSubtitle(app, it, "Filmi Play") }
                val main = done.first()
                val arr = JSONArray(app.getSharedPreferences("torrents", Context.MODE_PRIVATE).getString("published", "[]"))
                arr.put(JSONObject().put("hex", hex).put("name", main.first.name).put("uri", main.second.toString())
                    .put("size", main.first.length()).put("at", System.currentTimeMillis()))
                app.getSharedPreferences("torrents", Context.MODE_PRIVATE).edit().putString("published", arr.toString()).commit()
                // Only private copies are removed; a legacy folder the user can see is left alone.
                val private = root.canonicalPath.startsWith(app.filesDir.canonicalPath + File.separator)
                remove(app, h, deleteFiles = private)
                Widgets.ready(app)
                Widgets.downloads(app, force = true)
            } catch (_: Throwable) {
            } finally {
                publishing.remove(hex)
            }
        }
    }

    fun isReady(h: TorrentHandle, st: TorrentStatus?): Boolean =
        readyFiles.containsKey(hexOf(h)) || st?.isFinished == true

    /** Largest media file, including an already completed item restored without network. */
    fun mainMedia(h: TorrentHandle): File? = runCatching {
        val saved = readyFiles[hexOf(h)]
        val files = saved?.map { it to it.length() } ?: run {
            val fs = h.torrentFile()?.files() ?: return null
            (0 until fs.numFiles()).map { File(h.savePath(), fs.filePath(it)) to fs.fileSize(it) }
        }
        files.filter { (f, _) ->
            f.extension.lowercase() in setOf("mp4", "mkv", "avi", "webm", "mov", "m4v", "ts", "mp3", "flac", "m4a")
        }.maxByOrNull { it.second }?.first
    }.getOrNull()

    enum class ExtraTrackersResult { ADDED, ALREADY_PRESENT, WAIT_FOR_METADATA, PRIVATE, INACTIVE }

    @Synchronized
    fun addExtraTrackers(h: TorrentHandle): ExtraTrackersResult {
        if (!h.isValid) return ExtraTrackersResult.INACTIVE
        val st = h.status()
        if (isReady(h, st) || st.flags().and_(TorrentFlags.PAUSED).to_int() != 0) {
            return ExtraTrackersResult.INACTIVE
        }
        // A magnet's privacy flag is not known until its metadata arrives.
        val info = h.torrentFile()?.takeIf { it.isValid } ?: return ExtraTrackersResult.WAIT_FOR_METADATA
        if (info.isPrivate || info.isI2p) return ExtraTrackersResult.PRIVATE
        val hex = hexOf(h)
        if (hex.isEmpty()) return ExtraTrackersResult.INACTIVE
        if (hex in smartTrackersApplied) return ExtraTrackersResult.ALREADY_PRESENT
        val original = h.trackers()
        val seen = original.mapTo(HashSet()) { it.url() }
        val tier = ((original.maxOfOrNull { it.tier() } ?: -1) + 1).coerceIn(0, 255).toShort()
        val additions = PublicTorrentTrackers.select(app, seen)
        if (additions.isEmpty()) return ExtraTrackersResult.ALREADY_PRESENT
        smartTrackersApplied.add(hex)
        additions.forEach { url ->
            PublicTorrentTrackers.watch(url)
            val fallback = org.libtorrent4j.AnnounceEntry(url)
            fallback.tier(tier)
            fallback.failLimit(2.toShort())
            h.addTracker(fallback)
        }
        return ExtraTrackersResult.ADDED
    }

    fun hex(h: TorrentHandle): String = hexOf(h)

    fun find(hex: String): TorrentHandle? = handles.firstOrNull { it.isValid && hexOf(it) == hex }

    /** Play while downloading: mundu nunchi varusaga download. */
    fun sequential(h: TorrentHandle) {
        try {
            h.setFlags(org.libtorrent4j.TorrentFlags.SEQUENTIAL_DOWNLOAD)
        } catch (_: Throwable) {
        }
    }

    const val DONE_CHANNEL = "torrent_done"
    const val EXTRA_PLAY_HASH = "play_hash"

    /** "Ding! Your movie is ready" + Watch button. Okko torrent ki okkasari matrame. */
    private fun notifyDone(h: TorrentHandle) {
        val hex = hexOf(h)
        if (hex.isEmpty()) return
        val p = app.getSharedPreferences("torrents", Context.MODE_PRIVATE)
        val seen = p.getStringSet("notified", emptySet())!!
        if (hex in seen) return
        p.edit().putStringSet("notified", seen + hex).commit()
        val name = TorrentText.clean(try { h.name } catch (_: Throwable) { "" } ?: "")
        val nm = app.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(DONE_CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(DONE_CHANNEL, app.getString(R.string.tf_done_channel), NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val open = Intent(app, DownloaderActivity::class.java)
            .putExtra(DownloaderActivity.EXTRA_TAB, DownloaderActivity.TAB_TORRENT)
        val watch = Intent(app, DownloaderActivity::class.java)
            .putExtra(DownloaderActivity.EXTRA_TAB, DownloaderActivity.TAB_TORRENT)
            .putExtra(EXTRA_PLAY_HASH, hex)
            .setAction("play_$hex")
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val n = NotificationCompat.Builder(app, DONE_CHANNEL)
            .setSmallIcon(R.drawable.ic_n_check)
            .setContentTitle(app.getString(R.string.tf_done_notif))
            .setContentText(name)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(app, hex.hashCode(), open, flags))
            .addAction(R.drawable.ic_n_play, app.getString(R.string.tf_watch),
                PendingIntent.getActivity(app, hex.hashCode() + 1, watch, flags))
            .build()
        try {
            nm.notify(5000 + (hex.hashCode() and 0xFFF), n)
        } catch (_: Throwable) {
        }
    }

    fun state(st: TorrentStatus): TorrentStatus.State = st.state()
}

/** Torrents download avuthunnappudu app close chesina kuda continue. */
class TorrentService : Service() {

    /** Android 15+: data-sync services get ~6 hours; stop cleanly instead of crashing. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        android.util.Log.w("NexService", "Foreground time limit reached, stopping")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIF_ID = 4502
        const val ACTION_PAUSE = "filmi.torrent.pause"
        const val ACTION_RESUME = "filmi.torrent.resume"

        fun start(c: Context) {
            try {
                ContextCompat.startForegroundService(c, Intent(c, TorrentService::class.java))
            } catch (e: RuntimeException) {
                android.util.Log.w("NexTorrent", "Android declined torrent service start", e)
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            val act = TorrentEngine.active()
            val held = TorrentEngine.pausedOnes()
            Widgets.downloads(this@TorrentService, force = act.isEmpty())
            if (act.isEmpty() && (held.isEmpty() || !pausedHere)) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
            var done = 0L
            var total = 0L
            var rate = 0L
            var peers = 0
            val lines = ArrayList<String>()
            (act + held).forEach {
                try {
                    val st = it.status()
                    val payloadRate = st.downloadPayloadRate()
                    if (payloadRate > 0) {
                        CrashDiagnostics.torrentStage(this@TorrentService, CrashDiagnostics.TRANSFER_STARTED)
                    } else if (st.numPeers() > 0) {
                        CrashDiagnostics.torrentStage(this@TorrentService, CrashDiagnostics.PEER_CONNECTED)
                    }
                    done += st.totalWantedDone()
                    total += st.totalWanted()
                    rate += payloadRate
                    peers += st.numPeers()
                    val p = if (st.totalWanted() > 0) (st.totalWantedDone() * 100 / st.totalWanted()).toInt() else 0
                    lines += "${TorrentText.clean(st.name())} · $p%"
                } catch (_: Throwable) {
                }
            }
            val pct = if (total > 0) (done * 100 / total).toInt() else 0
            val name = (act + held).firstOrNull()?.let { runCatching { TorrentText.clean(it.status().name()) }.getOrNull() }
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID,
                build(name, act.isEmpty(), pct, rate, total - done, peers, act.size + held.size, lines))
            handler.postDelayed(this, 2000)
        }
    }

    /** Paused from the notification: keep the card up (with Resume) instead of going away. */
    private var pausedHere = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                val nm = getSystemService(NotificationManager::class.java)
                if (nm.getNotificationChannel(CHANNEL) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(CHANNEL, getString(R.string.downloader), NotificationManager.IMPORTANCE_LOW)
                    )
                }
            }
            val n = build(getString(R.string.dl_preparing), 0)
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(NOTIF_ID, n)
        } catch (e: RuntimeException) {
            android.util.Log.w("NexTorrent", "Could not promote torrent service", e)
            handler.removeCallbacks(tick)
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        try {
            TorrentEngine.ensure(this)
        } catch (_: Throwable) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_PAUSE -> { TorrentEngine.pauseAll(); pausedHere = true }
            ACTION_RESUME -> { TorrentEngine.resumeAll(); pausedHere = false }
        }
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, if (intent?.action != null) 300 else 3000)
        return START_NOT_STICKY
    }

    private fun build(text: String, pct: Int) = baseBuilder()
        .setContentTitle(getString(R.string.tr_title))
        .setContentText(text)
        .setProgress(100, pct, false)
        .build()

    private fun baseBuilder() = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_n_download)
        .setColor(UiColors.accent(this))
        .setOnlyAlertOnce(true)
        .setOngoing(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this, 1,
                Intent(this, DownloaderActivity::class.java).putExtra(DownloaderActivity.EXTRA_TAB, DownloaderActivity.TAB_TORRENT),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        )

    /** Design: name, percent · speed · time left, peers, a progress bar, Pause or Resume. */
    private fun build(name: String?, paused: Boolean, pct: Int, rate: Long, left: Long, peers: Int, count: Int, lines: List<String>): android.app.Notification {
        val title = if (count > 1) getString(R.string.tr_n_title, count) else name ?: getString(R.string.tr_title)
        val eta = if (!paused && rate > 0 && left > 0) formatTime(left / rate * 1000L) else null
        val text = listOfNotNull("$pct%",
            if (paused) getString(R.string.fp_dl_paused) else getString(R.string.fp_dl_speed, formatSize(rate)),
            eta?.let { getString(R.string.fp_dl_time_left, it) }).joinToString(" · ")
        val b = baseBuilder()
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(if (paused) null else resources.getQuantityString(R.plurals.fp_dl_peer_count, peers, peers))
            .setProgress(100, pct, false)
        if (count > 1) b.setStyle(NotificationCompat.InboxStyle().also { st -> lines.take(5).forEach { st.addLine(it) }; st.setSummaryText(text) })
        val action = if (paused) ACTION_RESUME else ACTION_PAUSE
        val pi = PendingIntent.getService(this, if (paused) 3 else 2, Intent(this, TorrentService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        b.addAction(if (paused) R.drawable.ic_play else R.drawable.ic_pause,
            getString(if (paused) R.string.tr_resume_all else R.string.tr_pause_all), pi)
        return b.build()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
