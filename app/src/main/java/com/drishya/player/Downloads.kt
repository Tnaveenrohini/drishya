package com.drishya.player

import android.app.DownloadManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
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
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.media3.common.MediaItem
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Gallery lo kanipinchela Movies / Pictures lo file save. */
object Saver {
    /** Returns saved content uri (or file uri on old phones), null on failure. */
    fun save(c: Context, name: String, mime: String, folder: String, open: () -> InputStream): Uri? = try {
        val isVideo = mime.startsWith("video")
        val isAudio = mime.startsWith("audio")
        val base = when {
            isVideo -> Environment.DIRECTORY_MOVIES
            isAudio -> Environment.DIRECTORY_MUSIC
            else -> Environment.DIRECTORY_PICTURES
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val collection = when {
                isVideo -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                isAudio -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                else -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$base/$folder")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val dest = c.contentResolver.insert(collection, values)!!
            c.contentResolver.openOutputStream(dest)!!.use { o -> open().use { it.copyTo(o) } }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            c.contentResolver.update(dest, values, null, null)
            dest
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(base), folder)
            dir.mkdirs()
            val f = File(dir, name)
            f.outputStream().use { o -> open().use { it.copyTo(o) } }
            MediaScannerConnection.scanFile(c, arrayOf(f.absolutePath), arrayOf(mime), null)
            Uri.fromFile(f)
        }
    } catch (_: Exception) {
        null
    }

    /** A subtitle file beside the videos; Android 10 lets apps put it only in Download. True when it is saved. */
    fun saveSubtitle(c: Context, file: File, folder: String): Boolean {
        if (Build.VERSION.SDK_INT < 29) return runCatching {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), folder)
            dir.mkdirs()
            file.copyTo(File(dir, file.name), overwrite = true)
            true
        }.getOrDefault(false)
        val ext = file.extension.lowercase()
        val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: when (ext) {
            "srt" -> "application/x-subrip"
            "vtt" -> "text/vtt"
            else -> "text/x-ssa"
        }
        val places = if (Build.VERSION.SDK_INT >= 30) listOf(Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_DOWNLOADS)
        else listOf(Environment.DIRECTORY_DOWNLOADS)
        return places.any { place ->
            val collection = if (place == Environment.DIRECTORY_MOVIES) MediaStore.Files.getContentUri("external")
            else MediaStore.Downloads.EXTERNAL_CONTENT_URI
            var made: Uri? = null
            runCatching {
                val dest = c.contentResolver.insert(collection, ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "$place/$folder")
                })!!
                made = dest
                c.contentResolver.openOutputStream(dest)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
                true
            }.getOrElse { made?.let { u -> runCatching { c.contentResolver.delete(u, null, null) } }; false }
        }
    }

    fun safeName(raw: String, ext: String): String {
        var n = raw.substringBefore('?').substringAfterLast('/').ifBlank { "video" }
        n = Uri.decode(n).replace(Regex("[\\\\/:*?\"<>|]"), "_").take(80)
        if (!n.contains('.')) n += ext
        return n
    }
}

/** Link nunchi telusukunna video vivaralu. */
data class LinkInfo(
    val url: String,
    val name: String,
    val mime: String,
    val size: Long,
    val hls: Boolean,
    val qualities: List<Pair<String, String>>, // label to download URL
    val playUrl: String? = null,
    val thumbnailUrl: String? = null,
)

object LinkProbe {
    private val videoExt = listOf(".mp4", ".mkv", ".webm", ".mov", ".3gp", ".m4v", ".avi", ".ts", ".flv")

    /** Background thread lo call cheyyali. Direct video / HLS kaakapothe null. */
    fun probe(raw: String): LinkInfo? {
        // Most sites serve the same file over https; the ones that do not are asked the way the link says.
        val link = raw.trim()
        if (link.startsWith("http://", true)) return probeAt("https://" + link.drop(7)) ?: probeAt("http://" + link.drop(7))
        return if (link.startsWith("https://", true)) probeAt("https://" + link.drop(8)) else null
    }

