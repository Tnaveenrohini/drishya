package com.drishya.player

import android.content.Context
import android.content.SharedPreferences
import android.util.AttributeSet
import android.widget.FrameLayout
import android.graphics.Typeface
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import java.text.DateFormat
import java.util.Date

/** Home list row (thumbnail + name + date + ⋮), selection mode tho. */
class VideoRowAdapter(
    private val videos: List<Video>,
    private val resume: SharedPreferences,
    private val isNew: (Video) -> Boolean,
    private val selected: MutableSet<String>,
    private val selecting: () -> Boolean,
    private val onClick: (Int) -> Unit,
    private val onLongClick: (Int) -> Unit,
    private val onMore: (Int) -> Unit,
) : RecyclerView.Adapter<VideoRowAdapter.VH>() {

    private val dateFormat = DateFormat.getDateInstance(DateFormat.LONG)

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val thumb: ImageView = v.findViewById(R.id.thumb)
        val badge: TextView = v.findViewById(R.id.badge)
        val duration: TextView = v.findViewById(R.id.duration)
        val bar: View = v.findViewById(R.id.resume_bar)
        val track: View = v.findViewById(R.id.resume_track)
        val name: TextView = v.findViewById(R.id.video_name)
        val meta: TextView = v.findViewById(R.id.video_meta)
        val more: ImageButton = v.findViewById(R.id.item_more)
        val check: ImageView = v.findViewById(R.id.item_check)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val vh = VH(LayoutInflater.from(parent.context).inflate(R.layout.item_video_row, parent, false))
        vh.thumb.clipToOutline = true
        return vh
    }

    override fun getItemCount() = videos.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val v = videos[position]
        val key = v.uri.toString()
        h.name.text = v.name
        h.duration.text = formatTime(v.durationMs)
        val date = if (v.dateAdded > 0) dateFormat.format(Date(v.dateAdded * 1000)) else ""
        h.meta.text = listOf(date, formatSize(v.sizeBytes)).filter { it.isNotEmpty() }.joinToString(" · ")
        h.badge.visibility = if (isNew(v)) View.VISIBLE else View.GONE
        val saved = resume.getLong(key, 0L)
        if (saved > 5000 && v.durationMs > 0) {
            h.bar.visibility = View.VISIBLE
            h.bar.pivotX = 0f
            h.bar.scaleX = (saved.toFloat() / v.durationMs).coerceIn(0.02f, 1f)
            h.track.visibility = View.VISIBLE
        } else {
            h.bar.visibility = View.GONE
            h.track.visibility = View.GONE
        }
        Glide.with(h.thumb).load(v.uri).centerCrop().placeholder(R.drawable.bg_thumb).into(h.thumb)

        if (selecting()) {
            h.more.visibility = View.GONE
            h.check.visibility = View.VISIBLE
            h.check.setImageResource(
                if (key in selected) R.drawable.ic_check_box else R.drawable.ic_check_box_blank
            )
        } else {
            h.more.visibility = View.VISIBLE
            h.check.visibility = View.GONE
        }
        h.itemView.setOnClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) onClick(p)
        }
        h.itemView.setOnLongClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) onLongClick(p)
            true
        }
        h.more.setOnClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) onMore(p)
        }
    }
}

data class Row(
    val name: String,
    val sub: String,
    val icon: Int,
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)? = null,
    val letter: String? = null,      // album art badulu pedda letter
    val playing: Boolean = false,    // ippudu play avuthunna paata
)

class RowAdapter(private val rows: List<Row>) : RecyclerView.Adapter<RowAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val icon: ImageView = v.findViewById(R.id.row_icon)
        val name: TextView = v.findViewById(R.id.row_name)
        val sub: TextView = v.findViewById(R.id.row_sub)
        val letter: TextView = v.findViewById(R.id.row_letter)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_row, parent, false))

    override fun getItemCount() = rows.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val r = rows[position]
        h.name.text = r.name
        h.sub.text = r.sub
        h.sub.visibility = if (r.sub.isEmpty()) View.GONE else View.VISIBLE
        when {
            r.playing -> {
                h.letter.visibility = View.GONE
                h.icon.setImageResource(R.drawable.ic_equalizer)
                h.icon.setBackgroundResource(R.drawable.bg_chip_on)
                h.icon.imageTintList = android.content.res.ColorStateList.valueOf(0xFF000000.toInt())
            }
            r.letter != null -> {
                h.icon.setImageDrawable(null)
                h.icon.setBackgroundResource(R.drawable.bg_card)
                h.letter.visibility = View.VISIBLE
                h.letter.text = r.letter
            }
            else -> {
                h.letter.visibility = View.GONE
                h.icon.setBackgroundResource(R.drawable.bg_card)
                h.icon.imageTintList = android.content.res.ColorStateList.valueOf(0xFFE3336E.toInt())
                h.icon.setImageResource(r.icon)
            }
        }
        h.itemView.setOnClickListener { r.onClick() }
        val long = r.onLongClick
        if (long != null) {
            h.itemView.setOnLongClickListener { long(); true }
        } else {
            h.itemView.setOnLongClickListener(null)
            h.itemView.isLongClickable = false
        }
    }
}

