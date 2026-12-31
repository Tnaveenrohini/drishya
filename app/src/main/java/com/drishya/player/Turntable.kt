package com.drishya.player

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.recyclerview.widget.RecyclerView

/** The record player: a turning record with its arm, the previous and next records at the sides. */
internal class TurntableView(c: Context) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val accent = UiColors.accent(c)
    private val note = c.getDrawable(R.drawable.ic_note_double)!!.mutate().apply { setTint(Neo.onAccent(c)) }
    private var art: Paint? = null
    private var turn = 0f
    private var arm = REST
    private var spin: ValueAnimator? = null
    private var armMove: ValueAnimator? = null
    var onSwipe: ((Boolean) -> Unit)? = null

    var playing = false
        set(on) {
            if (field == on) return
            field = on
            moveArm(if (on) 0f else REST)
            spinIfNeeded()
        }

    private fun moveArm(to: Float) {
        armMove?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled() || !isAttachedToWindow) { arm = to; invalidate(); return }
        armMove = ValueAnimator.ofFloat(arm, to).apply { duration = 420L; addUpdateListener { arm = it.animatedValue as Float; invalidate() }; start() }
    }

    private fun spinIfNeeded() {
        val on = playing && isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()
        if (!on) { spin?.cancel(); spin = null; return }
        if (spin != null) return
        val from = turn
        spin = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 6000L; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { turn = (from + it.animatedValue as Float) % 360f; invalidate() }
            start()
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); arm = if (playing) 0f else REST; spinIfNeeded() }
    override fun onDetachedFromWindow() { spin?.cancel(); spin = null; armMove?.cancel(); super.onDetachedFromWindow() }

    fun cover(b: Bitmap?) {
        art = b?.let { bmp ->
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    val s = LABEL * 2 * d / minOf(bmp.width, bmp.height)
                    setLocalMatrix(Matrix().apply { setTranslate(-bmp.width / 2f, -bmp.height / 2f); postScale(s, s) })
                }
            }
        }
        invalidate()
    }

    private val gestures = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent) = performClick()
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            val far = e2.x - (e1 ?: return false).x
            if (kotlin.math.abs(far) < 50 * d || kotlin.math.abs(vx) < kotlin.math.abs(vy)) return false
            onSwipe?.invoke(far < 0)
            return true
        }
    })

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent) = gestures.onTouchEvent(e)

    private fun disc(canvas: Canvas, cx: Float, cy: Float, r: Float, alpha: Int, main: Boolean) {
        p.shader = null; p.style = Paint.Style.FILL
        p.color = ColorUtils.setAlphaComponent(0xFF050507.toInt(), alpha); canvas.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d
        for (k in floatArrayOf(.94f, .82f, .7f, .58f)) { p.color = ColorUtils.setAlphaComponent(0xFF302E37.toInt(), alpha); canvas.drawCircle(cx, cy, r * k, p) }
        val label = if (main) LABEL * d else r * .4f
        p.style = Paint.Style.FILL; p.color = ColorUtils.setAlphaComponent(accent, alpha)
        val cover = art
        canvas.save()
        canvas.rotate(if (main) turn else 0f, cx, cy)
        if (main) {
            // A light on the grooves, so the turning can be seen on a plain record too.
            p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.strokeCap = Paint.Cap.ROUND; p.color = 0xFF6A6673.toInt()
            canvas.drawArc(cx - r * .82f, cy - r * .82f, cx + r * .82f, cy + r * .82f, 200f, 48f, false, p)
            p.style = Paint.Style.FILL; p.color = accent
        }
        if (main && cover != null) { canvas.translate(cx, cy); canvas.drawCircle(0f, 0f, label, cover); canvas.translate(-cx, -cy) }
        else {
            canvas.drawCircle(cx, cy, label, p)
            val n = (label * .62f).toInt()
            note.alpha = alpha
            note.setBounds((cx - n).toInt(), (cy - n).toInt(), (cx + n).toInt(), (cy + n).toInt()); note.draw(canvas)
        }
        canvas.restore()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val cx = w / 2; val cy = height / 2f; val r = 116 * d
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy, cy * 1.04f, ColorUtils.setAlphaComponent(accent, if (UiColors.isLight(context)) 0x40 else 0x50), ColorUtils.setAlphaComponent(accent, 0), Shader.TileMode.CLAMP)
        // Wide rather than tall, so the glow is gone before the edge of the view.
        canvas.save(); canvas.scale(1.5f, 1f, cx, cy); canvas.drawRect(0f, 0f, w, height.toFloat(), p); canvas.restore()
        disc(canvas, cx - 224 * d, cy, 85 * d, 0x8C, false)
        disc(canvas, cx + 224 * d, cy, 85 * d, 0x8C, false)
        disc(canvas, cx, cy, r, 0xFF, true)
        // The arm: rests beside the record, comes down when a song plays.
        val px = cx + 133 * d; val py = cy - 110 * d
        canvas.save(); canvas.rotate(arm, px, py)
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
        p.strokeWidth = 5 * d; p.color = if (UiColors.isLight(context)) 0xFF8D8698.toInt() else 0xFFD9D3C6.toInt()
        canvas.drawLine(px, py, px, py + 62 * d, p); canvas.drawLine(px, py + 62 * d, px - 24 * d, py + 92 * d, p)
        p.strokeWidth = 10 * d; p.color = accent; canvas.drawLine(px - 19 * d, py + 86 * d, px - 31 * d, py + 101 * d, p)
        canvas.restore()
        p.style = Paint.Style.FILL; p.color = UiColors.surface2(context); canvas.drawCircle(px, py, 12 * d, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = UiColors.muted(context); canvas.drawCircle(px, py, 12 * d, p)
    }

    private companion object { const val REST = -24f; const val LABEL = 46f }
}

