package com.drishya.player

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.media3.common.Player
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition

private fun Context.dp(n: Int) = Afterlight.dp(this, n)

private fun onAccentFor(accent: Int) =
    if (ColorUtils.calculateContrast(0xFF1A1306.toInt(), accent) >= ColorUtils.calculateContrast(Color.WHITE, accent)) 0xFF1A1306.toInt() else Color.WHITE

/** Waveform that fills with the song's progress; tap or drag to seek. Bars come from the title so they stay put. */
internal class Waveform(c: Context) : View(c) {
    var progress = 0f
        set(value) { field = value; invalidate() }
    var seek: ((Float) -> Unit)? = null
    private var heights = FloatArray(40) { .5f }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun shape(seed: String) {
        val r = java.util.Random(seed.hashCode().toLong())
        heights = FloatArray(40) { i -> (.25f + r.nextFloat() * .75f) * (if (i % 7 == 3) 1f else .85f) }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val n = heights.size
        val gap = context.dp(2).toFloat()
        val bw = (width - gap * (n - 1)) / n
        val done = UiColors.accent(context)
        val rest = ColorUtils.setAlphaComponent(UiColors.text(context), 0x38)
        for (i in 0 until n) {
            val x = i * (bw + gap)
            val bh = height * heights[i]
            p.color = if ((i + .5f) / n <= progress) done else rest
            canvas.drawRoundRect(x, (height - bh) / 2, x + bw, (height + bh) / 2, bw / 2, bw / 2, p)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (seek == null) return false
        if (e.action == MotionEvent.ACTION_DOWN || e.action == MotionEvent.ACTION_MOVE || e.action == MotionEvent.ACTION_UP) {
            parent?.requestDisallowInterceptTouchEvent(true)
            val f = (e.x / width).coerceIn(0f, 1f)
            progress = f
            if (e.action == MotionEvent.ACTION_UP) seek?.invoke(f)
        }
        return true
    }
}

/** Continue playing (design: Idea 6 D): a turning record, waveform progress, previous / play / next. */
internal class SongRecordAdapter(
    private val player: Player,
    private val onOpen: () -> Unit,
) : RecyclerView.Adapter<SongRecordAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v) {
        lateinit var disc: FrameLayout
        lateinit var label: TextView
        lateinit var title: TextView
        lateinit var artist: TextView
        lateinit var wave: Waveform
        lateinit var pos: TextView
        lateinit var dur: TextView
        lateinit var play: ImageView
        lateinit var center: ImageView
        var spin: ObjectAnimator? = null
        var ticker: Runnable? = null
    }

    override fun getItemCount() = 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val c = parent.context
        val accent = UiColors.accent(c)
        val outer = FrameLayout(c).apply { layoutParams = RecyclerView.LayoutParams(-1, -2); setPadding(c.dp(16), c.dp(18), c.dp(16), c.dp(4)) }
        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(14), c.dp(14), c.dp(14), c.dp(10))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(ColorUtils.blendARGB(UiColors.surface(c), 0xFF5A3D7A.toInt(), if (UiColors.isLight(c)) .15f else .45f), UiColors.surface(c))).apply {
                cornerRadius = c.dp(22).toFloat(); setStroke(c.dp(1), UiColors.line(c))
            }
            isFocusable = true
        }
        val vh = VH(outer)
        val top = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        vh.disc = FrameLayout(c).apply {
            background = DiscDrawable()
            elevation = c.dp(6).toFloat()
        }
        vh.center = ImageView(c).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(accent) }
            clipToOutline = true
            imageTintList = ColorStateList.valueOf(onAccentFor(accent))
            setImageResource(R.drawable.ic_music)
            setPadding(c.dp(8), c.dp(8), c.dp(8), c.dp(8))
        }
        vh.disc.addView(vh.center, FrameLayout.LayoutParams(c.dp(32), c.dp(32), Gravity.CENTER))
        top.addView(vh.disc, LinearLayout.LayoutParams(c.dp(76), c.dp(76)))
        val words = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        vh.label = TextView(c).apply { textSize = 11f; typeface = Fonts.body(c, 700); letterSpacing = .08f; setTextColor(accent) }
        vh.title = TextView(c).apply {
            textSize = 18f; typeface = Fonts.heading(c); setTextColor(UiColors.text(c)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        vh.artist = TextView(c).apply {
            textSize = 12f; typeface = Fonts.body(c); setTextColor(UiColors.muted(c)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        words.addView(vh.label); words.addView(vh.title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = c.dp(2) }); words.addView(vh.artist)
        top.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = c.dp(14) })
        card.addView(top)
        vh.wave = Waveform(c)
        card.addView(vh.wave, LinearLayout.LayoutParams(-1, c.dp(28)).apply { topMargin = c.dp(14) })
        val times = LinearLayout(c)
        vh.pos = TextView(c).apply { textSize = 11f; typeface = Fonts.body(c); setTextColor(UiColors.muted(c)) }
        vh.dur = TextView(c).apply { textSize = 11f; typeface = Fonts.body(c); setTextColor(UiColors.muted(c)) }
        times.addView(vh.pos, LinearLayout.LayoutParams(0, -2, 1f)); times.addView(vh.dur)
        card.addView(times, LinearLayout.LayoutParams(-1, -2).apply { topMargin = c.dp(4) })
        val controls = LinearLayout(c).apply { gravity = Gravity.CENTER }
        fun small(icon: Int, desc: Int, act: () -> Unit) = ImageView(c).apply {
            setImageResource(icon); imageTintList = ColorStateList.valueOf(UiColors.text(c))
            setPadding(c.dp(9), c.dp(9), c.dp(9), c.dp(9)); contentDescription = c.getString(desc)
            background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null,
                GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) })
            isFocusable = true; setOnClickListener { act() }
        }
        controls.addView(small(R.drawable.ic_skip_prev, R.string.previous) { player.seekToPreviousMediaItem() }, LinearLayout.LayoutParams(c.dp(42), c.dp(42)))
        vh.play = ImageView(c).apply {
            imageTintList = ColorStateList.valueOf(onAccentFor(accent))
            setPadding(c.dp(15), c.dp(15), c.dp(15), c.dp(15))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(accent) }
            isFocusable = true
            setOnClickListener { if (player.playWhenReady) player.pause() else player.play() }
        }
        controls.addView(vh.play, LinearLayout.LayoutParams(c.dp(54), c.dp(54)).apply { marginStart = c.dp(22); marginEnd = c.dp(22) })
        controls.addView(small(R.drawable.ic_skip_next, R.string.next) { player.seekToNextMediaItem() }, LinearLayout.LayoutParams(c.dp(42), c.dp(42)))
        card.addView(controls, LinearLayout.LayoutParams(-1, -2).apply { topMargin = c.dp(4) })
        card.setOnClickListener { onOpen() }
        outer.addView(card)
        vh.wave.seek = { f -> player.duration.takeIf { it > 0 }?.let { player.seekTo((it * f).toLong()) } }
        return vh
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val tick = object : Runnable {
            override fun run() {
                if (!h.itemView.isAttachedToWindow) return
                refresh(h)
                h.itemView.postDelayed(this, 500)
            }
        }
        h.ticker?.let { h.itemView.removeCallbacks(it) }
        h.ticker = tick
        refresh(h)
        h.itemView.postDelayed(tick, 500)
    }

    private var lastKey: String? = null

    private fun refresh(h: VH) {
        val c = h.itemView.context
        val meta = player.mediaMetadata
        val key = player.currentMediaItem?.mediaId
        if (key != lastKey) {
            lastKey = key
            h.title.text = meta.title ?: player.currentMediaItem?.mediaMetadata?.title ?: c.getString(R.string.now_playing)
            h.artist.text = listOfNotNull(meta.artist, meta.albumTitle).joinToString(" · ").ifBlank { c.getString(R.string.now_playing) }
            h.wave.shape(h.title.text.toString())
            val art = meta.artworkData
            if (art != null) {
                h.center.setPadding(0, 0, 0, 0); h.center.imageTintList = null
                h.center.setImageBitmap(android.graphics.BitmapFactory.decodeByteArray(art, 0, art.size))
            }
        }
        val playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
        h.label.setText(if (playing) R.string.song_now_playing else R.string.song_continue_playing)
        h.play.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        h.play.contentDescription = c.getString(if (playing) R.string.pause else R.string.play)
        val dur = player.duration.takeIf { it > 0 } ?: 0L
        val pos = player.currentPosition.coerceAtLeast(0L)
        h.wave.progress = if (dur > 0) pos.toFloat() / dur else 0f
        h.pos.text = formatTime(pos); h.dur.text = if (dur > 0) formatTime(dur) else ""
        val spin = h.spin ?: ObjectAnimator.ofFloat(h.disc, View.ROTATION, 0f, 360f).apply {
            duration = 4000L; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        }.also { h.spin = it }
        if (playing && ValueAnimator.areAnimatorsEnabled()) {
            if (!spin.isStarted) spin.start() else if (spin.isPaused) spin.resume()
        } else if (spin.isRunning) spin.pause()
    }

    override fun onViewRecycled(h: VH) {
        h.ticker?.let { h.itemView.removeCallbacks(it) }
        h.ticker = null
        h.spin?.cancel(); h.spin = null
    }

    /** Grooves of a record. */
    private class DiscDrawable : android.graphics.drawable.Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(canvas: Canvas) {
            val r = bounds.width() / 2f; val cx = bounds.exactCenterX(); val cy = bounds.exactCenterY()
            p.style = Paint.Style.FILL; p.color = 0xFF15131B.toInt(); canvas.drawCircle(cx, cy, r, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = r / 30f
            var rr = r - r / 10f
            var i = 0
            while (rr > r * .45f) { p.color = if (i++ % 2 == 0) 0xFF221F29.toInt() else 0xFF15171F.toInt(); canvas.drawCircle(cx, cy, rr, p); rr -= r / 14f }
            p.color = 0x33FFFFFF; p.strokeWidth = r / 18f
            canvas.drawArc(cx - r * .8f, cy - r * .8f, cx + r * .8f, cy + r * .8f, 200f, 40f, false, p)
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }
}
