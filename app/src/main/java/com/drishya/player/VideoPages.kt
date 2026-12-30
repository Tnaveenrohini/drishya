package com.drishya.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide

/** The Videos tab: home, folders, playlists, and the small headers above the long lists. */
internal object VideoPages {
    private fun lp(w: Int, h: Int, top: Int = 0, c: Context? = null) = LinearLayout.LayoutParams(w, h).apply { c?.let { topMargin = Neo.dp(it, top) } }

    /** The video to go on with (or the newest one), large. */
    fun hero(v: Video, saved: Long?, play: (View) -> Unit, hold: () -> Unit) = One { c ->
        fun dp(n: Int) = Neo.dp(c, n)
        Neo.column(c).apply {
            setPadding(dp(20), 0, dp(20), dp(4))
            val art = WideFrameLayout(c)
            art.addView(Neo.picture(c, v.uri, 24), FrameLayout.LayoutParams(-1, -1))
            v.quality?.takeIf { it.isNotBlank() }?.let { q ->
                art.addView(Neo.text(c, q, 13f, Color.WHITE, 600).apply {
                    setPadding(dp(10), dp(4), dp(10), dp(4)); background = Neo.box(c, null, 13, 0xB308090D.toInt())
                }, FrameLayout.LayoutParams(-2, -2).apply { setMargins(dp(14), dp(14), 0, 0) })
            }
            addView(art, lp(-1, -2))
            val words = Neo.column(c)
            words.addView(Neo.head(c, v.title, 20f).apply { maxLines = 2 })
            words.addView(Neo.text(c, when {
                saved != null && v.durationMs > 0 -> c.getString(R.string.time_left, Neo.length(c, v.durationMs - saved))
                saved != null -> c.getString(R.string.paused_at, formatTime(saved))
                else -> about(v)
            }, 15f, UiColors.muted(c)), lp(-1, -2, 2, c))
            addView(Neo.row(c).apply {
                addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(14) })
                addView(Neo.disc(c, 56, UiColors.accent(c), c.getString(if (saved != null) R.string.resume else R.string.play) + ", " + v.title) { play(art) }
                    .also { NeonIcons.greet(it) }, LinearLayout.LayoutParams(dp(56), dp(56)))
            }, lp(-1, -2, 12, c))
            if (saved != null && v.durationMs > 0) addView(PopcornLine(c).apply {
                part = saved.toFloat() / v.durationMs
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, lp(-1, dp(28), 12, c))
            art.isFocusable = false
            art.setOnClickListener { play(art) }
            art.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            art.setOnLongClickListener { hold(); true }
        }
    }

    fun unfinished(v: Video, saved: Long, play: (View) -> Unit, more: () -> Unit) = One { c ->
        FrameLayout(c).apply {
            setPadding(Neo.dp(c, 20), Neo.dp(c, 14), Neo.dp(c, 12), 0)
            addView(videoLine(c, v.title,
                if (v.durationMs > 0) c.getString(R.string.time_left, Neo.length(c, v.durationMs - saved)) else c.getString(R.string.paused_at, formatTime(saved)),
                v.uri, if (v.durationMs > 0) saved.toFloat() / v.durationMs else null, { more() }, play))
        }
    }

    fun section(title: CharSequence, action: CharSequence? = null, color: (Context) -> Int = { Neo.pink(it) }, act: () -> Unit = {}) = One { c ->
        Neo.row(c).apply {
            setPadding(Neo.dp(c, 20), Neo.dp(c, 18), Neo.dp(c, 12), Neo.dp(c, 4))
            addView(Neo.head(c, title, 20f), LinearLayout.LayoutParams(0, -2, 1f))
            if (action != null) addView(Neo.text(c, action, 15f, color(c), 600).apply {
                gravity = Gravity.CENTER; minHeight = Neo.dp(c, 44); setPadding(Neo.dp(c, 8), 0, Neo.dp(c, 8), 0)
                isFocusable = true; Neo.asButton(this); setOnClickListener { act() }
            }) else minimumHeight = Neo.dp(c, 44)
        }
    }

    /** Sideways row of the newest videos. */
    fun shelf(videos: List<Video>, open: (Int, View) -> Unit, hold: (Int) -> Unit) = One { c ->
        fun dp(n: Int) = Neo.dp(c, n)
        RecyclerView(c).apply {
            layoutManager = LinearLayoutManager(c, LinearLayoutManager.HORIZONTAL, false)
            clipToPadding = false
            setPadding(dp(20), dp(4), dp(6), dp(8))
            adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount() = videos.size
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                    val col = Neo.column(c).apply { isFocusable = true }
                    col.addView(Neo.picture(c, null, 16), LinearLayout.LayoutParams(-1, dp(96)))
                    col.addView(Neo.text(c, "", 15f, weight = 600), lp(-1, -2, 8, c))
                    col.addView(Neo.text(c, "", 14f, UiColors.muted(c)), lp(-1, -2, 1, c))
                    col.layoutParams = RecyclerView.LayoutParams(dp(168), -2).apply { marginEnd = dp(14) }
                    return object : RecyclerView.ViewHolder(col) {}
                }
                override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
                    val col = h.itemView as LinearLayout
                    val img = col.getChildAt(0) as ImageView
                    runCatching { Glide.with(img).load(videos[i].uri).centerCrop().into(img) }
                    (col.getChildAt(1) as TextView).text = videos[i].title
                    (col.getChildAt(2) as TextView).text = about(videos[i])
                    col.setOnClickListener { open(i, img) }
                    col.setOnLongClickListener { hold(i); true }
                }
            }
        }
    }

    private fun about(v: Video) = listOfNotNull(v.quality?.takeIf { it.isNotBlank() }, formatTime(v.durationMs).takeIf { v.durationMs > 0 }).joinToString(" · ")

    // ---- folders

    private class Shares(c: Context, private val parts: List<Pair<Float, Int>>) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(canvas: Canvas) {
            val gap = Neo.dp(context, 4).toFloat()
            val room = width - gap * (parts.size - 1)
            val r = height / 2f
            var x = 0f
            if (layoutDirection == LAYOUT_DIRECTION_RTL) canvas.scale(-1f, 1f, width / 2f, 0f)
            parts.forEach { (share, color) ->
                val w = room * share
                p.color = color
                canvas.drawRoundRect(x, 0f, x + w, height.toFloat(), r, r, p)
                x += w + gap
            }
        }
    }

    fun folderTotals(videos: Int, folders: Int, bytes: Long, biggest: List<Long>) = One { c ->
        fun dp(n: Int) = Neo.dp(c, n)
        Neo.column(c).apply {
            setPadding(dp(20), 0, dp(20), dp(10))
            addView(LinearLayout(c).apply {
                isBaselineAligned = true
                addView(Neo.head(c, videos.toString(), 40f))
                addView(Neo.text(c, c.getString(R.string.pg_in_folders, folders), 16f), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10); marginEnd = dp(8) })
                addView(Neo.text(c, formatSize(bytes), 15f, UiColors.muted(c)))
            })
            val sum = bytes.coerceAtLeast(1L).toFloat()
            val top = biggest.filter { it > 0 }.take(3).map { (it / sum).coerceAtLeast(.02f) }
            val rest = 1f - top.sum()
            val colours = listOf(Neo.cyan(c), Neo.pink(c), Neo.yellow(c))
            val parts = top.mapIndexed { i, s -> s to colours[i] } + if (rest > .01f) listOf(rest to UiColors.line(c)) else emptyList()
            val all = parts.sumOf { it.first.toDouble() }.toFloat().coerceAtLeast(.01f)
            if (parts.isNotEmpty()) addView(Shares(c, parts.map { it.first / all to it.second }), lp(-1, dp(8), 8, c))
        }
    }

    /** Outlined square icon, name, a small line, an optional yellow note and a chevron. Used by folders, search results and servers. */
    class Tiles(private val rows: List<Row>, private val color: ((Context, Int) -> Int)? = null) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = rows.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val c = parent.context
            fun dp(n: Int) = Neo.dp(c, n)
            val row = Neo.row(c).apply { setPadding(dp(20), dp(6), dp(20), dp(6)); isFocusable = true; background = Neo.press(c, null, 0); layoutParams = RecyclerView.LayoutParams(-1, -2) }
            row.addView(Neo.icon(c, R.drawable.pi_folder, 0).apply { setPadding(dp(14), dp(14), dp(14), dp(14)) }, LinearLayout.LayoutParams(dp(52), dp(52)))
            row.addView(Neo.column(c).apply {
                addView(Neo.text(c, "", 16f, weight = 600))
                addView(Neo.text(c, "", 14f, UiColors.muted(c)), lp(-1, -2, 1, c))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14); marginEnd = dp(10) })
            row.addView(Neo.text(c, "", 14f, Neo.yellow(c), 600))
            row.addView(Neo.icon(c, R.drawable.pi_next, UiColors.muted(c)), LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(12) })
            Neo.asButton(row)
            return object : RecyclerView.ViewHolder(row) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
            val row = h.itemView as LinearLayout
            val c = row.context
            val r = rows[i]
            val tint = color?.invoke(c, i) ?: when (i % 6) { 0 -> Neo.cyan(c); 1 -> Neo.pink(c); 2 -> Neo.yellow(c); 3 -> Neo.violet(c); 4 -> Neo.green(c); else -> UiColors.muted(c) }
            (row.getChildAt(0) as ImageView).apply {
                setImageResource(r.icon); imageTintList = android.content.res.ColorStateList.valueOf(tint); background = Neo.box(c, tint, 16)
            }
            val words = row.getChildAt(1) as LinearLayout
            (words.getChildAt(0) as TextView).text = r.name
            (words.getChildAt(1) as TextView).apply { text = r.sub; visibility = if (r.sub.isEmpty()) View.GONE else View.VISIBLE }
            (row.getChildAt(2) as TextView).text = r.badge.orEmpty()
            row.setOnClickListener { r.onClick() }
            val hold = r.onLongClick
            if (hold != null) row.setOnLongClickListener { hold(); true } else { row.setOnLongClickListener(null); row.isLongClickable = false }
        }
    }

    // ---- playlists

    class Shelf(val name: String, val videos: List<Video>, val open: () -> Unit, val play: () -> Unit, val hold: (() -> Unit)?)

    class Playlists(private val lists: List<Shelf>, private val create: () -> Unit) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = lists.size + 1
        override fun getItemViewType(position: Int) = if (position < lists.size) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val c = parent.context
            fun dp(n: Int) = Neo.dp(c, n)
            val box: View = if (viewType == 1) FrameLayout(c).apply {
                setPadding(dp(20), dp(16), dp(20), dp(16))
                addView(Neo.pill(c, c.getString(R.string.new_playlist), Neo.pink(c), icon = R.drawable.pi_plusline) { create() }, FrameLayout.LayoutParams(-1, dp(52)))
            } else Neo.column(c).apply { setPadding(dp(20), dp(14), dp(20), 0) }
            box.layoutParams = RecyclerView.LayoutParams(-1, -2)
            return object : RecyclerView.ViewHolder(box) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
            val p = lists.getOrNull(i) ?: return
            val col = h.itemView as LinearLayout
            val c = col.context
            fun dp(n: Int) = Neo.dp(c, n)
            val color = when (i % 3) { 0 -> Neo.pink(c); 1 -> Neo.cyan(c); else -> Neo.yellow(c) }
            col.removeAllViews()
            val sub = c.resources.getQuantityString(R.plurals.pl_videos, p.videos.size, p.videos.size) +
                if (p.videos.isEmpty()) "" else " · " + Neo.length(c, p.videos.sumOf { it.durationMs.coerceAtLeast(0L) })
            col.addView(Neo.row(c).apply {
                addView(Neo.column(c).apply {
                    addView(Neo.head(c, p.name, 18f))
                    addView(Neo.text(c, sub, 14f, UiColors.muted(c)), lp(-1, -2, 1, c))
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(12) })
                if (p.videos.isNotEmpty()) addView(Neo.disc(c, 44, color, c.getString(R.string.play) + ", " + p.name, outlined = true) { p.play() }, LinearLayout.LayoutParams(dp(44), dp(44)))
            }, lp(-1, -2))
            if (p.videos.isNotEmpty()) col.addView(LinearLayout(c).apply {
                for (k in 0 until 3) addView(p.videos.getOrNull(k)?.let { Neo.picture(c, it.uri, 12) } ?: View(c).apply { background = Neo.box(c, UiColors.line(c), 12) },
                    LinearLayout.LayoutParams(0, dp(58), 1f).apply { if (k > 0) marginStart = dp(6) })
            }, lp(-1, -2, 10, c))
            col.addView(Neo.dashes(c), lp(-1, -2, 18, c))
            col.isFocusable = true
            col.contentDescription = p.name + ", " + sub
            col.setOnClickListener { p.open() }
            val hold = p.hold
            if (hold != null) col.setOnLongClickListener { hold(); true } else { col.setOnLongClickListener(null); col.isLongClickable = false }
        }
    }

    // ---- headers above long lists

    /** "45 videos" and, on the right, how they are sorted. */
    fun count(text: CharSequence, sort: CharSequence? = null, onSort: () -> Unit = {}) = One { c ->
        Neo.row(c).apply {
            setPadding(Neo.dp(c, 20), 0, Neo.dp(c, 20), Neo.dp(c, 4))
            minimumHeight = Neo.dp(c, 44)
            addView(Neo.text(c, text, 15f, UiColors.muted(c), lines = 2), LinearLayout.LayoutParams(0, -2, 1f))
            if (sort != null) addView(Neo.text(c, sort, 15f, weight = 600).apply {
                gravity = Gravity.CENTER; minHeight = Neo.dp(c, 44)
                setCompoundDrawablesRelative(Neo.inlineIcon(c, R.drawable.pi_sort, UiColors.text(c)), null, null, null)
                compoundDrawablePadding = Neo.dp(c, 8)
                isFocusable = true; Neo.asButton(this); setOnClickListener { onSort() }
            })
        }
    }

    /** Play all and Shuffle, with the size of the list under them. */
    fun playAll(sub: CharSequence?, color: (Context) -> Int, play: () -> Unit, shuffle: () -> Unit) = One { c ->
        Neo.column(c).apply {
            setPadding(Neo.dp(c, 20), 0, Neo.dp(c, 20), Neo.dp(c, 6))
            addView(LinearLayout(c).apply {
                addView(Neo.pill(c, c.getString(R.string.pg_play_all), color(c), icon = R.drawable.neon_play, tinted = true) { play() }, LinearLayout.LayoutParams(0, Neo.dp(c, 50), 1f))
                addView(Neo.pill(c, c.getString(R.string.pl_shuffle), UiColors.text(c), UiColors.line(c), R.drawable.neon_shuffle) { shuffle() },
                    LinearLayout.LayoutParams(0, Neo.dp(c, 50), 1f).apply { marginStart = Neo.dp(c, 10) })
            })
            if (sub != null) addView(Neo.text(c, sub, 14f, UiColors.muted(c)), lp(-1, -2, 14, c))
        }
    }

    /** Outlined chips that scroll sideways. */
    fun chips(labels: List<Pair<String, Boolean>>, color: (Context) -> Int, pick: (Int) -> Unit) = One { c ->
        HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(Neo.dp(c, 20), Neo.dp(c, 4), Neo.dp(c, 12), Neo.dp(c, 4))
            addView(LinearLayout(c).apply {
                labels.forEachIndexed { i, (l, on) -> addView(chip(c, l, on, color(c)).apply { setOnClickListener { pick(i) } },
                    LinearLayout.LayoutParams(-2, Neo.dp(c, 44)).apply { marginEnd = Neo.dp(c, 8) }) }
            })
        }
    }

    fun chip(c: Context, label: CharSequence, on: Boolean, color: Int) = Neo.text(c, label, 15f, if (on) color else UiColors.text(c), 600).apply {
        gravity = Gravity.CENTER
        setPadding(Neo.dp(c, 16), 0, Neo.dp(c, 16), 0)
        minWidth = Neo.dp(c, 48)
        background = Neo.press(c, if (on) color else UiColors.line(c), 22)
        isSelected = on
        isFocusable = true
        Neo.asButton(this)
    }

    /** [text] with every word of the search in the tab's colour. */
    fun marked(text: String, words: List<String>, color: Int): CharSequence {
        if (words.isEmpty()) return text
        val s = SpannableString(text)
        words.forEach { w ->
            var at = text.indexOf(w, ignoreCase = true)
            while (at >= 0) {
                s.setSpan(ForegroundColorSpan(color), at, at + w.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                at = text.indexOf(w, at + w.length, ignoreCase = true)
            }
        }
        return s
    }
}