    private fun probeAt(url: String): LinkInfo? {
        val lower = url.lowercase().substringBefore('?')
        if (lower.endsWith(".m3u8")) return hls(url)
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12_000
                readTimeout = 12_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "LotusPlay/2 (Android)")
                setRequestProperty("Range", "bytes=0-0")
            }
            if (conn.responseCode !in 200..299) return null
            val type = (conn.contentType ?: "").lowercase()
            val finalUrl = conn.url.toString()
            if (type.contains("mpegurl")) return hls(finalUrl)
            val isVideo = type.startsWith("video/") ||
                videoExt.any { finalUrl.lowercase().substringBefore('?').endsWith(it) } ||
                (type.contains("octet-stream") && videoExt.any { lower.endsWith(it) })
            if (!isVideo) return null
            val disp = conn.getHeaderField("Content-Disposition") ?: ""
            val fromDisp = Regex("filename\\*?=(?:UTF-8'')?\"?([^\";]+)").find(disp)?.groupValues?.get(1)
            val ext = when {
                type.contains("webm") -> ".webm"
                type.contains("matroska") -> ".mkv"
                else -> ".mp4"
            }
            val name = Saver.safeName(fromDisp ?: finalUrl, ext)
            val total = conn.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull()
                ?: conn.contentLengthLong
            return LinkInfo(finalUrl, name, if (type.startsWith("video/")) type.substringBefore(';') else "video/mp4",
                total, false, listOf("Original" to finalUrl))
        } catch (_: Exception) {
            return null
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    private fun hls(url: String): LinkInfo? = try {
        val text = (URL(url).openConnection() as HttpURLConnection).run {
            connectTimeout = 12_000
            readTimeout = 12_000
            setRequestProperty("User-Agent", "LotusPlay/2 (Android)")
            inputStream.bufferedReader().use { it.readText() }
        }
        if (!text.contains("#EXTM3U")) null else {
            val name = Saver.safeName(url.substringBeforeLast(".m3u8"), ".mp4").let {
                if (it.endsWith(".mp4")) it else "$it.mp4"
            }
            val altAudio = text.contains("#EXT-X-MEDIA:TYPE=AUDIO")
            val lines = text.lines()
            val variants = ArrayList<Pair<Int, String>>()
            lines.forEachIndexed { i, l ->
                if (l.startsWith("#EXT-X-STREAM-INF")) {
                    val h = Regex("RESOLUTION=\\d+x(\\d+)").find(l)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    val next = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                    if (next != null) variants += h to URL(URL(url), next.trim()).toString()
                }
            }
            val q = if (variants.isEmpty() || altAudio) listOf("Best" to url)
            else variants.filter { it.first > 0 }.sortedByDescending { it.first }
                .distinctBy { it.first }.map { "${it.first}P" to it.second }.ifEmpty { listOf("Best" to url) }
            LinkInfo(url, name, "video/mp4", -1, true, q)
        }
    } catch (_: Exception) {
        null
    }
}

// Preserve query parameters: different signed URLs, qualities, or assets aren't interchangeable.
private fun sourceKey(url: String): String = MessageDigest.getInstance("SHA-256")
    .digest(url.substringBefore('#').toByteArray(Charsets.UTF_8))
    .joinToString("") { "%02x".format(it) }

private fun stillReadable(c: Context, uri: Uri?): Boolean = uri != null &&
    runCatching { c.contentResolver.openFileDescriptor(uri, "r")?.use { true } == true }
        .getOrDefault(false)

enum class DownloadStart { STARTED, QUEUED, SAVED }

