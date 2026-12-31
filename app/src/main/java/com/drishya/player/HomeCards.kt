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

/** The colour a thumbnail is mostly made of, lifted so it glows on a dark page. */
internal object Glow {
    private val cache = HashMap<String, Int>()

    fun of(c: Context, v: Video, done: (Int) -> Unit) {
        cache[v.uri.toString()]?.let { done(it); return }
        Glide.with(c.applicationContext).asBitmap().load(v.uri).override(24, 24).centerCrop()
            .into(object : CustomTarget<Bitmap>() {
                override fun onResourceReady(b: Bitmap, t: Transition<in Bitmap>?) {
                    var r = 0L; var g = 0L; var bl = 0L; var n = 0
                    for (x in 0 until b.width) for (y in 0 until b.height) {
                        val p = b.getPixel(x, y)
                        val hsl = FloatArray(3); ColorUtils.colorToHSL(p, hsl)
                        val w = if (hsl[2] in .12f..0.9f) (1 + (hsl[1] * 4)).toInt() else 0
                        r += Color.red(p) * w; g += Color.green(p) * w; bl += Color.blue(p) * w; n += w
                    }
                    val avg = if (n == 0) UiColors.accent(c) else Color.rgb((r / n).toInt(), (g / n).toInt(), (bl / n).toInt())
                    val hsl = FloatArray(3); ColorUtils.colorToHSL(avg, hsl)
                    hsl[1] = (hsl[1] * 1.6f).coerceIn(.35f, .85f); hsl[2] = hsl[2].coerceIn(.42f, .58f)
                    val out = ColorUtils.HSLToColor(hsl)
                    cache[v.uri.toString()] = out
                    done(out)
                }
                override fun onLoadCleared(placeholder: android.graphics.drawable.Drawable?) {}
                override fun onLoadFailed(errorDrawable: android.graphics.drawable.Drawable?) { done(UiColors.accent(c)) }
            })
    }
}

