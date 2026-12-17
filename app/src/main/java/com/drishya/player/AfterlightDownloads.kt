package com.drishya.player

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.recyclerview.widget.RecyclerView
import org.libtorrent4j.TorrentFlags

/** Overview is passive. Opening it never starts the torrent session or changes network preferences. */
internal class AfterlightDownloads(
    private val openQueue: () -> Unit,
    private val openLinks: () -> Unit,
    private val play: (Uri) -> Unit,
    private val network: List<Row>,
    private val servers: List<Row>,
    private val submit: (String) -> Unit = {},
    private val watch: (String) -> Unit = {},
) {
    /** 0 = In progress, 1 = Done (the design's two tabs). */
    private var seg = 0

    fun adapters(c: Context): RecyclerView.Adapter<*> = androidx.recyclerview.widget.ConcatAdapter(
        Block(card = false) { col -> heading(c, col) },
        Block(card = false, live = true, side = 16) { col -> DownloadsLook.hero(c, col, jobs(c).map { it.look() }, openQueue) },
        Block { col -> DownloadsLook.addBox(c, col, submit, openQueue) },
        Block(card = false, live = true, side = 16) { col -> lists(c, col) },
        Block(card = false, side = 16) { col -> DownloadsLook.storage(c, col, jobs(c).filter { it.ready != null }.sumOf { it.size }) },
    )

    private fun lists(c: Context, col: LinearLayout) {
        val all = jobs(c)
        if (all.isEmpty()) { DownloadsLook.empty(c, col); return }
        DownloadsLook.inProgress(c, col, all.filter { it.ready == null }.map { it.look() }, openQueue, openLinks, watch)
        DownloadsLook.ready(c, col, all.filter { it.ready != null }.map { it.look() }, play) { col.removeAllViews(); lists(c, col) }
    }

    private fun Job.look() = DownloadsLook.Item(name, progress, down, left, paused, ready, toggle, torrent, peers, size, hash)

    private fun heading(c: Context, col: LinearLayout) {
        col.addView(Afterlight.text(c, c.getString(R.string.chip_downloads), 26f, UiColors.text(c), true))
        col.addView(Afterlight.text(c, c.getString(R.string.fp_dl_saved_to), 13f, UiColors.muted(c)).apply {
            setPadding(0, Afterlight.dp(c, 2), 0, 0)
        })
    }

    /** "Add a download": paste a link or magnet, then Download. */
    private fun addBox(c: Context, col: LinearLayout) {
        val dp = { n: Int -> Afterlight.dp(c, n) }
        col.addView(Afterlight.text(c, c.getString(R.string.fp_dl_add), 13f, UiColors.text(c), true).apply {
            setPadding(dp(4), 0, 0, dp(8))
        })
        val field = android.widget.EditText(c).apply {
            hint = c.getString(R.string.fp_dl_paste_hint)
            textSize = 14f
            setTextColor(UiColors.text(c)); setHintTextColor(UiColors.muted(c))
            background = null; maxLines = 1; isSingleLine = true
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        val box = LinearLayout(c).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(6), 0)
            background = Afterlight.shape(c, UiColors.background(c), 14, UiColors.line(c))
        }
        box.addView(android.widget.ImageView(c).apply {
            setImageResource(R.drawable.ic_link)
            imageTintList = android.content.res.ColorStateList.valueOf(UiColors.muted(c))
        }, LinearLayout.LayoutParams(dp(18), dp(18)))
        box.addView(field, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(8) })
        box.addView(Afterlight.text(c, c.getString(R.string.fp_dl_paste), 13f, UiColors.text(c), true).apply {
            gravity = android.view.Gravity.CENTER
            setPadding(dp(12), 0, dp(12), 0)
            background = Afterlight.shape(c, UiColors.surface2(c), 10, UiColors.line(c))
            isFocusable = true
            setOnClickListener {
                val clip = c.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip
                clip?.getItemAt(0)?.coerceToText(c)?.let { field.setText(it) }
            }
        }, LinearLayout.LayoutParams(-2, dp(36)))
        col.addView(box, LinearLayout.LayoutParams(-1, dp(48)))
        col.addView(Afterlight.text(c, c.getString(R.string.fp_dl_go), 15f, UiColors.onAccent(c), true).apply {
            gravity = android.view.Gravity.CENTER
            background = Afterlight.shape(c, UiColors.accent(c), 24)
            isFocusable = true
            setOnClickListener {
                val text = field.text.toString().trim()
                if (text.isNotEmpty()) { submit(text); field.setText("") }
            }
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(10) })
    }

    private fun tabsAndList(c: Context, col: LinearLayout) {
        val dp = { n: Int -> Afterlight.dp(c, n) }
        val all = jobs(c)
        val running = all.filter { it.ready == null }
        val done = all.filter { it.ready != null }
        val tabs = LinearLayout(c).apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = Afterlight.shape(c, UiColors.surface(c), 14)
        }
        listOf(c.getString(R.string.fp_dl_in_progress, running.size), c.getString(R.string.fp_dl_done_count, done.size)).forEachIndexed { i, label ->
            val on = i == seg
            tabs.addView(Afterlight.text(c, label, 14f, if (on) UiColors.onAccent(c) else UiColors.text(c), true).apply {
                gravity = android.view.Gravity.CENTER
                background = if (on) Afterlight.shape(c, UiColors.accent(c), 10) else null
                isFocusable = true
                setOnClickListener { seg = i; col.removeAllViews(); tabsAndList(c, col) }
            }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { if (i == 1) marginStart = dp(4) })
        }
        col.addView(tabs, LinearLayout.LayoutParams(-1, -2))
        val list = if (seg == 0) running else done
        if (list.isEmpty()) {
            col.addView(Afterlight.text(c, c.getString(if (seg == 0) R.string.fp_dl_none_running else R.string.fp_dl_none_done), 13f, UiColors.muted(c)).apply {
                setPadding(dp(4), dp(16), dp(4), dp(8))
            })
            return
        }
        list.forEach { job ->
            val card = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = Afterlight.shape(c, UiColors.surface(c), 18, UiColors.line(c))
            }
            if (job.ready == null) card.setOnClickListener { if (job.torrent) openQueue() else openLinks() }
            val row = LinearLayout(c).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
            row.addView(android.widget.ImageView(c).apply {
                setImageResource(if (job.torrent) R.drawable.ic_magnet else if (job.ready != null) R.drawable.ic_play else R.drawable.ic_link)
                imageTintList = android.content.res.ColorStateList.valueOf(UiColors.text(c))
                background = Afterlight.shape(c, UiColors.surface2(c), 10)
                setPadding(dp(25), dp(12), dp(25), dp(12))
            }, LinearLayout.LayoutParams(dp(72), dp(44)))
            val words = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            words.addView(Afterlight.text(c, job.name, 14f, UiColors.text(c), true).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            words.addView(Afterlight.text(c, c.getString(if (job.torrent) R.string.afterlight_torrent else R.string.fp_dl_kind_link), 12f, UiColors.muted(c)))
            row.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
            val uri = job.ready
            val action = when {
                uri != null -> Triple(R.drawable.ic_play, R.string.play) { play(uri) }
                job.toggle != null -> Triple(if (job.paused) R.drawable.ic_play else R.drawable.ic_pause,
                    if (job.paused) R.string.resume else R.string.afterlight_pause) { job.toggle.invoke() }
                else -> null
            }
            action?.let { (icon, label, run) ->
                row.addView(android.widget.ImageView(c).apply {
                    setImageResource(icon)
                    contentDescription = c.getString(label)
                    val playStyle = uri != null
                    imageTintList = android.content.res.ColorStateList.valueOf(if (playStyle) UiColors.accent(c) else UiColors.text(c))
                    background = Afterlight.shape(c, if (playStyle) androidx.core.graphics.ColorUtils.setAlphaComponent(UiColors.accent(c), 0x29) else UiColors.surface2(c), 22)
                    setPadding(dp(13), dp(13), dp(13), dp(13))
                    isFocusable = true
                    setOnClickListener { run() }
                }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(8) })
            }
            card.addView(row)
            if (uri == null) {
                card.addView(ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100; progress = job.progress
                    progressTintList = android.content.res.ColorStateList.valueOf(if (job.paused) UiColors.muted(c) else UiColors.accent(c))
                    progressBackgroundTintList = android.content.res.ColorStateList.valueOf(UiColors.line(c))
                }, LinearLayout.LayoutParams(-1, dp(6)).apply { topMargin = dp(10) })
                val foot = LinearLayout(c)
                foot.addView(Afterlight.text(c, "${job.progress}%", 12f, UiColors.muted(c)), LinearLayout.LayoutParams(0, -2, 1f))
                foot.addView(Afterlight.text(c, when {
                    job.paused -> c.getString(R.string.fp_dl_paused)
                    job.down > 0 && job.left > 0 -> c.getString(R.string.afterlight_eta,
                        Formatter.formatShortFileSize(c, job.down), formatTime(job.left / job.down * 1000L))
                    else -> ""
                }, 12f, UiColors.muted(c)))
                card.addView(foot, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            }
            col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
    }

    private data class Job(val name: String, val progress: Int, val down: Long = 0, val up: Long = 0,
                           val left: Long = 0, val paused: Boolean = false, val ready: Uri? = null,
                           val toggle: (() -> Unit)? = null, val torrent: Boolean = false,
                           val peers: Int = 0, val size: Long = 0, val hash: String = "")

    private fun jobs(c: Context): List<Job> {
        val torrent = TorrentEngine.handles.mapNotNull { h ->
            runCatching {
                if (!h.isValid) return@runCatching null
                val st = h.status()
                if (TorrentEngine.isReady(h, st)) {
                    // Finished before this version: move it into Movies/Filmi Play now.
                    TorrentEngine.publish(h)
                    val f = TorrentEngine.mainMedia(h)?.takeIf { it.exists() } ?: return@runCatching null
                    Job(f.name, 100, ready = Uri.fromFile(f), torrent = true, size = f.length())
                } else {
                    val paused = st.flags().and_(TorrentFlags.PAUSED).to_int() != 0
                    // Same name the Downloader shows: the torrent's own name, cleaned of site tags
                    val label = TorrentText.clean((runCatching { h.name }.getOrNull()?.takeIf { it.isNotBlank() })
                        ?: st.name().ifBlank { "Torrent" })
                    Job(label, (st.progress() * 100).toInt().coerceIn(0, 99),
                        st.downloadPayloadRate().toLong(), st.uploadPayloadRate().toLong(),
                        (st.totalWanted() - st.totalWantedDone()).coerceAtLeast(0L), paused, torrent = true,
                        peers = st.numPeers(), size = st.totalWanted(),
                        hash = runCatching { h.infoHash().toHex() }.getOrDefault(""),
                        toggle = {
                            runCatching {
                                if (h.status().flags().and_(TorrentFlags.PAUSED).to_int() != 0) {
                                    h.setFlags(TorrentFlags.AUTO_MANAGED); h.resume()
                                } else { h.unsetFlags(TorrentFlags.AUTO_MANAGED); h.pause() }
                            }
                        })
                }
            }.getOrNull()
        }
        val streams = FetchService.listJobs(c).mapNotNull { job ->
            when (job.state) {
                FetchService.RUNNING -> Job(job.name, job.progress)
                FetchService.DONE -> job.uri?.let { Job(job.name, 100, ready = it) }
                else -> null
            }
        }
        val manager = c.getSystemService(DownloadManager::class.java)
        val ids = DownloadStore.ids(c)
        val direct = mutableListOf<Job>()
        if (manager != null && ids.isNotEmpty()) runCatching {
            manager.query(DownloadManager.Query().setFilterById(*ids.toLongArray()))?.use { cur ->
                while (cur.moveToNext()) {
                    val name = cur.getString(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)).orEmpty()
                    val state = cur.getInt(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    if (state == DownloadManager.STATUS_FAILED) continue
                    if (state == DownloadManager.STATUS_SUCCESSFUL) {
                        val id = cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
                        manager.getUriForDownloadedFile(id)?.let { direct += Job(name, 100, ready = it) }
                    } else {
                        val got = cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        val total = cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                        direct += Job(name, if (total > 0) (100.0 * got / total).toInt().coerceIn(0, 99) else 0,
                            paused = state == DownloadManager.STATUS_PAUSED)
                    }
                }
            }
        }
        // Finished torrents that were moved into Movies/Filmi Play (newest first); gone ones drop out.
        val moved = TorrentEngine.published(c).sortedByDescending { it.at }.mapNotNull { p ->
            val alive = runCatching { c.contentResolver.openAssetFileDescriptor(p.uri, "r")?.use { true } }.getOrNull() == true
            if (!alive) { TorrentEngine.forgetPublished(c, p.hex); null }
            else Job(p.name, 100, ready = p.uri, torrent = true, size = p.size)
        }
        return (torrent + moved + streams + direct).distinctBy { it.ready?.toString() ?: "${it.name}:${it.progress}" }
    }

    private fun overview(c: Context, col: LinearLayout) {
        val all = jobs(c)
        val active = all.filter { it.ready == null && !it.paused }
        col.background = Afterlight.gradient(c, UiColors.surface2(c), UiColors.surface(c), 22)
        col.addView(Afterlight.text(c, c.getString(R.string.afterlight_transfer).uppercase(), 11f, UiColors.accent(c), true))
        col.addView(Afterlight.text(c, c.getString(R.string.afterlight_active, active.size, all.count { it.ready != null }),
            22f, UiColors.text(c), true))
        col.addView(Afterlight.text(c, c.getString(R.string.afterlight_rates,
            Formatter.formatShortFileSize(c, active.sumOf { it.down }),
            Formatter.formatShortFileSize(c, active.sumOf { it.up })), 12f, UiColors.muted(c)))
        col.addView(Afterlight.tap(c, c.getString(R.string.afterlight_open_queue), true, openQueue),
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = Afterlight.dp(c, 8) })
    }

    private fun transfers(c: Context, col: LinearLayout) {
        val all = jobs(c)
        var count = 0
        for ((label, complete) in listOf(R.string.afterlight_running to false, R.string.afterlight_ready to true)) {
            val list = all.filter { (it.ready != null) == complete }.take(3)
            if (list.isEmpty()) continue
            count += list.size
            col.addView(Afterlight.text(c, c.getString(label), 20f, UiColors.text(c), true).apply {
                setPadding(0, Afterlight.dp(c, 6), 0, Afterlight.dp(c, 10))
            })
            list.forEach { job ->
                val card = LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    val pad = Afterlight.dp(c, 13); setPadding(pad, pad, pad, pad)
                    background = Afterlight.shape(c, UiColors.surface(c), 16, UiColors.line(c))
                }
                val row = LinearLayout(c)
                val name = Afterlight.text(c, job.name, 15f, UiColors.text(c), true).apply { maxLines = 2 }
                row.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
                val uri = job.ready
                if (uri != null) row.addView(Afterlight.tap(c, c.getString(R.string.play), true) { play(uri) })
                else if (job.toggle != null) row.addView(Afterlight.tap(c, c.getString(
                    if (job.paused) R.string.resume else R.string.afterlight_pause)) { job.toggle.invoke() })
                card.addView(row)
                val summary = when {
                    complete -> c.getString(R.string.afterlight_saved)
                    job.down > 0 && job.left > 0 -> c.getString(R.string.afterlight_eta,
                        Formatter.formatShortFileSize(c, job.down), formatTime(job.left / job.down * 1000L))
                    else -> "${job.progress}%"
                }
                card.addView(Afterlight.text(c, summary, 12f, UiColors.muted(c)))
                if (!complete) card.addView(ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100; progress = job.progress
                    progressTintList = android.content.res.ColorStateList.valueOf(Afterlight.lime)
                }, LinearLayout.LayoutParams(-1, Afterlight.dp(c, 7)).apply { topMargin = Afterlight.dp(c, 8) })
                col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Afterlight.dp(c, 8) })
            }
        }
        if (count == 0) col.minimumHeight = 0
    }

    private class Block(val card: Boolean = true, val live: Boolean = false, val side: Int = 20, val render: (LinearLayout) -> Unit) : RecyclerView.Adapter<Block.Holder>() {
        class Holder(val col: LinearLayout) : RecyclerView.ViewHolder(col) {
            val timer = Handler(Looper.getMainLooper())
            var update: Runnable? = null
        }
        override fun getItemCount() = 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val c = parent.context
            return Holder(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                val pad = if (card) Afterlight.dp(c, 12) else 0
                setPadding(pad, pad, pad, pad)
                if (card) background = Afterlight.shape(c, UiColors.surface(c), 20, UiColors.line(c))
                layoutParams = RecyclerView.LayoutParams(-1, -2).apply {
                    marginStart = Afterlight.dp(c, if (card) 16 else side); marginEnd = Afterlight.dp(c, if (card) 16 else side)
                    topMargin = Afterlight.dp(c, if (card) 14 else 6)
                }
            })
        }
        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.col.removeAllViews()
            render(holder.col)
        }
        override fun onViewAttachedToWindow(holder: Holder) {
            if (!live) return
            val task = object : Runnable {
                override fun run() {
                    if (!holder.col.isAttachedToWindow) return
                    if (holder.col.hasWindowFocus() && !holder.col.hasFocus()) {
                        holder.col.removeAllViews()
                        render(holder.col)
                    }
                    holder.timer.postDelayed(this, 2500)
                }
            }
            holder.update = task
            holder.timer.postDelayed(task, 2500)
        }
        override fun onViewDetachedFromWindow(holder: Holder) {
            holder.update?.let(holder.timer::removeCallbacks); holder.update = null
        }
    }
}
