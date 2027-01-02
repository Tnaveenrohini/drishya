package com.drishya.player

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import java.util.Calendar
import java.util.concurrent.Executors

/** Shared pieces of the Home look: neon tiles, cards, words and the gold round Play button. */
internal object Neo {
    /** One colour per row, in the order the design uses them. */
    val CYCLE = intArrayOf(R.color.neon_cyan, R.color.neon_orange, R.color.neon_green, R.color.neon_pink, R.color.neon_yellow, R.color.neon_violet)

    fun colour(c: Context, res: Int) = ContextCompat.getColor(c, res)
    fun cycle(c: Context, i: Int) = colour(c, CYCLE[Math.floorMod(i, CYCLE.size)])
    fun onAccent(c: Context): Int {
        val a = UiColors.accent(c)
        return if (ColorUtils.calculateContrast(0xFF1A1306.toInt(), a) >= ColorUtils.calculateContrast(Color.WHITE, a)) 0xFF1A1306.toInt() else Color.WHITE
    }

    fun text(c: Context, value: CharSequence, size: Float, colour: Int, weight: Int = 400, lines: Int = 1) = TextView(c).apply {
        text = value; textSize = size; setTextColor(colour)
        typeface = if (weight >= 800) Fonts.heading(c) else Fonts.body(c, weight)
        maxLines = lines; ellipsize = TextUtils.TruncateAt.END
    }

    /** One line that gets smaller when the phone's letters are large, so its end is never cut off. */
    fun fit(v: TextView, max: Float, min: Float = 8f) = v.apply {
        isSingleLine = false; maxLines = 1; ellipsize = null
        setAutoSizeTextTypeUniformWithConfiguration(min.toInt(), max.toInt(), 1, android.util.TypedValue.COMPLEX_UNIT_SP)
    }

    fun tile(c: Context, icon: Int, colour: Int, pad: Int, radius: Int = 14) = ImageView(c).apply {
        setImageResource(icon); imageTintList = ColorStateList.valueOf(colour)
        val p = Afterlight.dp(c, pad); setPadding(p, p, p, p)
        background = Afterlight.shape(c, ColorUtils.setAlphaComponent(colour, 0x26), radius)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun card(c: Context, tint: Int? = null, radius: Int = 24): GradientDrawable {
        val s = UiColors.surface(c)
        val from = if (tint == null) s else ColorUtils.blendARGB(s, tint, if (UiColors.isLight(c)) .14f else .20f)
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(from, s)).apply {
            cornerRadius = Afterlight.dp(c, radius).toFloat(); setStroke(Afterlight.dp(c, 1), UiColors.line(c))
        }
    }

    fun ripple(v: View, radius: Int) {
        v.foreground = android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(ColorUtils.setAlphaComponent(UiColors.text(v.context), 0x22)), null, Afterlight.shape(v.context, Color.WHITE, radius))
    }

    fun round(c: Context, icon: Int, label: String, pad: Int, act: () -> Unit) = ImageView(c).apply {
        setImageResource(icon); imageTintList = ColorStateList.valueOf(onAccent(c))
        val p = Afterlight.dp(c, pad); setPadding(p, p, p, p)
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(UiColors.accent(c)) }
        contentDescription = label; isFocusable = true
        setOnClickListener { act() }
    }

    /** A pill with an icon: filled in the app colour, or outlined. */
    fun pill(c: Context, icon: Int, label: String, main: Boolean, act: () -> Unit): View {
        val dp = { n: Int -> Afterlight.dp(c, n) }
        val row = LinearLayout(c).apply {
            gravity = Gravity.CENTER; setPadding(dp(12), 0, dp(12), 0)
            background = if (main) Afterlight.shape(c, UiColors.accent(c), 26) else Afterlight.shape(c, UiColors.surface(c), 26, UiColors.line(c))
            isFocusable = true; contentDescription = label
            setOnClickListener { act() }
        }
        ripple(row, 26)
        row.addView(ImageView(c).apply {
            setImageResource(icon); imageTintList = ColorStateList.valueOf(if (main) onAccent(c) else colour(c, R.color.neon_orange))
        }, LinearLayout.LayoutParams(dp(18), dp(18)))
        row.addView(text(c, label, 15f, if (main) onAccent(c) else UiColors.text(c), 600), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(9) })
        return row
    }
}