/** A soft round light behind the card, in the colour of the video (design: Idea 1). */
internal class GlowView(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var colour = UiColors.accent(c)
    private var anim: ValueAnimator? = null

    fun to(target: Int) {
        val from = colour
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 450L
            addUpdateListener { colour = ColorUtils.blendARGB(from, target, it.animatedValue as Float); invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val strength = if (UiColors.isLight(context)) 0x40 else 0x8C
        // As wide and as tall as the box, so it fades out before the edges instead of being cut there.
        val r = h / 2
        p.shader = RadialGradient(w / 2, r, r,
            intArrayOf(ColorUtils.setAlphaComponent(colour, strength), ColorUtils.setAlphaComponent(colour, 0)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.scale(w * 1.25f / h, 1f, w / 2, r)
        canvas.drawCircle(w / 2, r, r, p)
    }
}

/** Continue watching (design: Idea 6 A + Idea 1): swipe up to five unfinished videos, × hides one. */
internal class ContinueCarouselAdapter(
    private val items: List<Pair<Video, Long>>,
    private val sub: (Video, Long) -> String,
    private val open: (Video, View) -> Unit,
    private val remove: (Video) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun getItemCount() = 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val c = parent.context
        val box = FrameLayout(c).apply { layoutParams = RecyclerView.LayoutParams(-1, -2); clipChildren = false; clipToPadding = false }
        return object : RecyclerView.ViewHolder(box) {}
    }

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        val box = h.itemView as FrameLayout
        box.removeAllViews()
        val c = box.context
        val glow = GlowView(c)
        box.addView(glow, FrameLayout.LayoutParams(-1, -1).apply { topMargin = c.dp(10) })
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(c).apply {
            setText(R.string.continue_watching); textSize = 22f; typeface = Fonts.heading(c); setTextColor(UiColors.text(c))
            setPadding(c.dp(20), c.dp(10), c.dp(20), c.dp(10))
        })
        val list = RecyclerView(c).apply {
            layoutManager = LinearLayoutManager(c, RecyclerView.HORIZONTAL, false)
            clipToPadding = false
            setPadding(c.dp(16), 0, c.dp(if (items.size > 1) 40 else 16), 0)
            overScrollMode = View.OVER_SCROLL_NEVER
            adapter = Cards()
        }
        if (items.size > 1) PagerSnapHelper().attachToRecyclerView(list)
        col.addView(list, LinearLayout.LayoutParams(-1, -2))
        val dots = LinearLayout(c).apply { gravity = Gravity.CENTER; setPadding(0, c.dp(10), 0, c.dp(4)) }
        fun paintDots(sel: Int) {
            dots.removeAllViews()
            if (items.size < 2) return
            items.indices.forEach { i ->
                dots.addView(View(c).apply { background = Afterlight.shape(c, if (i == sel) UiColors.accent(c) else UiColors.line(c), 3) },
                    LinearLayout.LayoutParams(c.dp(if (i == sel) 18 else 6), c.dp(6)).apply { marginStart = c.dp(3); marginEnd = c.dp(3) })
            }
        }
        paintDots(0)
        col.addView(dots)
        box.addView(col, FrameLayout.LayoutParams(-1, -2))
        items.firstOrNull()?.let { (v, _) -> Glow.of(c, v) { glow.to(it) } }
        var current = 0
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                if (state != RecyclerView.SCROLL_STATE_IDLE) return
                val lm = rv.layoutManager as LinearLayoutManager
                val i = lm.findFirstCompletelyVisibleItemPosition().takeIf { it >= 0 } ?: lm.findFirstVisibleItemPosition()
                if (i in items.indices && i != current) {
                    current = i; paintDots(i)
                    Glow.of(c, items[i].first) { glow.to(it) }
                }
            }
        })
    }

    private inner class Cards : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val c = parent.context
            val w = c.resources.displayMetrics.widthPixels - c.dp(if (items.size > 1) 72 else 32)
            val card = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = RecyclerView.LayoutParams(w, -2).apply { marginEnd = c.dp(12) }
            }
            return object : RecyclerView.ViewHolder(card) {}
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val card = h.itemView as LinearLayout
            card.removeAllViews()
            val c = card.context
            val (v, pos) = items[position]
            val accent = UiColors.accent(c)
            card.background = Afterlight.shape(c, ColorUtils.setAlphaComponent(UiColors.surface(c), 0xE6), 22, 0x1AFFFFFF)
            card.clipToOutline = true
            card.elevation = c.dp(8).toFloat()
            val w = (card.layoutParams as RecyclerView.LayoutParams).width
            val pic = FrameLayout(c).apply { setBackgroundColor(0xFF2A2731.toInt()) }
            val img = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; transitionName = "video_${v.uri}" }
            pic.addView(img, FrameLayout.LayoutParams(-1, -1))
            Glide.with(img).load(v.uri).centerCrop().into(img)
            v.quality?.takeIf { it.isNotBlank() }?.let { q ->
                pic.addView(TextView(c).apply {
                    text = q; textSize = 12f; typeface = Fonts.body(c, 700); setTextColor(0xFFF6F1E7.toInt())
                    setPadding(c.dp(8), c.dp(2), c.dp(8), c.dp(2)); background = Afterlight.shape(c, 0xB80E0D12.toInt(), 8)
                }, FrameLayout.LayoutParams(-2, -2).apply { leftMargin = c.dp(12); topMargin = c.dp(12) })
            }
            pic.addView(ImageView(c).apply {
                setImageResource(R.drawable.ic_close); imageTintList = ColorStateList.valueOf(0xFFF6F1E7.toInt())
                setPadding(c.dp(8), c.dp(8), c.dp(8), c.dp(8))
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xB30E0D12.toInt()) }
                contentDescription = c.getString(R.string.cw_remove)
                isFocusable = true; setOnClickListener { remove(v) }
            }, FrameLayout.LayoutParams(c.dp(32), c.dp(32), Gravity.END or Gravity.TOP).apply { setMargins(0, c.dp(10), c.dp(10), 0) })
            if (v.durationMs > 0) pic.addView(TextView(c).apply {
                text = formatTime(v.durationMs); textSize = 12f; typeface = Fonts.body(c, 600); setTextColor(0xFFF6F1E7.toInt())
                setPadding(c.dp(7), c.dp(2), c.dp(7), c.dp(2)); background = Afterlight.shape(c, 0xB80E0D12.toInt(), 7)
            }, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.BOTTOM).apply { setMargins(0, 0, c.dp(10), c.dp(12)) })
            val bar = FrameLayout(c).apply { setBackgroundColor(0x4DFFFFFF) }
            bar.addView(View(c).apply { setBackgroundColor(accent) },
                FrameLayout.LayoutParams(if (v.durationMs > 0) (w * (pos.toFloat() / v.durationMs).coerceIn(0f, 1f)).toInt() else 0, -1))
            pic.addView(bar, FrameLayout.LayoutParams(-1, c.dp(4), Gravity.BOTTOM))
            card.addView(pic, LinearLayout.LayoutParams(-1, w * 9 / 16))
            val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(c.dp(16), c.dp(12), c.dp(12), c.dp(14)) }
            val words = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            words.addView(TextView(c).apply {
                text = v.title; textSize = 17f; typeface = Fonts.heading(c); setTextColor(UiColors.text(c))
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            words.addView(TextView(c).apply {
                text = sub(v, pos); textSize = 13f; typeface = Fonts.body(c); setTextColor(UiColors.muted(c))
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = c.dp(2) })
            row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(ImageView(c).apply {
                setImageResource(R.drawable.ic_play); imageTintList = ColorStateList.valueOf(onAccentFor(accent))
                setPadding(c.dp(13), c.dp(13), c.dp(13), c.dp(13))
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(accent) }
                contentDescription = c.getString(R.string.resume)
            }, LinearLayout.LayoutParams(c.dp(46), c.dp(46)).apply { marginStart = c.dp(10) })
            card.addView(row)
            card.contentDescription = c.getString(R.string.continue_watching) + ": " + v.title + ", " + sub(v, pos)
            card.isFocusable = true
            card.setOnClickListener { open(v, img) }
        }
    }
}