/** Mana downloads list (system DownloadManager ids + HLS jobs). */
/** Where a link download came from (Instagram, Facebook, X, Threads or a plain web link) and its quality, by file name. */
object DownloadTags {
    private fun prefs(c: Context) = c.getSharedPreferences("download_tags", Context.MODE_PRIVATE)

    fun site(url: String): String {
        val host = runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("").removePrefix("www.").removePrefix("m.")
        return when {
            host.endsWith("instagram.com") || host.endsWith("cdninstagram.com") -> "Instagram"
            host.endsWith("facebook.com") || host == "fb.watch" || host.endsWith("fbcdn.net") -> "Facebook"
            host.endsWith("threads.net") || host.endsWith("threads.com") -> "Threads"
            host == "x.com" || host.endsWith(".x.com") || host.endsWith("twitter.com") || host.endsWith("twimg.com") -> "X"
            else -> "Web Link"
        }
    }

    /** Dot colour for each site, next to its name (no logos). */
    fun colour(site: String): Int = when (site) {
        "Instagram" -> 0xFFE1306C.toInt()
        "Facebook" -> 0xFF1877F2.toInt()
        "X" -> 0xFFE7E9EA.toInt()
        "Threads" -> 0xFFB9B9B9.toInt()
        else -> 0xFF4ADE80.toInt()
    }

    fun put(c: Context, name: String, site: String, quality: String) {
        prefs(c).edit().putString(name, "$site|$quality").apply()
    }

    /** Site and quality ("1080p", "Original"…) saved for this file name, or null. */
    fun get(c: Context, name: String): Pair<String, String>? =
        prefs(c).getString(name, null)?.split('|')?.takeIf { it.size == 2 }?.let { it[0] to it[1] }

    fun line(c: Context, name: String): String? = get(c, name)?.let { (s, q) -> "$s · $q" }
}

object DownloadStore {
    private fun prefs(c: Context) = c.getSharedPreferences("downloads", Context.MODE_PRIVATE)

    fun ids(c: Context): List<Long> =
        prefs(c).getString("ids", "")!!.split(',').mapNotNull { it.toLongOrNull() }

    fun add(c: Context, id: Long) {
        prefs(c).edit().putString("ids", (listOf(id) + ids(c)).distinct().take(50).joinToString(",")).apply()
    }

    fun remove(c: Context, id: Long) {
        prefs(c).edit().putString("ids", ids(c).filter { it != id }.joinToString(",")).apply()
    }

    /** Direct mp4 lanti files: Android DownloadManager (notification, background, resume). */
    @Synchronized
    fun startDirect(c: Context, info: LinkInfo): DownloadStart {
        val dm = c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val key = sourceKey(info.url)
        // Query our full DownloadManager history, including entries before this update
        // and entries that have dropped out of the visible list.
        dm.query(DownloadManager.Query())?.use { cur ->
            val idCol = cur.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
            val urlCol = cur.getColumnIndexOrThrow(DownloadManager.COLUMN_URI)
            val statusCol = cur.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
            while (cur.moveToNext()) {
                if (cur.getString(urlCol)?.let(::sourceKey) != key) continue
                val id = cur.getLong(idCol)
                when (cur.getInt(statusCol)) {
                    DownloadManager.STATUS_SUCCESSFUL -> if (stillReadable(c, dm.getUriForDownloadedFile(id))) {
                        add(c, id)
                        return DownloadStart.SAVED
                    }
                    DownloadManager.STATUS_PAUSED, DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING -> {
                        add(c, id)
                        return DownloadStart.QUEUED
                    }
                }
            }
        }
        val req = DownloadManager.Request(Uri.parse(info.url))
            .setTitle(info.name)
            .setDescription(DownloadTags.line(c, info.name)?.let { "Filmi Play · $it" } ?: "Filmi Play")
            .setMimeType(info.mime)
            .setAllowedOverMetered(!WifiOnly.on(c))
            .addRequestHeader("User-Agent", "LotusPlay/2 (Android)")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_MOVIES, "Filmi Play/${info.name}")
        val id = dm.enqueue(req)
        add(c, id)
        return DownloadStart.STARTED
    }
}

