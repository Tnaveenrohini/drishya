package com.drishya.player

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import androidx.appcompat.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.Executors

/** Music player screen: the reel with its progress ring, lyrics and the queue. */
@OptIn(UnstableApi::class)
class MusicActivity : AppCompatActivity() {

    companion object {
        const val KEY_DUR = "dur"
    }

    private lateinit var reel: ReelView
    private lateinit var line: PopcornLine
    private lateinit var bigTitle: TextView
    private lateinit var bigArtist: TextView
    private lateinit var list: RecyclerView
    private lateinit var searchBox: EditText
    private lateinit var queuePanel: View
    private lateinit var pill: TextView
    private lateinit var pos: TextView
    private lateinit var dur: TextView
    private lateinit var playBtn: ImageButton
    private lateinit var favBtn: ImageButton
    private lateinit var shuffleBtn: ImageButton
    private lateinit var repeatBtn: ImageButton

    private var player: ExoPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val settings by lazy { getSharedPreferences(Prefs.SETTINGS, MODE_PRIVATE) }
    private var scrubbing = false
    private var showQueue = false
    private var filter = ""

    private val artCache = LruCache<String, Bitmap>(60)
    private val artIo = Executors.newSingleThreadExecutor()

    private val tick = object : Runnable {
        override fun run() {
            updateProgress()
            handler.postDelayed(this, 500)
        }
    }