/** Waveform that fills with the song's progress; tap or drag to seek. Bars come from the title so they stay put. */
internal class Waveform @JvmOverloads constructor(c: Context, a: android.util.AttributeSet? = null) : View(c, a) {
    var progress = 0f
        set(value) { if (!held) { field = value; invalidate() } }
    var seek: ((Float) -> Unit)? = null
    /** Called while the finger moves, before [seek]. */
    var scrub: ((Float) -> Unit)? = null
    private var held = false
    init { contentDescription = c.getString(R.string.song_position) }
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
            held = false; progress = f; held = e.action != MotionEvent.ACTION_UP
            if (held) scrub?.invoke(f) else seek?.invoke(f)
        } else if (e.action == MotionEvent.ACTION_CANCEL) {
            // The page took the finger for scrolling: put the song where it was being dragged.
            held = false; seek?.invoke(progress)
        }
        return true
    }

    /** TalkBack: a slider that moves a twentieth of the song at a time. */
    override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.rangeInfo = android.view.accessibility.AccessibilityNodeInfo.RangeInfo.obtain(
            android.view.accessibility.AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT, 0f, 100f, progress * 100)
        if (seek != null) {
            info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
            info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        }
    }

    override fun performAccessibilityAction(action: Int, args: android.os.Bundle?): Boolean {
        val step = when (action) {
            android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> .05f
            android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> -.05f
            else -> return super.performAccessibilityAction(action, args)
        }
        progress = (progress + step).coerceIn(0f, 1f)
        seek?.invoke(progress)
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
            while (rr > r * .45f) { p.color = if (i++ % 2 == 0) 0xFF221F29.toInt() else 0xFF1A1820.toInt(); canvas.drawCircle(cx, cy, rr, p); rr -= r / 14f }
            p.color = 0x33FFFFFF; p.strokeWidth = r / 18f
            canvas.drawArc(cx - r * .8f, cy - r * .8f, cx + r * .8f, cy + r * .8f, 200f, 40f, false, p)
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }
}