/** HLS (.m3u8) ni MP4 ga maarchi save chese foreground service. */
class FetchService : Service() {

    /** Android 15+: data-sync services get ~6 hours; stop cleanly instead of crashing. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        android.util.Log.w("NexService", "Foreground time limit reached, stopping")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    data class Job(
        val id: String,
        val name: String,
        @Volatile var progress: Int = 0,
        @Volatile var state: Int = RUNNING,
        val uri: Uri? = null,
        val source: String = "",
    )

    companion object {
        const val RUNNING = 0
        const val DONE = 1
        const val FAILED = 2
        const val EXTRA_URL = "url"
        const val EXTRA_NAME = "name"
        private const val CHANNEL = "downloads"
        private const val NOTIF_ID = 4501
        private val jobs = ConcurrentHashMap<String, Job>()

        private fun completedDownloads(c: Context) =
            c.getSharedPreferences("hls_downloads", Context.MODE_PRIVATE)

        fun listJobs(c: Context): List<Job> {
            val completed = completedDownloads(c).all.mapNotNull { (id, value) ->
                val entry = (value as? String)?.let { runCatching { JSONObject(it) }.getOrNull() }
                    ?: return@mapNotNull null
                val uri = entry.optString("uri")
                if (uri.isBlank()) return@mapNotNull null
                Job(id, entry.optString("name"), progress = 100, state = DONE, uri = Uri.parse(uri),
                    source = entry.optString("source"))
            }
            return (jobs.values + completed).sortedByDescending { it.id }
        }

        fun existing(c: Context, url: String): DownloadStart? {
            val key = sourceKey(url)
            if (jobs.values.any { it.source == key && it.state == RUNNING }) return DownloadStart.QUEUED
            return if (listJobs(c).any { it.source == key && it.state == DONE && stillReadable(c, it.uri) }) {
                DownloadStart.SAVED
            } else null
        }

        fun removeJob(c: Context, id: String) {
            completedDownloads(c).edit().remove(id).apply()
            jobs.remove(id)
            running?.stopJob(id)
        }

        /** The live service, so a removed download really stops. */
        @Volatile private var running: FetchService? = null
    }

    /** Main thread. Waiting in line, being made, or being copied into Movies: none of them may finish after this. */
    private fun stopJob(id: String) {
        queue.removeAll { it.first.id == id }
        val (job, t) = current ?: return
        if (job.id != id) return
        handler.removeCallbacks(poll)
        t.cancel()
        File(cacheDir, "fetch_${job.id}.mp4").delete()
        current = null
        next()
    }

    private val handler = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<Pair<Job, String>>()
    private var current: Pair<Job, Transformer>? = null
    private var currentUrl = ""
    private var saving = false // the finished file is being copied into Movies
    private val holder = ProgressHolder()

    /** "Wi-Fi only": on mobile data the running job goes back to the front of the queue and starts again on Wi-Fi. */
    private val network: () -> Unit = { onNetwork() }

    private fun onNetwork() {
        val (job, t) = current ?: (null to null)
        if (WifiOnly.blocked(this)) {
            if (job != null && t != null) {
                handler.removeCallbacks(poll)
                t.cancel()
                File(cacheDir, "fetch_${job.id}.mp4").delete()
                job.progress = 0
                queue.addFirst(job to currentUrl)
                current = null
                next()
            }
        } else if (current == null && !saving && queue.isNotEmpty()) next()
    }

    override fun onCreate() {
        super.onCreate()
        running = this
        WifiOnly.watch(this, network)
    }

    private val poll: Runnable = object : Runnable {
        override fun run() {
            val (job, t) = current ?: return
            if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                job.progress = holder.progress
                notifyProgress(job)
            }
            handler.postDelayed(this, 800)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val url = intent?.getStringExtra(EXTRA_URL)
        val name = intent?.getStringExtra(EXTRA_NAME) ?: "video.mp4"
        createChannel()
        val first = notification(getString(R.string.dl_preparing), 0, true)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, first)
        }
        if (url != null && existing(this, url) == null) {
            val job = Job("${System.currentTimeMillis()}_${UUID.randomUUID()}", name, source = sourceKey(url))
            jobs[job.id] = job
            queue.addLast(job to url)
        }
        if (current == null && !saving) next()
        return START_NOT_STICKY
    }

    private fun next() {
        if (queue.isNotEmpty() && WifiOnly.blocked(this)) {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(getString(R.string.dl_wait_wifi), 0, true))
            return
        }
        val item = queue.removeFirstOrNull()
        if (item == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val (job, url) = item
        val out = File(cacheDir, "fetch_${job.id}.mp4")
        val t = MediaExport.transformer(this)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    handler.removeCallbacks(poll)
                    current = null
                    saving = true
                    Thread {
                        val uri = Saver.save(applicationContext, job.name, "video/mp4", "Filmi Play") { out.inputStream() }
                        out.delete()
                        handler.post { saved(uri) }
                    }.start()
                }

                private fun saved(uri: Uri?) {
                    saving = false
                    if (!jobs.containsKey(job.id)) { // removed while it was being copied
                        if (uri != null) runCatching {
                            if (uri.scheme == "file") File(uri.path!!).delete() else contentResolver.delete(uri, null, null)
                        }
                        next()
                        return
                    }
                    job.progress = 100
                    if (uri != null) {
                        val entry = JSONObject().put("name", job.name).put("uri", uri.toString())
                            .put("source", job.source)
                        completedDownloads(this@FetchService).edit().putString(job.id, entry.toString()).apply()
                        jobs.remove(job.id)
                    }
                    job.state = if (uri != null) DONE else FAILED
                    finishNotice(job)
                    next()
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    handler.removeCallbacks(poll)
                    out.delete()
                    job.state = FAILED
                    finishNotice(job)
                    current = null
                    next()
                }
            })
            .build()
        current = job to t
        currentUrl = url
        try {
            t.start(EditedMediaItem.Builder(MediaItem.fromUri(url)).build(), out.absolutePath)
            handler.postDelayed(poll, 800)
        } catch (_: Exception) {
            job.state = FAILED
            current = null
            next()
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, getString(R.string.downloader), NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
    }

    private fun openIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, DownloaderActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun notification(text: String, progress: Int, indeterminate: Boolean): Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_n_download)
            .setContentTitle(getString(R.string.downloader))
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progress, indeterminate)
            .setContentIntent(openIntent())
            .build()

    private fun notifyProgress(job: Job) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIF_ID, notification(listOfNotNull(job.name, DownloadTags.line(this, job.name), "${job.progress}%").joinToString(" · "), job.progress, false))
        Widgets.downloads(this)
    }

    private fun finishNotice(job: Job) {
        Widgets.downloads(this, force = true)
        if (job.state == DONE) Widgets.ready(this)
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_n_download)
            .setContentTitle(job.name)
            .setContentText(getString(if (job.state == DONE) R.string.dl_done else R.string.dl_failed))
            .setAutoCancel(true)
            .setContentIntent(openIntent())
            .build()
        getSystemService(NotificationManager::class.java).notify(job.id.hashCode(), n)
    }

    override fun onDestroy() {
        WifiOnly.unwatch(network)
        if (running === this) running = null
        handler.removeCallbacksAndMessages(null)
        current?.let { (job, transformer) ->
            transformer.cancel()
            jobs.remove(job.id)
            File(cacheDir, "fetch_${job.id}.mp4").delete()
        }
        queue.forEach { (job, _) -> jobs.remove(job.id) }
        queue.clear()
        super.onDestroy()
    }
}
