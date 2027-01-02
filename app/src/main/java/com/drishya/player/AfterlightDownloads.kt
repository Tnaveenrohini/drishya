package com.drishya.player

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.recyclerview.widget.RecyclerView
import org.libtorrent4j.TorrentFlags
import com.drishya.player.DownloadJobs.look

/** The Downloads page is passive. Opening it never starts the torrent session or changes network preferences. */
internal class AfterlightDownloads(
    private val openQueue: () -> Unit,
    private val openLinks: () -> Unit,
    private val play: (Uri) -> Unit,
    private val network: List<Row>,
    private val servers: List<Row>,
    private val submit: (String) -> Unit = {},
    private val watch: (String) -> Unit = {},
) {
    fun adapters(c: Context): RecyclerView.Adapter<*> = androidx.recyclerview.widget.ConcatAdapter(
        Block(card = false) { col -> heading(c, col) },
        Block(card = false, live = true, side = 16) { col -> DownloadsLook.hero(c, col, DownloadJobs.read(c, doneToo = false).map { it.look() }, openQueue) },
        Block { col -> DownloadsLook.addBox(c, col, submit, openQueue) },
        Block(card = false, live = true, side = 16) { col -> lists(c, col) },
    )

    private fun lists(c: Context, col: LinearLayout) {
        val all = DownloadJobs.read(c)
        val (done, running) = all.map { it.look() }.partition { it.ready != null }
        if (running.isNotEmpty()) DownloadsLook.inProgress(c, col, running, openQueue, openLinks, watch)
        if (done.isNotEmpty()) DownloadsLook.ready(c, col, done, play) { col.removeAllViews(); lists(c, col) }
        DownloadsLook.openRow(c, col, openQueue)
        DownloadsLook.storage(c, col, done.sumOf { it.size })
        if (all.isEmpty()) DownloadsLook.empty(c, col)
    }

    private fun heading(c: Context, col: LinearLayout) {
        col.addView(Afterlight.text(c, c.getString(R.string.chip_downloads), 24f, UiColors.text(c), true).apply { letterSpacing = -.02f; setPadding(0, Afterlight.dp(c, 10), 0, 0) })
        col.addView(Afterlight.text(c, c.getString(R.string.fp_dl_saved_to), 13f, UiColors.muted(c)).apply {
            setPadding(0, Afterlight.dp(c, 3), 0, 0)
        })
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

/** What is downloading and what is done: torrents, links and browser-style downloads together. */
internal object DownloadJobs {
    data class Job(val name: String, val progress: Int, val down: Long = 0, val up: Long = 0,
                           val left: Long = 0, val paused: Boolean = false, val ready: Uri? = null,
                           val toggle: (() -> Unit)? = null, val torrent: Boolean = false,
                           val peers: Int = 0, val size: Long = 0, val hash: String = "")

    fun running(c: Context): List<DownloadsLook.Item> = read(c, doneToo = false).filter { it.ready == null }.map { it.look() }

    fun Job.look() = DownloadsLook.Item(name, progress, down, left, paused, ready, toggle, torrent, peers, size, hash)

    /** [doneToo] also looks up the finished files (and moves finished torrents to their folder). */
    fun read(c: Context, doneToo: Boolean = true): List<Job> {
        val torrent = TorrentEngine.handles.mapNotNull { h ->
            runCatching {
                if (!h.isValid) return@runCatching null
                val st = h.status()
                if (TorrentEngine.isReady(h, st)) {
                    if (!doneToo) return@runCatching null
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
        val moved = if (!doneToo) emptyList() else TorrentEngine.published(c).sortedByDescending { it.at }.mapNotNull { p ->
            val alive = runCatching { c.contentResolver.openAssetFileDescriptor(p.uri, "r")?.use { true } }.getOrNull() == true
            if (!alive) { TorrentEngine.forgetPublished(c, p.hex); null }
            else Job(p.name, 100, ready = p.uri, torrent = true, size = p.size)
        }
        return (torrent + moved + streams + direct).distinctBy { it.ready?.toString() ?: "${it.name}:${it.progress}" }
    }
}