/** One fixed block in a page made of several adapters. */
internal class BlockAdapter(private val build: (Context) -> View) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun getItemCount() = 1
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        object : RecyclerView.ViewHolder(build(parent.context).apply { layoutParams = RecyclerView.LayoutParams(-1, -2) }) {}
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {}
}

/** "How much time do you have?": which videos fit the time the person has. */
internal object TimePick {
    /** Minutes; 0 stands for a full film. */
    val CHOICES = intArrayOf(5, 15, 30, 0)
    private const val MIN = 60_000L
    private const val FILM = 60 * MIN

    fun fits(all: List<Video>, i: Int): List<Video> {
        val m = CHOICES[i]
        return all.filter { if (m == 0) it.durationMs >= FILM else it.durationMs in 1..m * MIN }.sortedByDescending { it.durationMs }
    }

    fun label(c: Context, i: Int): String = CHOICES[i].let { if (it == 0) c.getString(R.string.ht_full) else c.getString(R.string.ht_min, it) }

    /** Enough videos to fill the time without going over it, the ones not watched yet first. */
    fun fill(fit: List<Video>, i: Int, watched: (Video) -> Boolean): List<Video> {
        val limit = CHOICES[i] * MIN
        if (limit == 0L) return fit
        var left = limit
        return fit.shuffled().sortedBy { watched(it) }.filter { v -> (v.durationMs <= left).also { if (it) left -= v.durationMs } }
    }