/** The song loaded in the shared player, or null when nothing (or a video) is loaded. */
internal fun loadedSong(): Player? = PlayerHolder.peek()?.takeIf {
    it.currentMediaItem?.mediaMetadata?.mediaType == MediaMetadata.MEDIA_TYPE_MUSIC
}

/** Music > Songs: the turntable, what plays next, then every song. The three follow the player while it plays. */
internal class TurntablePage(
    private val songs: List<Track>,
    private val artist: (Track) -> String,
    private val play: (List<Track>, Int) -> Unit,
    private val openPlayer: () -> Unit,
    private val more: (Track) -> Unit,
    private val songsTitle: String,
    private val songsCount: String,
) {
    private val upNext = UpNext()
    private val rows = SongRows(songs, artist, { play(songs, it) }, more)

    fun adapter(): RecyclerView.Adapter<*> = androidx.recyclerview.widget.ConcatAdapter(
        Deck(), upNext, SectionAdapter(songsTitle, songsCount, mutedAction = true) {}, rows)

    private fun songChanged() {
        @Suppress("NotifyDataSetChanged") upNext.reload()
        rows.notifyDataSetChanged()
    }

    private inner class Deck : RecyclerView.Adapter<Deck.VH>() {
        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            lateinit var table: TurntableView
            lateinit var title: TextView
            lateinit var sub: TextView
            lateinit var play: ImageView
            lateinit var fav: ImageView
            var tick: Runnable? = null
            var key: String? = "-"
            var artBytes: ByteArray? = null
        }

        override fun getItemCount() = 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val c = parent.context
            val dp = { n: Int -> Afterlight.dp(c, n) }
            val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; layoutParams = RecyclerView.LayoutParams(-1, -2); setPadding(0, dp(4), 0, dp(4)) }
            val h = VH(col)
            h.table = TurntableView(c).apply {
                contentDescription = c.getString(R.string.now_playing); isFocusable = true
                setOnClickListener { if (loadedSong() != null) openPlayer() else play(songs, 0) }
                onSwipe = { next -> step(next) }
            }
            col.addView(h.table, LinearLayout.LayoutParams(-1, dp(256)))
            h.title = Neo.text(c, "", 23f, UiColors.text(c), 800).apply { gravity = Gravity.CENTER }
            col.addView(h.title, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(24), dp(4), dp(24), 0) })
            h.sub = Neo.text(c, "", 13f, UiColors.muted(c)).apply { gravity = Gravity.CENTER }
            col.addView(h.sub, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(24), dp(3), dp(24), 0) })
            fun small(icon: Int, label: Int, colour: Int, act: (ImageView) -> Unit) = ImageView(c).apply {
                setImageResource(icon); imageTintList = ColorStateList.valueOf(colour); setPadding(dp(12), dp(12), dp(12), dp(12))
                contentDescription = c.getString(label); isFocusable = true
                Neo.ripple(this, 24)
                setOnClickListener { act(this) }
            }
            val row = LinearLayout(c).apply { gravity = Gravity.CENTER }
            row.addView(small(R.drawable.neon_shuffle, R.string.pl_shuffle, Neo.colour(c, R.color.neon_orange)) { NeonIcons.play(it); play(songs.shuffled(), 0) }, LinearLayout.LayoutParams(dp(48), dp(48)))
            row.addView(small(R.drawable.ic_skip_prev, R.string.previous, UiColors.text(c)) { step(false) }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) })
            h.play = Neo.round(c, R.drawable.ic_play, c.getString(R.string.play), 18) {
                val p = loadedSong()
                when {
                    p == null -> play(songs, 0)
                    p.isPlaying -> p.pause()
                    else -> { if (p.playbackState == Player.STATE_ENDED) p.seekTo(p.currentMediaItemIndex, 0L); p.prepare(); p.play() }
                }
                refresh(h)
            }
            row.addView(h.play, LinearLayout.LayoutParams(dp(62), dp(62)).apply { marginStart = dp(14); marginEnd = dp(14) })
            row.addView(small(R.drawable.ic_skip_next, R.string.next, UiColors.text(c)) { step(true) }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(8) })
            h.fav = small(R.drawable.ic_favorite_border, R.string.favourites, Neo.colour(c, R.color.neon_pink)) {
                Library.toggleFavourite(c, now()); paintFav(h)
            }
            row.addView(h.fav, LinearLayout.LayoutParams(dp(48), dp(48)))
            col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            return h
        }

        private fun now() = loadedSong()?.currentMediaItem?.mediaId ?: songs[0].uri.toString()

        private fun step(next: Boolean) {
            val p = loadedSong() ?: return play(songs, 0)
            if (next) p.seekToNextMediaItem() else if (p.hasPreviousMediaItem()) p.seekToPreviousMediaItem() else p.seekTo(0)
        }

        private fun paintFav(h: VH) {
            val on = Library.isFavourite(h.itemView.context, now())
            h.fav.setImageResource(if (on) R.drawable.ic_favorite else R.drawable.ic_favorite_border)
            h.fav.isSelected = on
        }

        override fun onBindViewHolder(holder: VH, position: Int) { holder.key = "-"; refresh(holder, first = true) }

        override fun onViewAttachedToWindow(holder: VH) {
            val task = object : Runnable {
                override fun run() {
                    if (!holder.itemView.isAttachedToWindow) return
                    refresh(holder)
                    holder.itemView.postDelayed(this, 500)
                }
            }
            holder.tick = task
            holder.itemView.postDelayed(task, 500)
        }

        override fun onViewDetachedFromWindow(holder: VH) { holder.tick?.let(holder.itemView::removeCallbacks); holder.tick = null }

        private fun refresh(h: VH, first: Boolean = false) {
            val c = h.itemView.context
            val p = loadedSong()
            val key = p?.currentMediaItem?.mediaId
            val song = songs.firstOrNull { it.uri.toString() == key } ?: songs[0].takeIf { p == null }
            if (key != h.key) {
                h.key = key
                h.title.text = song?.title ?: p?.currentMediaItem?.mediaMetadata?.title ?: ""
                h.artBytes = null
                h.table.cover(null)
                paintFav(h)
                if (!first) songChanged()
            }
            val bytes = p?.mediaMetadata?.artworkData
            if (bytes != null && bytes !== h.artBytes) {
                h.artBytes = bytes
                h.table.cover(runCatching {
                    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, this) }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = (minOf(size.outWidth, size.outHeight) / 300).coerceAtLeast(1) })
                }.getOrNull())
            }
            val by = song?.let(artist) ?: p?.currentMediaItem?.mediaMetadata?.artist?.toString() ?: c.getString(R.string.unknown_artist)
            val length = p?.duration?.takeIf { it > 0 } ?: song?.durationMs ?: 0L
            h.sub.text = by + " · " + if (p != null) c.getString(R.string.time_of, formatTime(p.currentPosition.coerceAtLeast(0L)), formatTime(length)) else formatTime(length)
            val on = p != null && p.playWhenReady && p.playbackState != Player.STATE_ENDED && p.playbackState != Player.STATE_IDLE
            h.table.playing = on
            h.play.setImageResource(if (on) R.drawable.ic_pause else R.drawable.ic_play)
            h.play.contentDescription = c.getString(if (on) R.string.pause else R.string.play)
        }
    }

    /** Up to three songs that really follow in the queue, in the order they will play. */
    private inner class UpNext : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var next = read()

        private fun read(): List<Int> {
            val p = loadedSong() ?: return emptyList()
            val line = p.currentTimeline
            if (line.isEmpty) return emptyList()
            val out = ArrayList<Int>()
            var at = p.currentMediaItemIndex
            while (out.size < 3) {
                at = line.getNextWindowIndex(at, Player.REPEAT_MODE_OFF, p.shuffleModeEnabled)
                if (at == androidx.media3.common.C.INDEX_UNSET) break
                out += at
            }
            return out
        }

        @android.annotation.SuppressLint("NotifyDataSetChanged")
        fun reload() { next = read(); notifyDataSetChanged() }

        override fun getItemCount() = if (next.isEmpty()) 0 else next.size + 1
        override fun getItemViewType(position: Int) = if (position == 0) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val c = parent.context
            return if (viewType == 0) object : RecyclerView.ViewHolder(Neo.text(c, c.getString(R.string.up_next), 19f, UiColors.text(c), 800).apply {
                setPadding(Afterlight.dp(c, 20), Afterlight.dp(c, 16), Afterlight.dp(c, 20), Afterlight.dp(c, 4)); layoutParams = RecyclerView.LayoutParams(-1, -2)
            }) {} else SongRows.VH(c)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            if (holder !is SongRows.VH) return
            val at = next[position - 1]
            val p = loadedSong() ?: return
            if (at >= p.mediaItemCount) return
            val item = p.getMediaItemAt(at)
            val i = songs.indexOfFirst { it.uri.toString() == item.mediaId }
            val song = songs.getOrNull(i)
            holder.bind(song?.title ?: item.mediaMetadata.title?.toString().orEmpty(),
                song?.let { artist(it) + " · " + formatTime(it.durationMs) } ?: item.mediaMetadata.artist?.toString().orEmpty(), i.coerceAtLeast(0), false,
                song?.let { s -> { more(s) } }) { loadedSong()?.let { it.seekTo(at, 0L); it.play() } }
        }
    }
}