    private var lyricsOpen = false
    private var lyricSong: String? = null
    private var requestedLyricSong: String? = null
    private var lyricLines = emptyList<LocalLrc.Line>()
    private lateinit var lyricList: RecyclerView
    private lateinit var lyricHint: View
    private lateinit var lyricPanel: View
    private var lyricNow = -1
    private var lyricHeld = 0L
    private val lyricFile = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        val forSong = requestedLyricSong
        requestedLyricSong = null
        if (uri != null && !forSong.isNullOrBlank()) artIo.execute {
            val parsed = runCatching {
                contentResolver.openInputStream(uri)?.use { LocalLrc.parse(LocalLrc.read(it)) }.orEmpty()
            }.getOrDefault(emptyList())
            runOnUiThread {
                if (!isDestroyed && player?.currentMediaItem?.mediaId == forSong) {
                    lyricSong = forSong
                    lyricLines = parsed
                    lyricNow = -2
                    updateLyrics()
                }
            }
        }
    }

    /** The line being sung is large and violet, and stays in the middle unless the list was just scrolled by hand. */
    private fun updateLyrics() {
        if (!lyricsOpen) return
        val p = player
        val mine = p?.currentMediaItem?.mediaId == lyricSong && lyricLines.isNotEmpty()
        lyricList.visibility = if (mine) View.VISIBLE else View.GONE
        lyricHint.visibility = if (mine) View.GONE else View.VISIBLE
        if (!mine) { lyricNow = -2; return }
        val now = LocalLrc.currentIndex(lyricLines, p?.currentPosition ?: 0L)
        if (now == lyricNow) return
        lyricNow = now
        if (lyricList.adapter == null) lyricList.adapter = LyricAdapter()
        lyricList.adapter?.notifyDataSetChanged()
        if (android.os.SystemClock.uptimeMillis() - lyricHeld > 4_000L)
            (lyricList.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(now.coerceAtLeast(0), lyricList.height / 2 - dp(24))
    }

    private inner class LyricAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = lyricLines.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
            object : RecyclerView.ViewHolder(Neo.text(parent.context, "", 22f, weight = 700, lines = 0).apply {
                setPadding(dp(20), dp(8), dp(20), dp(8))
                layoutParams = RecyclerView.LayoutParams(-1, -2)
                isFocusable = true
            }) {}
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) = with(h.itemView as TextView) {
            val row = lyricLines[position]
            val on = position == lyricNow
            text = row.text
            textSize = if (on) 30f else 22f
            setTextColor(if (on) Neo.violet(context) else UiColors.muted(context))
            isSelected = on
            setOnClickListener { player?.seekTo(row.atMs) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppAppearance.applyPalette(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_music)
        UiKit.fitSystemBars(findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0))
        reel = findViewById(R.id.m_reel)
        line = findViewById(R.id.m_line)
        bigTitle = findViewById(R.id.big_title)
        bigArtist = findViewById(R.id.big_artist)
        list = findViewById(R.id.m_list)
        searchBox = findViewById(R.id.m_search_box)
        queuePanel = findViewById(R.id.m_queue_panel)
        pill = findViewById(R.id.m_pill)
        pos = findViewById(R.id.m_pos)
        dur = findViewById(R.id.m_dur)
        playBtn = findViewById(R.id.m_play)
        shuffleBtn = findViewById(R.id.m_shuffle)
        repeatBtn = findViewById(R.id.m_repeat)
        lyricPanel = findViewById(R.id.m_lyric_panel)
        lyricList = findViewById(R.id.m_lyric_list)
        lyricHint = findViewById(R.id.m_lyric_hint)
        list.layoutManager = LinearLayoutManager(this)
        lyricList.layoutManager = LinearLayoutManager(this)
        lyricList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) lyricHeld = android.os.SystemClock.uptimeMillis()
            }
        })
        val violet = Neo.violet(this)
        line.color = violet
        playBtn.background = Neo.press(this, null, 38, violet)
        playBtn.imageTintList = android.content.res.ColorStateList.valueOf(Neo.inkOn(violet))
        searchBox.background = Neo.box(this, violet, 25)
        findViewById<View>(R.id.m_upnext).background = Neo.press(this, UiColors.line(this), 30)
        findViewById<ImageView>(R.id.m_upnext_art).apply { background = Neo.box(context, null, 22, UiColors.surface2(context)); clipToOutline = true }
        findViewById<ViewGroup>(R.id.m_lyric_open).addView(Neo.pill(this, getString(R.string.afterlight_open_lyrics), UiColors.text(this), UiColors.line(this)) {
            requestedLyricSong = player?.currentMediaItem?.mediaId
            if (requestedLyricSong != null) lyricFile.launch(arrayOf("text/*", "application/octet-stream"))
        })
        val seek: (Float, Boolean) -> Unit = { part, done ->
            val total = player?.duration?.takeIf { it != C.TIME_UNSET } ?: 0L
            val at = (total * part).toLong()
            scrubbing = !done
            pos.text = formatTime(at)
            if (done && total > 0) player?.seekTo(at)
        }
        reel.onSeek = seek
        line.onSeek = seek

        playBtn.setOnClickListener { togglePlay() }
        findViewById<View>(R.id.m_close).setOnClickListener { finish() }
        // Design tools row: Equalizer, Sleep, Queue, Share; plus the Up next card
        findViewById<View>(R.id.m_tool_eq).setOnClickListener { eqDialog() }
        findViewById<View>(R.id.m_tool_sleep).setOnClickListener { sleepDialog() }
        findViewById<View>(R.id.m_tool_queue).setOnClickListener {
            showQueue = !showQueue
            lyricsOpen = false
            refreshPanels()
        }
        findViewById<View>(R.id.m_tool_share).setOnClickListener {
            player?.currentMediaItem?.let { m -> share(Uri.parse(m.mediaId)) }
        }
        findViewById<View>(R.id.m_upnext).setOnClickListener {
            showQueue = true
            lyricsOpen = false
            refreshPanels()
        }
        favBtn = findViewById(R.id.m_fav)
        favBtn.setOnClickListener {
            val id = player?.currentMediaItem?.mediaId ?: return@setOnClickListener
            Library.toggleFavourite(this, id)
            updateFav()
            NeonIcons.play(favBtn)
        }
        // Record meeda swipe: left = next, right = previous, kindaki = close
        val swipe = android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: android.view.MotionEvent) = true
            override fun onFling(e1: android.view.MotionEvent?, e2: android.view.MotionEvent, vx: Float, vy: Float): Boolean {
                val start = e1 ?: return false
                val dx = e2.rawX - start.rawX
                val dy = e2.rawY - start.rawY
                val p = player ?: return false
                if (kotlin.math.abs(dx) > kotlin.math.abs(dy) && kotlin.math.abs(dx) > dp(60)) {
                    if (dx < 0) p.seekToNextMediaItem() else p.seekToPreviousMediaItem()
                    return true
                }
                if (dy > dp(120) && kotlin.math.abs(dy) > kotlin.math.abs(dx)) {
                    finish()
                    return true
                }
                return false
            }
        })
        reel.onOther = { ev -> swipe.onTouchEvent(ev) }
        findViewById<View>(R.id.m_prev).setOnClickListener {
            val p = player ?: return@setOnClickListener
            if (p.currentPosition > 3000 || !p.hasPreviousMediaItem()) p.seekTo(0) else p.seekToPreviousMediaItem()
        }
        findViewById<View>(R.id.m_next).setOnClickListener { player?.seekToNextMediaItem() }
        NeonIcons.onTouch(shuffleBtn, findViewById(R.id.m_search), findViewById(R.id.m_more))
        shuffleBtn.setOnClickListener {
            setMode(if (PlayerHolder.playMode == PlayerHolder.MODE_SHUFFLE) PlayerHolder.MODE_ALL else PlayerHolder.MODE_SHUFFLE)
        }
        repeatBtn.setOnClickListener {
            setMode(
                when (PlayerHolder.playMode) {
                    PlayerHolder.MODE_ALL, PlayerHolder.MODE_SHUFFLE -> PlayerHolder.MODE_ONE
                    PlayerHolder.MODE_ONE -> PlayerHolder.MODE_OFF
                    else -> PlayerHolder.MODE_ALL
                }
            )
        }
        findViewById<View>(R.id.m_search).setOnClickListener {
            if (searchBox.visibility == View.VISIBLE) {
                searchBox.setText("")
                searchBox.visibility = View.GONE
            } else {
                searchBox.visibility = View.VISIBLE
                searchBox.requestFocus()
                showQueue = true
                refreshPanels()
            }
        }
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                filter = s?.toString()?.trim()?.lowercase().orEmpty()
                fillQueue()
            }
        })
        findViewById<View>(R.id.m_more).setOnClickListener { showMore(it) }
        attach()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        try {
            startService(Intent(this, PlaybackService::class.java))
        } catch (_: Exception) {
        }
        attach()
        handler.removeCallbacks(tick)
        handler.post(tick)
        updateSpin()
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(tick)
        reel.spinning = false
        // Music: activity close ayina vinipistune untundi (notification lo controls)
        player?.removeListener(listener)
        player = null
    }

    override fun onDestroy() {
        super.onDestroy()
        artIo.shutdown()
    }

    // ---------------------------------------------------------------- setup

    private fun attach() {
        if (player != null) return
        val p = PlayerHolder.get(this)
        player = p
        p.addListener(listener)
        refreshAll()
    }

    private fun handleIntent(i: Intent) {
        val uris = i.getStringArrayListExtra(PlayerActivity.EXTRA_URIS) ?: return
        if (uris.isEmpty()) return
        val titles = i.getStringArrayListExtra(PlayerActivity.EXTRA_TITLES)
        val artists = i.getStringArrayListExtra(PlayerActivity.EXTRA_ARTISTS)
        val durations = i.getLongArrayExtra(EXTRA_DURATIONS_KEY)
        val index = i.getIntExtra(PlayerActivity.EXTRA_INDEX, 0).coerceIn(0, uris.size - 1)
        val items = uris.mapIndexed { idx, u ->
            val meta = MediaMetadata.Builder()
                .setTitle(titles?.getOrNull(idx) ?: Uri.parse(u).lastPathSegment)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            artists?.getOrNull(idx)?.takeIf { it.isNotBlank() }?.let { meta.setArtist(it) }
            val d = durations?.getOrNull(idx) ?: 0L
            if (d > 0) meta.setExtras(Bundle().apply { putLong(KEY_DUR, d) })
            MediaItem.Builder().setUri(u).setMediaId(u).setMediaMetadata(meta.build()).build()
        }
        i.removeExtra(PlayerActivity.EXTRA_URIS)
        val p = player ?: PlayerHolder.get(this).also { player = it; it.addListener(listener) }
        p.setMediaItems(items, index, 0L)
        PlayerHolder.applyPlayMode(settings.getInt("music_mode", PlayerHolder.MODE_ALL))
        p.prepare()
        p.play()
        Library.markPlayed(this, items[index].mediaId)
        refreshAll()
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refreshAll()
        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) = refreshNowPlaying()
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updatePlayIcon()
            updateSpin()
            list.adapter?.notifyDataSetChanged()
        }
        override fun onPlaybackStateChanged(playbackState: Int) = updateProgress()
    }

    // ---------------------------------------------------------------- UI

    private fun refreshAll() {
        refreshNowPlaying()
        refreshPanels()
        updateModeIcons()
        updatePlayIcon()
        updateProgress()
    }

    private fun refreshPanels() {
        if (showQueue) lyricsOpen = false
        reel.visibility = if (showQueue || lyricsOpen) View.GONE else View.VISIBLE
        line.visibility = if (showQueue || lyricsOpen) View.VISIBLE else View.GONE
        lyricPanel.visibility = if (lyricsOpen) View.VISIBLE else View.GONE
        queuePanel.visibility = if (showQueue) View.VISIBLE else View.GONE
        lyricNow = -2
        updateLyrics()
        if (showQueue) fillQueue()
        val violet = Neo.violet(this)
        findViewById<TextView>(R.id.m_tool_queue).apply {
            val fg = if (showQueue) violet else UiColors.text(context)
            isSelected = showQueue
            setTextColor(fg); compoundDrawableTintList = android.content.res.ColorStateList.valueOf(fg)
        }
        findViewById<ViewGroup>(R.id.m_segments).apply {
            removeAllViews()
            addView(Neo.segments(context, listOf(getString(R.string.pg_song), getString(R.string.pg_lyrics)),
                if (showQueue) -1 else if (lyricsOpen) 1 else 0, violet, solid = false) { i ->
                showQueue = false
                lyricsOpen = i == 1
                refreshPanels()
            }, android.widget.FrameLayout.LayoutParams(minOf(dp(210), resources.displayMetrics.widthPixels - dp(150)), -2, android.view.Gravity.CENTER))
        }
    }

    private fun updateUpNext(p: Player) {
        val card = findViewById<View>(R.id.m_upnext) ?: return
        val i = p.nextMediaItemIndex
        if (i == C.INDEX_UNSET || i == p.currentMediaItemIndex) { card.visibility = View.GONE; return }
        val item = p.getMediaItemAt(i)
        val name = item.mediaMetadata.title?.toString().orEmpty()
        card.visibility = View.VISIBLE
        findViewById<TextView>(R.id.m_upnext_title).text = name
        findViewById<ImageView>(R.id.m_upnext_art).let { if (it.tag != item.mediaId) loadArt(item.mediaId, name, it) }
    }

    private fun refreshNowPlaying() {
        val p = player ?: return
        val item = p.currentMediaItem ?: return
        val m = p.mediaMetadata
        val t = (m.title ?: item.mediaMetadata.title)?.toString().orEmpty()
        val a = (m.artist ?: item.mediaMetadata.artist)?.toString()?.takeIf { it.isNotBlank() }
            ?: getString(R.string.unknown_artist)
        if (bigTitle.text.toString() != t) bigTitle.text = t
        bigTitle.isSelected = true
        bigArtist.text = a
        updateUpNext(p)
        updateFav()
        val bytes = m.artworkData
        val bmp = bytes?.let {
            try { BitmapFactory.decodeByteArray(it, 0, it.size) } catch (_: Throwable) { null }
        }
        reel.art = bmp
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun updateFav() {
        val id = player?.currentMediaItem?.mediaId ?: return
        val on = Library.isFavourite(this, id)
        favBtn.setImageResource(if (on) R.drawable.neon_fav_on else R.drawable.neon_fav)
    }

    // ---------------------------------------------------------------- reel

    private fun spinOn() = settings.getBoolean("vinyl", true) && android.animation.ValueAnimator.areAnimatorsEnabled()

    /** The reel turns only while the song plays. */
    private fun updateSpin() { reel.spinning = spinOn() && player?.isPlaying == true }

    private fun updatePlayIcon() {
        val playing = player?.isPlaying == true
        playBtn.setImageResource(if (playing) R.drawable.pi_pause else R.drawable.pi_play)
    }

    private fun togglePlay() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else {
            if (p.playbackState == Player.STATE_ENDED) p.seekTo(p.currentMediaItemIndex, 0)
            p.play()
        }
    }

    private fun setMode(mode: Int) {
        PlayerHolder.applyPlayMode(mode)
        settings.edit().putInt("music_mode", mode).apply()
        updateModeIcons()
        val label = when (mode) {
            PlayerHolder.MODE_ONE -> R.string.mode_one
            PlayerHolder.MODE_SHUFFLE -> R.string.mode_shuffle
            PlayerHolder.MODE_OFF -> R.string.repeat_off
            else -> R.string.mode_all
        }
        Toast.makeText(this, label, Toast.LENGTH_SHORT).show()
    }

    private fun updateModeIcons() {
        val mode = PlayerHolder.playMode
        val on = Neo.violet(this)
        val off = UiColors.muted(this@MusicActivity)
        shuffleBtn.imageTintList = android.content.res.ColorStateList.valueOf(
            if (mode == PlayerHolder.MODE_SHUFFLE) on else off
        )
        repeatBtn.setImageResource(if (mode == PlayerHolder.MODE_ONE) R.drawable.ic_repeat_one else R.drawable.pi_rep)
        repeatBtn.imageTintList = android.content.res.ColorStateList.valueOf(
            if (mode == PlayerHolder.MODE_OFF || mode == PlayerHolder.MODE_ONCE) off else on
        )
    }

    private fun itemDuration(p: Player, i: Int): Long {
        if (i == p.currentMediaItemIndex && p.duration > 0) return p.duration
        return p.getMediaItemAt(i).mediaMetadata.extras?.getLong(KEY_DUR) ?: 0L
    }

    private fun updateProgress() {
        updateLyrics()
        val p = player ?: return
        val d = p.duration
        val position = p.currentPosition
        if (d != C.TIME_UNSET && d > 0) {
            dur.text = formatTime(d)
        }
        if (!scrubbing) {
            val part = if (d != C.TIME_UNSET && d > 0) position.toFloat() / d else 0f
            reel.part = part
            line.part = part
            pos.text = formatTime(position)
        }

        // Track: 1 / 2 · Progress: 0:22 / 3:11 (queue motham)
        val count = p.mediaItemCount
        if (count > 0) {
            val cur = p.currentMediaItemIndex
            var total = 0L
            var before = 0L
            for (i in 0 until count) {
                val di = itemDuration(p, i)
                total += di
                if (i < cur) before += di
            }
            pill.text = getString(R.string.track_of, cur + 1, count, formatTime(total))
        }
    }

    // ---------------------------------------------------------------- queue

    private data class QRow(val index: Int, val item: MediaItem)

    private fun fillQueue() {
        val p = player ?: return
        val rows = (0 until p.mediaItemCount).map { QRow(it, p.getMediaItemAt(it)) }
            .filter { filter.isEmpty() || (it.item.mediaMetadata.title?.toString()?.lowercase()?.contains(filter) == true) }
        list.adapter = TrackAdapter(rows)
        if (filter.isEmpty()) list.scrollToPosition(p.currentMediaItemIndex.coerceAtLeast(0))
    }

    private inner class TrackAdapter(private val rows: List<QRow>) : RecyclerView.Adapter<TrackAdapter.VH>() {
        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val art: ImageView = v.findViewById(R.id.t_art)
            val eq: EqBarsView = v.findViewById(R.id.t_eq)
            val title: TextView = v.findViewById(R.id.t_title)
            val sub: TextView = v.findViewById(R.id.t_sub)
            val more: ImageButton = v.findViewById(R.id.t_more)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val vh = VH(LayoutInflater.from(parent.context).inflate(R.layout.item_track, parent, false))
            vh.art.clipToOutline = true
            return vh
        }

        override fun getItemCount() = rows.size

        override fun onBindViewHolder(h: VH, position: Int) {
            val p = player ?: return
            val r = rows[position]
            val m = r.item.mediaMetadata
            val current = r.index == p.currentMediaItemIndex
            h.title.text = m.title
            h.title.setTextColor(if (current) Neo.violet(this@MusicActivity) else UiColors.text(this@MusicActivity))
            h.itemView.isSelected = current
            val d = itemDuration(p, r.index)
            val a = m.artist?.toString()?.takeIf { it.isNotBlank() } ?: getString(R.string.unknown_artist)
            h.sub.text = if (d > 0) "${formatTime(d)} · $a" else a
            if (current) {
                h.eq.visibility = View.VISIBLE
                h.eq.playing = p.isPlaying
            } else h.eq.visibility = View.GONE
            loadArt(r.item.mediaId, m.title?.toString().orEmpty(), h.art)
            h.itemView.setOnClickListener {
                if (!current) {
                    p.seekTo(r.index, 0)
                    p.play()
                }
            }
            h.more.setOnClickListener { v ->
                PopupMenu(this@MusicActivity, v).apply {
                    menuInflater.inflate(R.menu.track_more, menu)
                    setForceShowIcon(true)
                    val onItem: (android.view.MenuItem) -> Boolean = {
                        when (it.itemId) {
                            R.id.t_play -> { p.seekTo(r.index, 0); p.play() }
                            R.id.t_share -> share(Uri.parse(r.item.mediaId))
                            R.id.t_remove -> if (p.mediaItemCount > 1) { p.removeMediaItem(r.index); fillQueue() }
                        }
                        true
                    }
                    Afterlight.popup(this@MusicActivity, r.item.mediaMetadata.title?.toString() ?: getString(R.string.more), menu, onItem)
                }
            }
        }
    }

    /** Song lo unna album art ni background lo chadhivi cache chestham. */
    private fun loadArt(id: String, name: String, into: ImageView) {
        into.tag = id
        artCache.get(id)?.let {
            into.setImageBitmap(it)
            return
        }
        into.setImageDrawable(CoverArt(name))
        val uri = Uri.parse(id)
        if (uri.scheme != "content" && uri.scheme != "file") return
        artIo.execute {
            val bmp = try {
                val r = MediaMetadataRetriever()
                r.setDataSource(this, uri)
                val bytes = r.embeddedPicture
                r.release()
                bytes?.let {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                    BitmapFactory.decodeByteArray(it, 0, it.size, opts)
                }
            } catch (_: Throwable) {
                null
            }
            if (bmp != null) {
                artCache.put(id, bmp)
                runOnUiThread {
                    if (into.tag == id) into.setImageBitmap(bmp)
                }
            }
        }
    }

    // ---------------------------------------------------------------- ⋮ menu

    private fun showMore(anchor: View) {
        PopupMenu(this, anchor).apply {
            menuInflater.inflate(R.menu.music_more, menu)
            setForceShowIcon(true)
            menu.findItem(R.id.mm_vinyl)?.isChecked = settings.getBoolean("vinyl", true)
            val curId = player?.currentMediaItem?.mediaId
            if (curId != null && Library.isFavourite(this@MusicActivity, curId)) {
                menu.findItem(R.id.mm_fav)?.setTitle(R.string.remove_favourite)
            }
            val onItem: (android.view.MenuItem) -> Boolean = {
                when (it.itemId) {
                    R.id.mm_vinyl -> {
                        settings.edit().putBoolean("vinyl", !settings.getBoolean("vinyl", true)).apply()
                        updateSpin()
                    }
                    R.id.mm_fav -> player?.currentMediaItem?.mediaId?.let { id ->
                        Library.toggleFavourite(this@MusicActivity, id)
                        updateFav()
                    }
                    R.id.mm_search -> { showQueue = true; refreshPanels(); if (searchBox.visibility != View.VISIBLE) findViewById<View>(R.id.m_search).performClick() }
                    R.id.mm_lyrics -> { showQueue = false; lyricsOpen = true; refreshPanels() }
                    R.id.mm_sleep -> sleepDialog()
                    R.id.mm_eq -> eqDialog()
                    R.id.mm_boost -> boostDialog()
                    R.id.mm_speed -> speedDialog()
                    R.id.mm_share -> player?.currentMediaItem?.let { m -> share(Uri.parse(m.mediaId)) }
                }
                true
            }
            Afterlight.popup(this@MusicActivity, getString(R.string.more), menu, onItem)
        }
    }

    private fun share(uri: Uri) {
        val intent = if (uri.scheme == "content" || uri.scheme == "file") {
            Intent(Intent.ACTION_SEND).setType("audio/*").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, uri.toString())
        }
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.share)))
        } catch (_: Exception) {
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun sleepDialog() {
        val minutes = intArrayOf(15, 30, 45, 60)
        val labels = arrayOf(getString(R.string.sleep_off)) +
            minutes.map { getString(R.string.sleep_minutes, it) } +
            getString(R.string.sleep_end)
        Afterlight.choose(this, getString(R.string.sleep_timer), labels.map { Afterlight.Option(it) },
            -1) { which ->
                when (which) {
                    0 -> { PlayerHolder.cancelSleep(); toast(getString(R.string.sleep_cancelled)) }
                    labels.size - 1 -> { PlayerHolder.setSleepAtEnd(); toast(getString(R.string.sleep_set_end)) }
                    else -> {
                        val m = minutes[which - 1]
                        PlayerHolder.setSleep(m)
                        toast(getString(R.string.sleep_set, formatTime(m * 60_000L)))
                    }
                }
            }
    }

    private fun eqDialog() {
        val names = PlayerHolder.presetNames()
        if (names.isEmpty()) {
            toast(getString(R.string.eq_unavailable))
            return
        }
        val labels = (listOf(getString(R.string.eq_off)) + names).toTypedArray()
        Afterlight.choose(this, getString(R.string.equalizer), labels.map { Afterlight.Option(it.toString()) }, PlayerHolder.eqPreset + 1) { which ->
            if (!PlayerHolder.setPreset(which - 1)) toast(getString(R.string.eq_unavailable))
        }
    }

    private fun boostDialog() {
        val labels = arrayOf(
            getString(R.string.boost_normal), getString(R.string.boost_mid), getString(R.string.boost_high),
        )
        Afterlight.choose(this, getString(R.string.volume_boost), labels.map { Afterlight.Option(it.toString()) }, PlayerHolder.boostLevel) { which ->
            if (!PlayerHolder.setBoost(which)) toast(getString(R.string.eq_unavailable))
        }
    }

    private fun speedDialog() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val labels = speeds.map { "${it}x" }.toTypedArray()
        val cur = player?.playbackParameters?.speed ?: 1f
        val checked = speeds.indexOfFirst { kotlin.math.abs(it - cur) < 0.01f }
        Afterlight.choose(this, getString(R.string.playback_speed), labels.map { Afterlight.Option(it.toString()) }, checked) { which ->
            player?.playbackParameters = PlaybackParameters(speeds[which])
        }
    }
}

const val EXTRA_DURATIONS_KEY = "durations"