    fun home(all: List<Video>, last: Int, open: (Int) -> Unit) = BlockAdapter { c ->
        val dp = { n: Int -> Afterlight.dp(c, n) }
        val outer = FrameLayout(c).apply { setPadding(dp(16), dp(4), dp(16), dp(4)) }
        val card = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(14), dp(14), dp(14)); background = Neo.card(c) }
        val head = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(ImageView(c).apply { setImageResource(R.drawable.ic_timer); imageTintList = ColorStateList.valueOf(Neo.colour(c, R.color.neon_cyan)) },
            LinearLayout.LayoutParams(dp(20), dp(20)))
        head.addView(Neo.text(c, c.getString(R.string.ht_title), 15f, UiColors.text(c), 600, 2), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        card.addView(head)
        val row = LinearLayout(c)
        CHOICES.indices.forEach { i ->
            val n = fits(all, i).size
            val on = i == last && n > 0
            row.addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; minimumHeight = dp(52); setPadding(dp(2), dp(6), dp(2), dp(6))
                background = if (on) Afterlight.shape(c, ColorUtils.setAlphaComponent(UiColors.accent(c), 0x24), 16, UiColors.accent(c))
                else Afterlight.shape(c, Color.TRANSPARENT, 16, UiColors.line(c))
                addView(Neo.text(c, label(c, i), 14f, if (on) UiColors.accent(c) else UiColors.text(c), 600).apply { gravity = Gravity.CENTER; Neo.fit(this, 14f) })
                addView(Neo.text(c, c.resources.getQuantityString(R.plurals.pl_videos, n, n), 12f, if (on) UiColors.accent(c) else UiColors.muted(c), 500).apply { gravity = Gravity.CENTER; Neo.fit(this, 12f) })
                if (n == 0) alpha = .5f
                isEnabled = n > 0; isFocusable = true
                Neo.ripple(this, 16)
                setOnClickListener { open(i) }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(8) })
        }
        card.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        outer.addView(card)
        outer
    }

    fun chips(at: Int, pick: (Int) -> Unit) = BlockAdapter { c ->
        val dp = { n: Int -> Afterlight.dp(c, n) }
        val row = LinearLayout(c).apply { setPadding(dp(16), dp(8), dp(16), dp(8)) }
        CHOICES.indices.forEach { i ->
            val on = i == at
            row.addView(Neo.text(c, label(c, i), 14f, if (on) Neo.onAccent(c) else UiColors.text(c), 600).apply {
                gravity = Gravity.CENTER; setPadding(dp(14), 0, dp(14), 0)
                background = if (on) Afterlight.shape(c, UiColors.accent(c), 20) else Afterlight.shape(c, UiColors.surface(c), 20, UiColors.line(c))
                isFocusable = true; isSelected = on
                setOnClickListener { pick(i) }
            }, LinearLayout.LayoutParams(-2, dp(40)).apply { if (i > 0) marginStart = dp(8) })
        }
        android.widget.HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    }

    fun best(v: Video, open: (View) -> Unit) = BlockAdapter { c ->
        val dp = { n: Int -> Afterlight.dp(c, n) }
        val outer = FrameLayout(c).apply { setPadding(dp(16), dp(8), dp(16), 0) }
        val card = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; background = Neo.card(c); clipToOutline = true; isFocusable = true }
        val pic = FrameLayout(c).apply { setBackgroundColor(0xFF2A2731.toInt()) }
        val img = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; transitionName = "video_${v.uri}" }
        pic.addView(img, FrameLayout.LayoutParams(-1, -1))
        Glide.with(img).load(v.uri).centerCrop().into(img)
        pic.addView(Neo.text(c, formatTime(v.durationMs), 12f, 0xFFF6F1E7.toInt(), 600).apply {
            setPadding(dp(8), dp(3), dp(8), dp(3)); background = Afterlight.shape(c, 0xD90E0D12.toInt(), 8)
        }, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.BOTTOM).apply { setMargins(0, 0, dp(12), dp(12)) })
        card.addView(pic, LinearLayout.LayoutParams(-1, dp(170)))
        val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(14), dp(14), dp(14)) }
        val words = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        words.addView(Neo.text(c, c.getString(R.string.ht_best), 12f, UiColors.accent(c), 600))
        words.addView(Neo.text(c, v.title, 17f, UiColors.text(c), 800), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        words.addView(Neo.text(c, listOf(v.quality.orEmpty(), formatSize(v.sizeBytes)).filter { it.isNotEmpty() }.joinToString(" · "), 13f, UiColors.muted(c)),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Neo.round(c, R.drawable.ic_play, c.getString(R.string.play), 14) { open(img) }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(10) })
        card.addView(row)
        card.setOnClickListener { open(img) }
        outer.addView(card)
        outer
    }

    fun buttons(left: Triple<Int, String, () -> Unit>?, right: Triple<Int, String, () -> Unit>) = BlockAdapter { c ->
        val dp = { n: Int -> Afterlight.dp(c, n) }
        LinearLayout(c).apply {
            setPadding(dp(16), dp(14), dp(16), dp(10))
            left?.let { (i, l, act) -> addView(Neo.pill(c, i, l, true, act), LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginEnd = dp(10) }) }
            addView(Neo.pill(c, right.first, right.second, false, right.third), LinearLayout.LayoutParams(0, dp(50), 1f))
        }
    }
}

/** The four round-corner shortcuts on Home. */
internal fun quickButtons(items: List<Triple<Int, Int, Int>>, act: (Int) -> Unit) = BlockAdapter { c ->
    val dp = { n: Int -> Afterlight.dp(c, n) }
    LinearLayout(c).apply {
        setPadding(dp(16), dp(14), dp(16), dp(2))
        items.forEachIndexed { i, (icon, label, colour) ->
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                val pic = Neo.tile(c, icon, Neo.colour(c, colour), 17, 20)
                addView(pic, LinearLayout.LayoutParams(-1, dp(58)))
                addView(Neo.text(c, c.getString(label), 12f, UiColors.text(c), 600, 2).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
                contentDescription = c.getString(label); isFocusable = true
                setOnClickListener { NeonIcons.play(pic); act(i) }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(10) })
        }
    }
}

/** A download in progress, on Home. Reads what is running; it never starts the torrent session itself. */
internal class LiveDownloadAdapter(private val open: () -> Unit, private val watch: (String) -> Unit) : RecyclerView.Adapter<LiveDownloadAdapter.VH>() {
    class VH(val box: FrameLayout) : RecyclerView.ViewHolder(box) { var tick: Runnable? = null }