/** Song rows: a coloured letter, name, singer and length, and the ⋮ menu. */
internal class SongRows(
    private val songs: List<Track>,
    private val artist: (Track) -> String,
    private val open: (Int) -> Unit,
    private val more: (Track) -> Unit,
) : RecyclerView.Adapter<SongRows.VH>() {
    class VH(c: Context) : RecyclerView.ViewHolder(LinearLayout(c)) {
        private val row = itemView as LinearLayout
        private val dp = { n: Int -> Afterlight.dp(c, n) }
        private val letter = Neo.text(c, "", 18f, 0, 700).apply { gravity = Gravity.CENTER; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        private val eq = Neo.tile(c, R.drawable.ic_equalizer, UiColors.accent(c), 12)
        private val name = Neo.text(c, "", 15f, UiColors.text(c), 600)
        private val sub = Neo.text(c, "", 13f, UiColors.muted(c))
        private val dots = ImageView(c).apply {
            setImageResource(R.drawable.ic_more); imageTintList = ColorStateList.valueOf(UiColors.muted(c)); setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = c.getString(R.string.more); isFocusable = true; Neo.ripple(this, 24)
        }

        init {
            row.layoutParams = RecyclerView.LayoutParams(-1, -2)
            row.gravity = Gravity.CENTER_VERTICAL; row.minimumHeight = dp(62); row.setPadding(dp(20), dp(8), dp(6), dp(8)); row.isFocusable = true
            row.background = c.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)).let { a -> a.getDrawable(0).also { a.recycle() } }
            row.addView(letter, LinearLayout.LayoutParams(dp(46), dp(46)))
            row.addView(eq, LinearLayout.LayoutParams(dp(46), dp(46)))
            row.addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; addView(name); addView(sub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(13); marginEnd = dp(6) })
            row.addView(dots, LinearLayout.LayoutParams(dp(48), dp(48)))
        }

        fun bind(title: String, line: String, i: Int, on: Boolean, more: (() -> Unit)?, open: () -> Unit) {
            val c = row.context
            val colour = Neo.cycle(c, i)
            letter.text = title.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "♪"
            letter.setTextColor(colour); letter.background = Afterlight.shape(c, ColorUtils.setAlphaComponent(colour, 0x26), 14)
            letter.visibility = if (on) View.GONE else View.VISIBLE; eq.visibility = if (on) View.VISIBLE else View.GONE
            name.text = title; name.setTextColor(if (on) UiColors.accent(c) else UiColors.text(c)); sub.text = line
            dots.visibility = if (more == null) View.INVISIBLE else View.VISIBLE
            dots.setOnClickListener { more?.invoke() }
            row.setOnClickListener { open() }
            row.setOnLongClickListener { more?.invoke(); more != null }
        }
    }

    override fun getItemCount() = songs.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = VH(parent.context)
    override fun onBindViewHolder(holder: VH, position: Int) {
        val t = songs[position]
        holder.bind(t.title, artist(t) + " · " + formatTime(t.durationMs), position, t.uri.toString() == loadedSong()?.currentMediaItem?.mediaId, { more(t) }) { open(position) }
    }
}