data class QueueItem(val uri: Uri, val title: String, val sub: String)

/** Player lo right side "Playlist" panel. */
class QueueAdapter(
    private val items: List<QueueItem>,
    private val current: Int,
    private val nowPlaying: String,
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<QueueAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val thumb: ImageView = v.findViewById(R.id.q_thumb)
        val title: TextView = v.findViewById(R.id.q_title)
        val sub: TextView = v.findViewById(R.id.q_sub)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val vh = VH(LayoutInflater.from(parent.context).inflate(R.layout.item_queue, parent, false))
        vh.thumb.clipToOutline = true
        return vh
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val it = items[position]
        val isCurrent = position == current
        h.title.text = it.title
        h.title.setTextColor(if (isCurrent) 0xFFFFFFFF.toInt() else 0xFFCFCFCF.toInt())
        h.title.setTypeface(null, if (isCurrent) Typeface.BOLD else Typeface.NORMAL)
        h.sub.text = if (isCurrent) "▶  $nowPlaying" else it.sub
        if (it.uri.scheme == "content" || it.uri.scheme == "file") {
            Glide.with(h.thumb).load(it.uri).centerCrop().placeholder(R.drawable.bg_thumb).into(h.thumb)
        } else {
            Glide.with(h.thumb).clear(h.thumb)
            h.thumb.setImageDrawable(null)
        }
        h.itemView.setOnClickListener { onClick(h.bindingAdapterPosition) }
    }
}

/** Width, height lo chinnadhi tisukuni square ga untundi (max 340dp) — music cover kosam. */
class SquareFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val max = (340 * resources.displayMetrics.density).toInt()
        var size = if (h > 0) minOf(w, h) else w
        size = minOf(size, max)
        val spec = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
        super.onMeasure(spec, spec)
    }
}


/** 16:9 box (Continue watching card kosam). */
class WideFrameLayout @JvmOverloads constructor(
    context: android.content.Context,
    attrs: android.util.AttributeSet? = null,
) : android.widget.FrameLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = View.MeasureSpec.getSize(widthMeasureSpec)
        super.onMeasure(
            widthMeasureSpec,
            View.MeasureSpec.makeMeasureSpec(w * 9 / 16, View.MeasureSpec.EXACTLY),
        )
    }
}

/** Videos list paina pedda "Continue watching" card. */
class ContinueAdapter(
    private val video: Video,
    private val savedMs: Long,
    private val sub: String,
    private val onClick: () -> Unit,
) : RecyclerView.Adapter<ContinueAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val card: View = v.findViewById(R.id.cw_card)
        val thumb: ImageView = v.findViewById(R.id.cw_thumb)
        val title: TextView = v.findViewById(R.id.cw_title)
        val sub: TextView = v.findViewById(R.id.cw_sub)
        val progress: View = v.findViewById(R.id.cw_progress)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val vh = VH(LayoutInflater.from(parent.context).inflate(R.layout.item_continue, parent, false))
        vh.card.clipToOutline = true
        return vh
    }

    override fun getItemCount() = 1

    override fun onBindViewHolder(h: VH, position: Int) {
        h.title.text = video.name
        h.sub.text = sub
        h.progress.pivotX = 0f
        h.progress.scaleX = if (video.durationMs > 0) (savedMs.toFloat() / video.durationMs).coerceIn(0.02f, 1f) else 0f
        Glide.with(h.thumb).load(video.uri).centerCrop().into(h.thumb)
        h.card.setOnClickListener { onClick() }
    }
}

// ---------------------------------------------------------------- Home: chips + shelves