    override fun getItemCount() = 1
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = VH(FrameLayout(parent.context).apply { layoutParams = RecyclerView.LayoutParams(-1, -2) })
    override fun onBindViewHolder(holder: VH, position: Int) = show(holder.box, last)

    override fun onViewAttachedToWindow(holder: VH) {
        val task = object : Runnable {
            override fun run() {
                if (!holder.box.isAttachedToWindow) return
                val app = holder.box.context.applicationContext
                if (holder.box.hasWindowFocus() || last == null) runCatching {
                    reader.execute {
                        val now = runCatching { DownloadJobs.running(app) }.getOrDefault(emptyList())
                        val item = now.firstOrNull { !it.paused && it.torrent } ?: now.firstOrNull { !it.paused }
                        holder.box.post { last = item; if (holder.box.isAttachedToWindow) show(holder.box, item) }
                    }
                }
                holder.box.postDelayed(this, 2500)
            }
        }
        holder.tick = task
        task.run()
    }

    override fun onViewDetachedFromWindow(holder: VH) { holder.tick?.let(holder.box::removeCallbacks); holder.tick = null }

    private fun show(box: FrameLayout, item: DownloadsLook.Item?) {
        box.removeAllViews()
        if (item == null) return
        val c = box.context
        val dp = { n: Int -> Afterlight.dp(c, n) }
        val cyan = Neo.colour(c, R.color.neon_cyan)
        val card = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(12), dp(12), dp(12)); background = Neo.card(c, cyan)
            isFocusable = true; setOnClickListener { open() }
        }
        Neo.ripple(card, 24)
        card.addView(PercentRing(c, item.progress, cyan), LinearLayout.LayoutParams(dp(50), dp(50)))
        val words = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        words.addView(Neo.text(c, item.name.substringBeforeLast('.').ifBlank { item.name }, 15f, UiColors.text(c), 600))
        val sub = listOfNotNull(
            item.down.takeIf { it > 0 }?.let { c.getString(R.string.fp_dl_speed, android.text.format.Formatter.formatShortFileSize(c, it)) },
            if (item.down > 0 && item.left > 0) c.getString(R.string.fp_dl_time_left, formatTime(item.left / item.down * 1000L)) else null,
        ).joinToString(" · ").ifEmpty { c.getString(R.string.hd_downloading) }
        words.addView(Neo.text(c, sub, 13f, UiColors.muted(c)), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        card.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(13); marginEnd = dp(8) })
        if (item.torrent && item.hash.isNotEmpty()) card.addView(Neo.text(c, c.getString(R.string.fp_dl_watch_now), 13f, cyan, 700).apply {
            gravity = Gravity.CENTER; setPadding(dp(14), 0, dp(14), 0)
            setCompoundDrawablesRelative(c.getDrawable(R.drawable.ic_play)?.mutate()?.apply { setBounds(0, 0, dp(13), dp(13)); setTint(cyan) }, null, null, null)
            compoundDrawablePadding = dp(6)
            background = Afterlight.shape(c, ColorUtils.setAlphaComponent(cyan, 0x26), 22)
            isFocusable = true; setOnClickListener { watch(item.hash) }
        }, LinearLayout.LayoutParams(-2, dp(44)))
        box.addView(card, FrameLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), dp(12), dp(16), 0) })
    }

    companion object {
        private val reader = Executors.newSingleThreadExecutor()
        /** Kept so the card is there at once when Home is drawn again. */
        private var last: DownloadsLook.Item? = null
    }
}

private class PercentRing(c: Context, private val pct: Int, private val colour: Int) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = UiColors.text(c); textAlign = Paint.Align.CENTER; textSize = 12f * d; typeface = Fonts.body(c, 700) }
    init { contentDescription = "$pct%" }
    override fun onDraw(canvas: Canvas) {
        val w = 5 * d; val r = width / 2f - w / 2; val cx = width / 2f
        p.style = Paint.Style.STROKE; p.strokeWidth = w; p.strokeCap = Paint.Cap.ROUND
        p.color = ColorUtils.setAlphaComponent(UiColors.text(context), 0x22); canvas.drawCircle(cx, cx, r, p)
        p.color = colour; canvas.drawArc(cx - r, cx - r, cx + r, cx + r, -90f, 3.6f * pct, false, p)
        canvas.drawText("$pct%", cx, cx - (words.ascent() + words.descent()) / 2, words)
    }
}

