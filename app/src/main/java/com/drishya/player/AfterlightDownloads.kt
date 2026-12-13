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
) {
    fun adapters(c: Context): RecyclerView.Adapter<*> = androidx.recyclerview.widget.ConcatAdapter(
        Block { col -> overview(c, col) },
        CommandActionAdapter(listOf(
            Row(c.getString(R.string.afterlight_torrent), c.getString(R.string.afterlight_torrent_sub), R.drawable.ic_magnet, openQueue),
            Row(c.getString(R.string.afterlight_social), c.getString(R.string.afterlight_social_sub), R.drawable.ic_link, openLinks),
        )),
        Block { col -> transfers(c, col) },
        SectionTitleAdapter(c.getString(R.string.afterlight_network)),
        CommandActionAdapter(network),
        RowAdapter(servers),
    )

    private data class Job(val name: String, val progress: Int, val down: Long = 0, val up: Long = 0,
                           val left: Long = 0, val paused: Boolean = false, val ready: Uri? = null,
                           val toggle: (() -> Unit)? = null)

    private fun jobs(c: Context): List<Job> {
        val torrent = TorrentEngine.handles.mapNotNull { h ->
            runCatching {
                if (!h.isValid) return@runCatching null
                val st = h.status()
                if (TorrentEngine.isReady(h, st)) {
                    val f = TorrentEngine.mainMedia(h)?.takeIf { it.exists() } ?: return@runCatching null
                    Job(f.name, 100, ready = Uri.fromFile(f))
                } else {
                    val paused = st.flags().and_(TorrentFlags.PAUSED).to_int() != 0
                    Job(st.name(), (st.progress() * 100).toInt().coerceIn(0, 99),
                        st.downloadPayloadRate().toLong(), st.uploadPayloadRate().toLong(),
                        (st.totalWanted() - st.totalWantedDone()).coerceAtLeast(0L), paused,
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
        return (torrent + streams + direct).distinctBy { it.ready?.toString() ?: "${it.name}:${it.progress}" }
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

    private class Block(val render: (LinearLayout) -> Unit) : RecyclerView.Adapter<Block.Holder>() {
        class Holder(val col: LinearLayout) : RecyclerView.ViewHolder(col) {
            val timer = Handler(Looper.getMainLooper())
            var update: Runnable? = null
        }
        override fun getItemCount() = 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val c = parent.context
            return Holder(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                val pad = Afterlight.dp(c, 14)
                setPadding(pad, pad, pad, pad)
                layoutParams = RecyclerView.LayoutParams(-1, -2).apply {
                    marginStart = Afterlight.dp(c, 22); marginEnd = Afterlight.dp(c, 22)
                    topMargin = Afterlight.dp(c, 8); bottomMargin = Afterlight.dp(c, 8)
                }
            })
        }
        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.col.removeAllViews()
            render(holder.col)
        }
        override fun onViewAttachedToWindow(holder: Holder) {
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