/** Home "Categories": colour tiles (icon + label) — All · Movies · WhatsApp · Camera … */
class ChipsAdapter(
    private val labels: List<String>,
    private val selected: Int,
    private val icons: List<Int> = emptyList(),
    private val onPick: (Int) -> Unit,
) : RecyclerView.Adapter<ChipsAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val row: android.widget.LinearLayout = v.findViewById(R.id.chips_row)
    }

    // tile background, icon colour (pastel palette from the design)
    private val palette = listOf(
        0xFFFDE2EC.toInt() to 0xFFE3336E.toInt(),
        0xFFE2F3F2.toInt() to 0xFF1F7A78.toInt(),
        0xFFFDEBDD.toInt() to 0xFFE8731C.toInt(),
        0xFFEFE7FB.toInt() to 0xFF7B4FD0.toInt(),
        0xFFFCE4E8.toInt() to 0xFFE0435E.toInt(),
        0xFFE4F6EA.toInt() to 0xFF1E9E57.toInt(),
    )

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_chips, parent, false))

    override fun getItemCount() = 1

    override fun onBindViewHolder(h: VH, position: Int) {
        val c = h.itemView.context
        val d = c.resources.displayMetrics.density
        h.row.removeAllViews()
        labels.forEachIndexed { i, label ->
            val on = i == selected
            val (bg, tint) = palette[i % palette.size]
            val tile = android.widget.LinearLayout(c)
            tile.orientation = android.widget.LinearLayout.VERTICAL
            tile.gravity = android.view.Gravity.CENTER
            tile.background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 18 * d
                setColor(if (on) 0xFFFFFFFF.toInt() else bg)
                if (on) setStroke((2 * d).toInt(), 0xFFE3336E.toInt())
            }
            tile.isClickable = true
            tile.isFocusable = true
            tile.setOnClickListener { onPick(i) }
            val icon = ImageView(c)
            icons.getOrNull(i)?.let { icon.setImageResource(it) }
            icon.imageTintList = android.content.res.ColorStateList.valueOf(tint)
            tile.addView(icon, android.widget.LinearLayout.LayoutParams((30 * d).toInt(), (30 * d).toInt()))
            val t = TextView(c)
            t.text = label
            t.textSize = 13f
            t.maxLines = 1
            t.ellipsize = android.text.TextUtils.TruncateAt.END
            t.gravity = android.view.Gravity.CENTER
            t.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
            t.setTextColor(if (on) 0xFFE3336E.toInt() else 0xFF1C1B1F.toInt())
            val tl = android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            tl.topMargin = (8 * d).toInt()
            tile.addView(t, tl)
            tile.setPadding((6 * d).toInt(), 0, (6 * d).toInt(), 0)
            val lp = android.widget.LinearLayout.LayoutParams((84 * d).toInt(), (92 * d).toInt())
            lp.marginEnd = (10 * d).toInt()
            h.row.addView(tile, lp)
        }
    }
}

/** Okka horizontal shelf: title + See all + cards. */
class ShelfAdapter(
    private val title: String,
    private val videos: List<Video>,
    private val resume: SharedPreferences,
    private val portrait: Boolean,
    private val isNew: (Video) -> Boolean,
    private val onSeeAll: (() -> Unit)?,
    private val onClick: (Int) -> Unit,
    private val onLongClick: (Int) -> Unit,
) : RecyclerView.Adapter<ShelfAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.shelf_title)
        val more: TextView = v.findViewById(R.id.shelf_more)
        val list: RecyclerView = v.findViewById(R.id.shelf_list)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val vh = VH(LayoutInflater.from(parent.context).inflate(R.layout.item_shelf, parent, false))
        vh.list.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(
            parent.context, androidx.recyclerview.widget.LinearLayoutManager.HORIZONTAL, false
        )
        return vh
    }

    override fun getItemCount() = 1

    override fun onBindViewHolder(h: VH, position: Int) {
        h.title.text = title
        h.more.visibility = if (onSeeAll != null) View.VISIBLE else View.GONE
        h.more.setOnClickListener { onSeeAll?.invoke() }
        h.list.adapter = CardAdapter()
    }

    private inner class CardAdapter : RecyclerView.Adapter<CardAdapter.CH>() {
        inner class CH(v: View) : RecyclerView.ViewHolder(v) {
            val box: View = v.findViewById(R.id.sc_box)
            val thumb: ImageView = v.findViewById(R.id.sc_thumb)
            val badge: View = v.findViewById(R.id.sc_new)
            val dur: TextView = v.findViewById(R.id.sc_dur)
            val track: View = v.findViewById(R.id.sc_track)
            val prog: View = v.findViewById(R.id.sc_prog)
            val name: TextView = v.findViewById(R.id.sc_name)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_shelf_card, parent, false)
            val d = parent.resources.displayMetrics.density
            if (portrait) {
                v.layoutParams = v.layoutParams.apply { width = (112 * d).toInt() }
                v.findViewById<View>(R.id.sc_box).layoutParams.height = (156 * d).toInt()
            }
            val ch = CH(v)
            ch.box.clipToOutline = true
            return ch
        }

        override fun getItemCount() = videos.size

        override fun onBindViewHolder(h: CH, position: Int) {
            val v = videos[position]
            h.name.text = v.name
            h.dur.text = formatTime(v.durationMs)
            h.badge.visibility = if (isNew(v)) View.VISIBLE else View.GONE
            val saved = resume.getLong(v.uri.toString(), 0L)
            if (saved > 5000 && v.durationMs > 0) {
                h.track.visibility = View.VISIBLE
                h.prog.visibility = View.VISIBLE
                h.prog.pivotX = 0f
                h.prog.scaleX = (saved.toFloat() / v.durationMs).coerceIn(0.02f, 1f)
            } else {
                h.track.visibility = View.GONE
                h.prog.visibility = View.GONE
            }
            Glide.with(h.thumb).load(v.uri).centerCrop().into(h.thumb)
            h.itemView.setOnClickListener {
                val p = h.bindingAdapterPosition
                if (p != RecyclerView.NO_POSITION) onClick(p)
            }
            h.itemView.setOnLongClickListener {
                val p = h.bindingAdapterPosition
                if (p != RecyclerView.NO_POSITION) onLongClick(p)
                true
            }
        }
    }
}

