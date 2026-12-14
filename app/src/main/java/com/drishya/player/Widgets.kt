package com.drishya.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.LruCache
import android.view.View
import android.widget.RemoteViews
import java.util.concurrent.Executors

/** Home-screen widgets (besides the music one, [NexWidget]): what they show and what their buttons do. */
object Widgets {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val thumbs = LruCache<String, Bitmap>(12)
    private const val PREFS = "widgets"
    @Volatile private var lastDownloads = 0L

    private fun flags() = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    private fun ids(c: Context, cls: Class<*>): IntArray = try {
        AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, cls))
    } catch (_: Exception) {
        IntArray(0)
    }

    private fun push(c: Context, cls: Class<*>, v: RemoteViews) {
        val ids = ids(c, cls)
        if (ids.isEmpty()) return
        try {
            AppWidgetManager.getInstance(c).updateAppWidget(ids, v)
        } catch (_: Exception) {
        }
    }

    /** Runs [build] off the main thread (it may read video frames), then sends the result to the widgets. */
    private fun later(c: Context, cls: Class<*>, build: (Context) -> RemoteViews) {
        val app = c.applicationContext
        if (ids(app, cls).isEmpty()) return
        worker.execute { runCatching { push(app, cls, build(app)) } }
    }

    fun refreshAll(c: Context) {
        continueWatching(c)
        downloads(c, force = true)
        paste(c)
        ready(c)
        main.post { remote(c) }
        NexWidget.update(c)
    }

    // ---------------------------------------------------------------- shared bits

    private fun open(c: Context, code: Int, i: Intent): PendingIntent =
        PendingIntent.getActivity(c, code, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags())

    private fun playIntent(c: Context, uri: Uri) = Intent(c, PlayerActivity::class.java)
        .setAction(Intent.ACTION_VIEW).setDataAndType(uri, "video/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    private fun downloadsIntent(c: Context) = Intent(c, MainActivity::class.java)
        .putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)

    private fun time(ms: Long): String {
        val s = ms / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        return if (h > 0) "${h} h ${m} min" else "${m.coerceAtLeast(1)} min"
    }

    /** A frame of the video, cropped to 16:10 with rounded corners, kept small for the launcher. */
    fun frame(c: Context, uri: Uri, atMs: Long, w: Int = 320, h: Int = 200, radius: Float = 26f): Bitmap? {
        val key = "$uri@${atMs / 60_000}@${w}x$h@$radius"
        thumbs.get(key)?.let { return it }
        val r = MediaMetadataRetriever()
        val raw = try {
            r.setDataSource(c, uri)
            r.getFrameAtTime(atMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: r.frameAtTime
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { r.release() }
        } ?: return null
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        cv.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), radius, radius, p)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val scale = maxOf(w.toFloat() / raw.width, h.toFloat() / raw.height)
        val dw = raw.width * scale
        val dh = raw.height * scale
        cv.drawBitmap(raw, null, RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), p)
        raw.recycle()
        thumbs.put(key, out)
        return out
    }

    // ---------------------------------------------------------------- 1 · Continue watching

    /** Called by the player whenever it saves a position. Songs are left out. */
    fun rememberLast(c: Context, uri: String, title: String, pos: Long, dur: Long, finished: Boolean) {
        val e = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (finished) e.remove("last_uri") else e.putString("last_uri", uri).putString("last_title", title)
            .putLong("last_pos", pos).putLong("last_dur", dur)
        e.apply()
        continueWatching(c)
        if (!finished) saveSplashFrame(c.applicationContext, uri, pos)
    }

    @Volatile private var splashKey = ""

    /** The splash screen shows the last video's frame, blurred; save it now so the splash opens instantly. */
    private fun saveSplashFrame(c: Context, uri: String, pos: Long) {
        val key = "$uri@${pos / 60_000}"
        if (key == splashKey) return
        splashKey = key
        worker.execute {
            runCatching {
                val bmp = frame(c, Uri.parse(uri), pos, 360, 640, 0f) ?: return@runCatching
                val f = java.io.File(c.filesDir, "splash_last.jpg")
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            }
        }
    }

    /** What the splash needs: title, position, length and the saved frame, if any. */
    data class Last(val uri: Uri, val title: String, val pos: Long, val dur: Long, val frame: java.io.File?)

    fun last(c: Context): Last? {
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val uri = p.getString("last_uri", null)?.let(Uri::parse) ?: return null
        val f = java.io.File(c.filesDir, "splash_last.jpg").takeIf { it.isFile }
        return Last(uri, PlaybackService.cleanTitle(p.getString("last_title", "") ?: ""), p.getLong("last_pos", 0L), p.getLong("last_dur", 0L), f)
    }

    fun resumeIntent(c: Context, uri: Uri) = playIntent(c, uri)

    fun continueWatching(c: Context) = later(c, ContinueWidget::class.java) { buildContinue(it) }

    fun buildContinue(c: Context): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_continue)
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val uri = p.getString("last_uri", null)?.let(Uri::parse)
        if (uri == null) {
            v.setTextViewText(R.id.wc_title, c.getString(R.string.wg_nothing))
            v.setTextViewText(R.id.wc_sub, c.getString(R.string.wg_nothing_sub))
            v.setViewVisibility(R.id.wc_resume, View.GONE)
            v.setViewVisibility(R.id.wc_bar, View.GONE)
            v.setImageViewResource(R.id.wc_thumb, R.drawable.ic_logo)
            v.setOnClickPendingIntent(R.id.wc_root, open(c, 40, Intent(c, MainActivity::class.java)))
            return v
        }
        val pos = p.getLong("last_pos", 0L)
        val dur = p.getLong("last_dur", 0L)
        v.setTextViewText(R.id.wc_title, PlaybackService.cleanTitle(p.getString("last_title", "") ?: ""))
        v.setTextViewText(R.id.wc_sub, if (dur > 0) c.getString(R.string.wg_left, time(dur - pos)) else "")
        v.setViewVisibility(R.id.wc_resume, View.VISIBLE)
        v.setViewVisibility(R.id.wc_bar, if (dur > 0) View.VISIBLE else View.GONE)
        if (dur > 0) v.setProgressBar(R.id.wc_bar, 1000, (pos * 1000 / dur).toInt(), false)
        val bmp = frame(c, uri, pos)
        if (bmp != null) v.setImageViewBitmap(R.id.wc_thumb, bmp) else v.setImageViewResource(R.id.wc_thumb, R.drawable.ic_logo)
        val go = open(c, 41, playIntent(c, uri))
        v.setOnClickPendingIntent(R.id.wc_root, go)
        v.setOnClickPendingIntent(R.id.wc_resume, go)
        return v
    }

    // ---------------------------------------------------------------- 3 · Downloads

    /** Torrent and link downloads together. Called every couple of seconds while downloading, so it is throttled. */
    fun downloads(c: Context, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastDownloads < 3000) return
        lastDownloads = now
        later(c, DownloadsWidget::class.java) { buildDownloads(it) }
    }

    fun buildDownloads(c: Context): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_downloads)
        var done = 0L
        var total = 0L
        var rate = 0L
        var files = 0
        val act = runCatching { TorrentEngine.active() }.getOrDefault(emptyList())
        val held = runCatching { TorrentEngine.pausedOnes() }.getOrDefault(emptyList())
        (act + held).forEach { h ->
            runCatching {
                val st = h.status()
                done += st.totalWantedDone()
                total += st.totalWanted()
                rate += st.downloadPayloadRate()
                files++
            }
        }
        var pctSum = if (total > 0) (done * 100.0 / total) * files else 0.0
        FetchService.listJobs(c).filter { it.state == FetchService.RUNNING }.forEach {
            pctSum += it.progress
            files++
        }
        v.setOnClickPendingIntent(R.id.wd_root, open(c, 30, downloadsIntent(c)))
        if (files == 0) {
            v.setProgressBar(R.id.wd_ring, 100, 0, false)
            v.setTextViewText(R.id.wd_pct, "0")
            v.setTextViewText(R.id.wd_files, c.getString(R.string.wg_dl_none))
            v.setTextViewText(R.id.wd_speed, c.getString(R.string.wg_dl_tap))
            return v
        }
        val pct = (pctSum / files).toInt().coerceIn(0, 100)
        v.setProgressBar(R.id.wd_ring, 100, pct, false)
        v.setTextViewText(R.id.wd_pct, "$pct%")
        v.setTextViewText(R.id.wd_files, c.getString(R.string.wg_dl_files, files))
        v.setTextViewText(R.id.wd_speed,
            if (act.isEmpty() && held.isNotEmpty()) c.getString(R.string.wg_dl_paused)
            else Formatter.formatShortFileSize(c, rate) + "/s")
        return v
    }

    // ---------------------------------------------------------------- 4 · Paste a link

    fun paste(c: Context) = later(c, PasteWidget::class.java) { buildPaste(it) }

    fun buildPaste(c: Context): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_paste)
        val go = open(c, 50, Intent(c, DownloaderActivity::class.java)
            .putExtra(DownloaderActivity.EXTRA_PASTE, true)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        v.setOnClickPendingIntent(R.id.wp_root, go)
        v.setOnClickPendingIntent(R.id.wp_go, go)
        return v
    }

    // ---------------------------------------------------------------- 5 · TV remote

    const val REMOTE_TOGGLE = "com.drishya.player.widget.TV_TOGGLE"
    const val REMOTE_REW = "com.drishya.player.widget.TV_REW"
    const val REMOTE_FWD = "com.drishya.player.widget.TV_FWD"
    const val REMOTE_VDOWN = "com.drishya.player.widget.TV_VDOWN"
    const val REMOTE_VUP = "com.drishya.player.widget.TV_VUP"

    private fun castSession(c: Context) = runCatching {
        Cast.context(c)?.sessionManager?.currentCastSession?.takeIf { it.isConnected }
    }.getOrNull()

    /** Cast lives on the main thread, so this one is built there. */
    fun remote(c: Context) {
        val app = c.applicationContext
        if (ids(app, RemoteWidget::class.java).isEmpty()) return
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post { remote(app) }; return }
        runCatching { push(app, RemoteWidget::class.java, buildRemote(app)) }
    }

    fun buildRemote(c: Context): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_remote)
        val s = castSession(c)
        val client = s?.remoteMediaClient
        v.setOnClickPendingIntent(R.id.wr_root, open(c, 60, Intent(c, MainActivity::class.java)))
        if (s == null || client == null) {
            v.setTextViewText(R.id.wr_device, c.getString(R.string.wg_tv_none))
            v.setTextViewText(R.id.wr_title, c.getString(R.string.wg_tv_none_sub))
            v.setViewVisibility(R.id.wr_dot, View.GONE)
            v.setViewVisibility(R.id.wr_controls, View.GONE)
            return v
        }
        v.setTextViewText(R.id.wr_device, s.castDevice?.friendlyName ?: "TV")
        v.setTextViewText(R.id.wr_title, client.mediaInfo?.metadata
            ?.getString(com.google.android.gms.cast.MediaMetadata.KEY_TITLE) ?: "")
        v.setViewVisibility(R.id.wr_dot, View.VISIBLE)
        v.setViewVisibility(R.id.wr_controls, View.VISIBLE)
        v.setImageViewResource(R.id.wr_play, if (client.isPlaying) R.drawable.ic_wg_pause else R.drawable.ic_wg_play)
        listOf(R.id.wr_play to REMOTE_TOGGLE, R.id.wr_rew to REMOTE_REW, R.id.wr_fwd to REMOTE_FWD,
            R.id.wr_vdown to REMOTE_VDOWN, R.id.wr_vup to REMOTE_VUP).forEachIndexed { i, (id, action) ->
            v.setOnClickPendingIntent(id, PendingIntent.getBroadcast(c, 61 + i,
                Intent(c, RemoteWidget::class.java).setAction(action), flags()))
        }
        return v
    }

    fun remoteAction(c: Context, action: String) {
        val s = castSession(c) ?: return remote(c)
        val client = s.remoteMediaClient ?: return remote(c)
        runCatching {
            when (action) {
                REMOTE_TOGGLE -> client.togglePlayback()
                REMOTE_REW, REMOTE_FWD -> {
                    val to = (client.approximateStreamPosition + if (action == REMOTE_FWD) 10_000 else -10_000).coerceAtLeast(0)
                    client.seek(com.google.android.gms.cast.MediaSeekOptions.Builder().setPosition(to).build())
                }
                REMOTE_VDOWN -> s.volume = (s.volume - 0.1).coerceIn(0.0, 1.0)
                REMOTE_VUP -> s.volume = (s.volume + 0.1).coerceIn(0.0, 1.0)
            }
        }
        main.postDelayed({ remote(c) }, 700)
    }

    // ---------------------------------------------------------------- 6 · Ready to watch

    private data class Ready(val name: String, val uri: Uri, val at: Long, val size: Long)

    fun ready(c: Context) = later(c, ReadyWidget::class.java) { buildReady(it) }

    fun buildReady(c: Context): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_ready)
        val list = (TorrentEngine.published(c).map { Ready(it.name, it.uri, it.at, it.size) } +
            FetchService.listJobs(c).filter { it.state == FetchService.DONE && it.uri != null }
                .map { Ready(it.name, it.uri!!, it.id.substringBefore('_').toLongOrNull() ?: 0L, 0L) })
            .filter { r -> runCatching { c.contentResolver.openFileDescriptor(r.uri, "r")?.close(); true }.getOrDefault(false) }
            .sortedByDescending { it.at }
        v.setOnClickPendingIntent(R.id.wy_root, open(c, 70, downloadsIntent(c)))
        val fresh = list.count { System.currentTimeMillis() - it.at < DateUtils.DAY_IN_MILLIS }
        v.setTextViewText(R.id.wy_count, if (fresh > 0) c.getString(R.string.wg_new, fresh) else "")
        v.setViewVisibility(R.id.wy_empty, if (list.isEmpty()) View.VISIBLE else View.GONE)
        val rows = listOf(
            arrayOf(R.id.wy_row1, R.id.wy_thumb1, R.id.wy_title1, R.id.wy_sub1, R.id.wy_play1),
            arrayOf(R.id.wy_row2, R.id.wy_thumb2, R.id.wy_title2, R.id.wy_sub2, R.id.wy_play2),
        )
        rows.forEachIndexed { i, (row, thumb, title, sub, play) ->
            val r = list.getOrNull(i)
            if (r == null) {
                // keep the second line's space when there is one, so the first row doesn't stretch
                v.setViewVisibility(row, if (list.isEmpty()) View.GONE else View.INVISIBLE)
                return@forEachIndexed
            }
            v.setViewVisibility(row, View.VISIBLE)
            v.setTextViewText(title, PlaybackService.cleanTitle(r.name))
            val ago = if (r.at > 0) DateUtils.getRelativeTimeSpanString(r.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString() else ""
            v.setTextViewText(sub, listOfNotNull(
                ago.takeIf { it.isNotBlank() }?.let { c.getString(R.string.wg_ago, it) },
                if (r.size > 0) Formatter.formatShortFileSize(c, r.size) else null,
            ).joinToString(" · "))
            val bmp = frame(c, r.uri, 20_000, 192, 120, 20f)
            if (bmp != null) v.setImageViewBitmap(thumb, bmp) else v.setImageViewResource(thumb, R.drawable.ic_logo)
            val go = open(c, 71 + i, playIntent(c, r.uri))
            v.setOnClickPendingIntent(row, go)
            v.setOnClickPendingIntent(play, go)
        }
        return v
    }
}

class ContinueWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = Widgets.continueWatching(c)
}

class DownloadsWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = Widgets.downloads(c, force = true)
}

class PasteWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = Widgets.paste(c)
}

class ReadyWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = Widgets.ready(c)
}

class RemoteWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = Widgets.remote(c)

    override fun onReceive(c: Context, intent: Intent) {
        super.onReceive(c, intent)
        val a = intent.action ?: return
        if (a.startsWith("com.drishya.player.widget.TV_")) Widgets.remoteAction(c, a)
    }
}