/** "Your week": watch time of the last seven days. Shown once a minute has been watched. */
internal fun weekCard(days: List<Pair<Calendar, Long>>, open: () -> Unit) = BlockAdapter { c ->
    val dp = { n: Int -> Afterlight.dp(c, n) }
    val violet = Neo.colour(c, R.color.neon_violet)
    val total = days.sumOf { it.second }
    val top = days.maxBy { it.second }
    val outer = FrameLayout(c).apply { setPadding(dp(16), dp(18), dp(16), 0) }
    val card = LinearLayout(c).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(16)); background = Neo.card(c, violet)
        isFocusable = true; setOnClickListener { open() }
    }
    Neo.ripple(card, 24)
    val min = total / 60_000
    val length = if (min >= 60) c.getString(R.string.pl_len_hm, (min / 60).toInt(), (min % 60).toInt()) else c.getString(R.string.pl_len_m, min.toInt())
    val most = c.getString(R.string.wk_most, java.text.SimpleDateFormat("EEEE", java.util.Locale.getDefault()).format(top.first.time))
    val words = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    words.addView(Neo.text(c, c.getString(R.string.wk_title), 12f, violet, 600))
    words.addView(Neo.text(c, length, 24f, UiColors.text(c), 800), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(3) })
    words.addView(Neo.text(c, most, 13f, UiColors.muted(c), 400, 2), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
    card.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
    val narrow = android.icu.text.SimpleDateFormat("EEEEE", java.util.Locale.getDefault())
    days.forEach { (day, ms) ->
        val on = day === top.first
        card.addView(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
            addView(View(c).apply { background = Afterlight.shape(c, if (on) violet else ColorUtils.setAlphaComponent(violet, 0x80), 7) },
                LinearLayout.LayoutParams(dp(14), dp(5) + (dp(51) * ms / top.second.coerceAtLeast(1L)).toInt()))
            addView(Neo.text(c, narrow.format(day.time), 11f, if (on) UiColors.text(c) else UiColors.muted(c), 600).apply { gravity = Gravity.CENTER; ellipsize = null },
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) })
        }, LinearLayout.LayoutParams(dp(21), dp(80)))
    }
    card.contentDescription = c.getString(R.string.wk_title) + ": " + length + ", " + most
    outer.addView(card)
    outer
}

/** Old WhatsApp videos that can go. "Clean" opens the list; nothing is removed before the person agrees. */
internal fun cleanCard(count: Int, bytes: Long, open: () -> Unit) = BlockAdapter { c ->
    val dp = { n: Int -> Afterlight.dp(c, n) }
    val green = Neo.colour(c, R.color.neon_green)
    val outer = FrameLayout(c).apply { setPadding(dp(16), dp(12), dp(16), 0) }
    val card = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(12), dp(12), dp(12)); background = Neo.card(c) }
    card.addView(Neo.tile(c, R.drawable.ic_chat, green, 11), LinearLayout.LayoutParams(dp(46), dp(46)))
    val words = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    words.addView(Neo.text(c, c.getString(R.string.cl_free, formatSize(bytes)), 15f, UiColors.text(c), 600))
    words.addView(Neo.text(c, c.resources.getQuantityString(R.plurals.cl_old, count, count), 13f, UiColors.muted(c), 400, 2), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
    card.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(13); marginEnd = dp(8) })
    card.addView(Neo.text(c, c.getString(R.string.cl_clean), 13f, green, 700).apply {
        gravity = Gravity.CENTER; setPadding(dp(18), 0, dp(18), 0); background = Afterlight.shape(c, ColorUtils.setAlphaComponent(green, 0x26), 22)
        isFocusable = true; setOnClickListener { open() }
    }, LinearLayout.LayoutParams(-2, dp(44)))
    outer.addView(card)
    outer
}