/** List lo chinna section heading ("All videos"). */
class SectionTitleAdapter(private val title: String) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        object : RecyclerView.ViewHolder(
            LayoutInflater.from(parent.context).inflate(R.layout.item_section_title, parent, false)
        ) {}

    override fun getItemCount() = 1

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        h.itemView.findViewById<TextView>(R.id.section_title).text = title
    }
}

// ---------------------------------------------------------------- Home: Lotus header + continue card

class HeroAdapter(
    private val items: List<Video>,
    private val label: (Video) -> String,
    private val meta: (Video) -> String,
    private val buttonText: String,
    private val onResume: (Int) -> Unit,
    private val onAdd: (Video) -> Unit,
    private val onInfo: (Video) -> Unit,
    private val onSearch: () -> Unit,
    private val onMenu: (View) -> Unit,
    /** Status bar height (px): header danikinda modalavuthundi. */
    private val topInset: () -> Int = { 0 },
    /** 0..1 — enta chusaru (progress bar + %). */
    private val progress: (Video) -> Float = { 0f },
) : RecyclerView.Adapter<HeroAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val pager: RecyclerView = v.findViewById(R.id.hero_pager)
        val card: View = v.findViewById(R.id.hero_card)
        val dots: android.widget.LinearLayout = v.findViewById(R.id.hero_dots)
        val search: View = v.findViewById(R.id.hero_search)
        val menu: View = v.findViewById(R.id.hero_menu)
        val bar: View = v.findViewById(R.id.hero_bar)
        val resume: TextView = v.findViewById(R.id.hero_resume)
        val add: View = v.findViewById(R.id.hero_add)
        val info: View = v.findViewById(R.id.hero_info)
        val snap = androidx.recyclerview.widget.PagerSnapHelper()
        var current = 0
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val vh = VH(LayoutInflater.from(parent.context).inflate(R.layout.item_hero, parent, false))
        vh.card.clipToOutline = true
        vh.pager.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(
            parent.context, androidx.recyclerview.widget.LinearLayoutManager.HORIZONTAL, false
        )
        vh.snap.attachToRecyclerView(vh.pager)
        vh.pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return
                val v = vh.snap.findSnapView(rv.layoutManager) ?: return
                vh.current = rv.getChildAdapterPosition(v).coerceAtLeast(0)
                setDots(vh, vh.current)
            }
        })
        val d = parent.resources.displayMetrics.density
        val icon = androidx.core.content.ContextCompat.getDrawable(parent.context, R.drawable.ic_play)?.mutate()
        icon?.setTint(0xFFFFFFFF.toInt())
        icon?.setBounds(0, 0, (20 * d).toInt(), (20 * d).toInt())
        vh.resume.setCompoundDrawablesRelative(icon, null, null, null)
        return vh
    }

    override fun getItemCount() = 1

    private fun setDots(h: VH, sel: Int) {
        val d = h.itemView.resources.displayMetrics.density
        h.dots.removeAllViews()
        if (items.size < 2) return
        items.indices.forEach { i ->
            val dot = View(h.itemView.context)
            dot.background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 3 * d
                setColor(if (i == sel) 0xFFE3336E.toInt() else 0xFFE6D3DB.toInt())
            }
            val lp = android.widget.LinearLayout.LayoutParams(((if (i == sel) 18 else 6) * d).toInt(), (6 * d).toInt())
            lp.marginStart = (3 * d).toInt()
            lp.marginEnd = (3 * d).toInt()
            h.dots.addView(dot, lp)
        }
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        (h.bar.layoutParams as android.view.ViewGroup.MarginLayoutParams).topMargin = topInset()
        h.bar.requestLayout()
        h.search.setOnClickListener { onSearch() }
        h.menu.setOnClickListener { onMenu(it) }
        h.resume.text = buttonText
        h.current = 0
        h.resume.setOnClickListener { if (items.isNotEmpty()) onResume(h.current.coerceIn(0, items.size - 1)) }
        h.add.setOnClickListener { items.getOrNull(h.current)?.let(onAdd) }
        h.info.setOnClickListener { items.getOrNull(h.current)?.let(onInfo) }
        h.pager.adapter = PageAdapter()
        setDots(h, 0)
    }

    private inner class PageAdapter : RecyclerView.Adapter<PageAdapter.PH>() {
        inner class PH(v: View) : RecyclerView.ViewHolder(v) {
            val thumb: ImageView = v.findViewById(R.id.hp_thumb)
            val label: TextView = v.findViewById(R.id.hp_label)
            val title: TextView = v.findViewById(R.id.hp_title)
            val meta: TextView = v.findViewById(R.id.hp_meta)
            val more: View = v.findViewById(R.id.hp_more)
            val play: View = v.findViewById(R.id.hp_play)
            val prog: View = v.findViewById(R.id.hp_progress)
            val pct: TextView = v.findViewById(R.id.hp_pct)
            val full: View = v.findViewById(R.id.hp_full)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            PH(LayoutInflater.from(parent.context).inflate(R.layout.item_hero_page, parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(h: PH, position: Int) {
            val v = items[position]
            h.label.text = label(v).substringBefore(" · ")
            h.title.text = v.name.substringBeforeLast('.')
            h.meta.text = meta(v)
            val p = progress(v).coerceIn(0f, 1f)
            h.prog.pivotX = 0f
            h.prog.scaleX = if (p > 0f) p.coerceAtLeast(0.02f) else 0f
            h.pct.text = if (p > 0f) "${(p * 100).toInt()}%" else ""
            Glide.with(h.thumb).load(v.uri).centerCrop().into(h.thumb)
            val open = View.OnClickListener { onResume(h.bindingAdapterPosition) }
            h.thumb.setOnClickListener(open)
            h.play.setOnClickListener(open)
            h.full.setOnClickListener(open)
            h.more.setOnClickListener { onInfo(v) }
        }
    }
}

/** Folders · Playlists · Recent quick buttons (home lo tabs badulu). */
class QuickLinksAdapter(
    private val labels: List<String>,
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        object : RecyclerView.ViewHolder(
            LayoutInflater.from(parent.context).inflate(R.layout.item_quick_links, parent, false)
        ) {}

    override fun getItemCount() = 1

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        val ids = listOf(
            Triple(R.id.ql_folders, R.id.ql_folders_t, R.id.ql_folders_c),
            Triple(R.id.ql_playlists, R.id.ql_playlists_t, R.id.ql_playlists_c),
            Triple(R.id.ql_recent, R.id.ql_recent_t, R.id.ql_recent_c),
        )
        ids.forEachIndexed { i, (card, title, count) ->
            val parts = labels[i].split("\n", limit = 2)
            h.itemView.findViewById<TextView>(title).text = parts[0]
            h.itemView.findViewById<TextView>(count).text = parts.getOrElse(1) { "" }
            h.itemView.findViewById<View>(card).setOnClickListener { onClick(i) }
        }
    }
}


/** Music list paina "Shuffle all" pedda button. */
class ShuffleHeaderAdapter(private val label: String, private val onClick: () -> Unit) :
    RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        object : RecyclerView.ViewHolder(
            LayoutInflater.from(parent.context).inflate(R.layout.item_shuffle_header, parent, false)
        ) {}

    override fun getItemCount() = 1

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        val b = h.itemView.findViewById<TextView>(R.id.shuffle_btn)
        b.text = label
        b.setOnClickListener { onClick() }
    }
}
