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
import android.widget.ProgressBar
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
    private val homeCard: Boolean = false,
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
        val row = LayoutInflater.from(parent.context).inflate(R.layout.item_video_row, parent, false)
        if (homeCard) {
            val scale = row.resources.displayMetrics.density
            fun dp(v: Int) = (v * scale + .5f).toInt()
            row.layoutParams = (row.layoutParams as RecyclerView.LayoutParams).apply {
                marginStart = dp(16)
                marginEnd = dp(16)
                topMargin = dp(3)
                bottomMargin = dp(3)
            }
            row.setBackgroundResource(R.drawable.bg_home_video_card)
            val ripple = row.context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
            row.foreground = ripple.getDrawable(0)
            ripple.recycle()
            row.setPaddingRelative(dp(10), dp(8), dp(4), dp(8))
        }
        val vh = VH(row)
        vh.thumb.clipToOutline = true
        // Hold the thumbnail for a short moving preview; a tap still opens the video.
        vh.thumb.setOnClickListener { vh.itemView.performClick() }
        PreviewPeek.attach(vh.thumb) {
            if (selecting()) { vh.itemView.performLongClick(); null }
            else videos.getOrNull(vh.bindingAdapterPosition)
        }
        if (homeCard) {
            (vh.thumb.parent as View).layoutParams = (vh.thumb.parent as View).layoutParams.apply {
                val scale = row.resources.displayMetrics.density
                width = (87 * scale + .5f).toInt()
                height = (54 * scale + .5f).toInt()
            }
        }
        return vh
    }

    override fun getItemCount() = videos.size

    fun videoAt(i: Int): Video? = videos.getOrNull(i)

    override fun onBindViewHolder(h: VH, position: Int) {
        h.itemView.translationX = 0f
        val v = videos[position]
        val key = v.uri.toString()
        h.name.text = v.title
        h.duration.text = formatTime(v.durationMs)
        h.meta.text = listOf(v.quality.orEmpty(), formatSize(v.sizeBytes), if (homeCard) "" else v.folder)
            .filter { it.isNotEmpty() }.joinToString(" · ")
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
    val badge: String? = null,       // e.g. "3 new" on a folder
)

class RowAdapter(private val rows: List<Row>) : RecyclerView.Adapter<RowAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val icon: ImageView = v.findViewById(R.id.row_icon)
        val name: TextView = v.findViewById(R.id.row_name)
        val sub: TextView = v.findViewById(R.id.row_sub)
        val letter: TextView = v.findViewById(R.id.row_letter)
        val chevron: View = v.findViewById(R.id.row_chevron)
        val badge: TextView = v.findViewById(R.id.row_badge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_row, parent, false))

    override fun getItemCount() = rows.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val r = rows[position]
        h.name.text = r.name
        h.sub.text = r.sub
        h.sub.visibility = if (r.sub.isEmpty()) View.GONE else View.VISIBLE
        h.badge.text = r.badge.orEmpty()
        h.badge.visibility = if (r.badge.isNullOrEmpty()) View.GONE else View.VISIBLE
        // Songs (letter / now playing) open straight away: no chevron
        h.chevron.visibility = if (r.letter != null || r.playing) View.GONE else View.VISIBLE
        when {
            r.playing -> {
                h.letter.visibility = View.GONE
                h.icon.setImageResource(R.drawable.ic_equalizer)
                h.icon.setBackgroundResource(R.drawable.bg_chip_on)
                h.icon.imageTintList = android.content.res.ColorStateList.valueOf(UiColors.onAccent(h.itemView.context))
            }
            r.letter != null -> {
                h.icon.setImageDrawable(null)
                h.icon.setBackgroundResource(R.drawable.bg_icon_box)
                h.letter.visibility = View.VISIBLE
                h.letter.text = r.letter
            }
            else -> {
                h.letter.visibility = View.GONE
                h.icon.setBackgroundResource(R.drawable.bg_icon_box)
                h.icon.imageTintList = android.content.res.ColorStateList.valueOf(UiColors.icon(h.itemView.context))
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
        h.title.setTextColor(if (isCurrent) UiColors.accent(h.itemView.context) else UiColors.text(h.itemView.context))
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

/** Home resume card with a thumbnail and playback progress. */
class ContinueAdapter(
    private val video: Video,
    private val savedMs: Long,
    private val sub: String,
    private val onClick: () -> Unit,
) : RecyclerView.Adapter<ContinueAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val card: View = v.findViewById(R.id.cw_card)
        val box: View = v.findViewById(R.id.cw_thumb_box)
        val thumb: ImageView = v.findViewById(R.id.cw_thumb)
        val title: TextView = v.findViewById(R.id.cw_title)
        val sub: TextView = v.findViewById(R.id.cw_sub)
        val progress: View = v.findViewById(R.id.cw_progress)
        val quality: TextView = v.findViewById(R.id.cw_quality)
        val duration: TextView = v.findViewById(R.id.cw_duration)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val vh = VH(LayoutInflater.from(parent.context).inflate(R.layout.item_continue, parent, false))
        vh.box.clipToOutline = true
        return vh
    }

    override fun getItemCount() = 1

    override fun onBindViewHolder(h: VH, position: Int) {
        h.title.text = video.title
        h.sub.text = sub
        h.duration.text = formatTime(video.durationMs)
        h.duration.visibility = if (video.durationMs > 0) View.VISIBLE else View.GONE
        h.quality.text = video.quality.orEmpty()
        h.quality.visibility = if (video.quality.isNullOrEmpty()) View.GONE else View.VISIBLE
        h.card.contentDescription = h.itemView.context.getString(R.string.continue_watching) + ": " + video.name + ", " + sub
        h.progress.pivotX = 0f
        h.progress.scaleX = if (video.durationMs > 0) (savedMs.toFloat() / video.durationMs).coerceIn(0f, 1f) else 0f
        Glide.with(h.thumb).load(video.uri).centerCrop().into(h.thumb)
        h.card.setOnClickListener { onClick() }
    }
}

data class FolderTile(val name: String, val sub: String, val newCount: Int, val onClick: () -> Unit)

/** Candy home: folders as a 2-column grid of rounded cards. */
class FolderGridAdapter(private val tiles: List<FolderTile>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val c = parent.context
        val d = c.resources.displayMetrics.density
        val col = android.widget.LinearLayout(c)
        col.orientation = android.widget.LinearLayout.VERTICAL
        col.setPadding((20 * d).toInt(), (4 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
        col.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        return object : RecyclerView.ViewHolder(col) {}
    }

    override fun getItemCount() = 1

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        val col = h.itemView as android.widget.LinearLayout
        val c = col.context
        val d = c.resources.displayMetrics.density
        col.removeAllViews()
        tiles.chunked(2).forEachIndexed { r, pair ->
            val row = android.widget.LinearLayout(c)
            row.orientation = android.widget.LinearLayout.HORIZONTAL
            pair.forEachIndexed { i, t ->
                val card = LayoutInflater.from(c).inflate(R.layout.item_folder_card, row, false)
                card.findViewById<TextView>(R.id.fc_name).text = t.name
                card.findViewById<TextView>(R.id.fc_sub).text = t.sub
                val badge = card.findViewById<TextView>(R.id.fc_new)
                if (t.newCount > 0) {
                    badge.visibility = View.VISIBLE
                    badge.text = c.getString(R.string.new_count, t.newCount)
                } else badge.visibility = View.GONE
                card.setOnClickListener { t.onClick() }
                val lp = android.widget.LinearLayout.LayoutParams(0, (96 * d).toInt(), 1f)
                if (i == 0) lp.marginEnd = (5 * d).toInt() else lp.marginStart = (5 * d).toInt()
                row.addView(card, lp)
            }
            if (pair.size == 1) row.addView(View(c), android.widget.LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = (5 * d).toInt() })
            val rlp = android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (r > 0) rlp.topMargin = (10 * d).toInt()
            col.addView(row, rlp)
        }
    }
}

// ---------------------------------------------------------------- Home: chips + shelves

/** Home lo filter chips: All · Movies · WhatsApp · Camera … */
class ChipsAdapter(
    private val labels: List<String>,
    private val selected: Int,
    private val onPick: (Int) -> Unit,
) : RecyclerView.Adapter<ChipsAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val row: android.widget.LinearLayout = v.findViewById(R.id.chips_row)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_chips, parent, false))

    override fun getItemCount() = 1

    override fun onBindViewHolder(h: VH, position: Int) {
        val c = h.itemView.context
        val d = c.resources.displayMetrics.density
        h.row.removeAllViews()
        labels.forEachIndexed { i, label ->
            val on = i == selected
            val chip = TextView(c)
            chip.text = label
            chip.textSize = 13f
            chip.gravity = android.view.Gravity.CENTER
            chip.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
            chip.setTextColor(if (on) UiColors.onAccent(c) else UiColors.text(c))
            chip.setBackgroundResource(if (on) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
            chip.setPadding((16 * d).toInt(), 0, (16 * d).toInt(), 0)
            chip.minWidth = (56 * d).toInt()
            chip.isClickable = true
            chip.setOnClickListener { onPick(i) }
            val lp = android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (38 * d).toInt())
            lp.marginEnd = (8 * d).toInt()
            h.row.addView(chip, lp)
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
            val meta: TextView = v.findViewById(R.id.sc_meta)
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
            h.name.text = v.title
            h.meta.text = listOf(v.quality.orEmpty(), formatSize(v.sizeBytes)).filter { it.isNotEmpty() }.joinToString(" · ")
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
class SectionTitleAdapter(private val title: String, private val small: Boolean = false) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        object : RecyclerView.ViewHolder(
            LayoutInflater.from(parent.context).inflate(R.layout.item_section_title, parent, false)
        ) {}

    override fun getItemCount() = 1

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        (h.itemView as TextView).apply {
            text = title
            if (small) {  // design: "VIDEOS · 3" in small spaced capitals
                textSize = 12f
                letterSpacing = 0.1f
                setTextColor(UiColors.muted(context))
            }
        }
    }
}

// ---------------------------------------------------------------- Home 1A: full-bleed hero carousel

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
    /** Full screen: poster status bar venaka kuda draw avthundi — aa height ikkada. */
    private val topInset: () -> Int = { 0 },
) : RecyclerView.Adapter<HeroAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val pager: RecyclerView = v.findViewById(R.id.hero_pager)
        val dots: android.widget.LinearLayout = v.findViewById(R.id.hero_dots)
        val search: View = v.findViewById(R.id.hero_search)
        val menu: View = v.findViewById(R.id.hero_menu)
        val bar: View = v.findViewById(R.id.hero_bar)
        val scrim: View = v.findViewById(R.id.hero_scrim)
        val snap = androidx.recyclerview.widget.PagerSnapHelper()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val vh = VH(LayoutInflater.from(parent.context).inflate(R.layout.item_hero, parent, false))
        vh.pager.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(
            parent.context, androidx.recyclerview.widget.LinearLayoutManager.HORIZONTAL, false
        )
        vh.snap.attachToRecyclerView(vh.pager)
        vh.pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return
                val v = vh.snap.findSnapView(rv.layoutManager) ?: return
                setDots(vh, rv.getChildAdapterPosition(v))
            }
        })
        return vh
    }

    override fun getItemCount() = 1

    private fun setDots(h: VH, sel: Int) {
        val d = h.itemView.resources.displayMetrics.density
        h.dots.removeAllViews()
        if (items.size < 2) return
        items.indices.forEach { i ->
            val dot = View(h.itemView.context)
            dot.setBackgroundResource(R.drawable.bg_dot)
            dot.alpha = if (i == sel) 1f else 0.35f
            val lp = android.widget.LinearLayout.LayoutParams(((if (i == sel) 18 else 6) * d).toInt(), (6 * d).toInt())
            lp.marginStart = (6 * d).toInt()
            h.dots.addView(dot, lp)
        }
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val d = h.itemView.resources.displayMetrics.density
        val top = topInset()
        h.itemView.layoutParams = h.itemView.layoutParams.apply { height = (440 * d).toInt() + top }
        (h.bar.layoutParams as android.widget.FrameLayout.LayoutParams).topMargin = top
        h.bar.requestLayout()
        h.scrim.layoutParams = h.scrim.layoutParams.apply { height = (110 * d).toInt() + top }
        h.search.setOnClickListener { onSearch() }
        h.menu.setOnClickListener { onMenu(it) }
        h.pager.adapter = PageAdapter()
        setDots(h, 0)
    }

    private inner class PageAdapter : RecyclerView.Adapter<PageAdapter.PH>() {
        inner class PH(v: View) : RecyclerView.ViewHolder(v) {
            val thumb: ImageView = v.findViewById(R.id.hp_thumb)
            val label: TextView = v.findViewById(R.id.hp_label)
            val title: TextView = v.findViewById(R.id.hp_title)
            val meta: TextView = v.findViewById(R.id.hp_meta)
            val resume: TextView = v.findViewById(R.id.hp_resume)
            val add: View = v.findViewById(R.id.hp_add)
            val info: View = v.findViewById(R.id.hp_info)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PH {
            val ph = PH(LayoutInflater.from(parent.context).inflate(R.layout.item_hero_page, parent, false))
            val d = parent.resources.displayMetrics.density
            val icon = androidx.core.content.ContextCompat.getDrawable(parent.context, R.drawable.ic_play)?.mutate()
            icon?.setTint(UiColors.onAccent(parent.context))
            icon?.setBounds(0, 0, (18 * d).toInt(), (18 * d).toInt())
            ph.resume.setCompoundDrawablesRelative(icon, null, null, null)
            return ph
        }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(h: PH, position: Int) {
            val v = items[position]
            h.label.text = label(v)
            h.title.text = v.name.substringBeforeLast('.')
            h.meta.text = meta(v)
            h.resume.text = buttonText
            Glide.with(h.thumb).load(v.uri).centerCrop().into(h.thumb)
            h.resume.setOnClickListener { onResume(h.bindingAdapterPosition) }
            h.thumb.setOnClickListener { onResume(h.bindingAdapterPosition) }
            h.add.setOnClickListener { onAdd(v) }
            h.info.setOnClickListener { onInfo(v) }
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
        listOf(R.id.ql_folders, R.id.ql_playlists, R.id.ql_recent).forEachIndexed { i, id ->
            val t = h.itemView.findViewById<TextView>(id)
            t.text = labels[i]
            t.setOnClickListener { onClick(i) }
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
        NeonIcons.onTouch(b)
    }
}

// ---------------------------------------------------------------- Candy "Me" page

data class MeTile(val label: String, val icon: Int, val onClick: () -> Unit)
data class MeRow(
    val label: String, val icon: Int, val value: String = "", val toggle: Boolean? = null,
    val segments: List<String> = emptyList(), val segIndex: Int = -1, val onSegment: ((Int) -> Unit)? = null,
    val onClick: (() -> Unit)? = null,
)
data class MeGroup(val title: String, val rows: List<MeRow>)

/** Profile card, 4 quick tiles, then grouped settings cards (label · value › or a switch). */
class MeAdapter(
    private val name: String,
    private val sub: String,
    private val tiles: List<MeTile>,
    private val groups: List<MeGroup>,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val col = android.widget.LinearLayout(parent.context)
        col.orientation = android.widget.LinearLayout.VERTICAL
        col.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        return object : RecyclerView.ViewHolder(col) {}
    }

    override fun getItemCount() = 1

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        val col = h.itemView as android.widget.LinearLayout
        val c = col.context
        val d = c.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val text = UiColors.text(c)
        val muted = UiColors.muted(c)
        val accent = UiColors.accent(c)
        val onAccent = UiColors.onAccent(c)
        fun drawable(id: Int) = androidx.core.content.ContextCompat.getDrawable(c, id)
        col.removeAllViews()
        col.setPadding(dp(20), dp(4), dp(20), dp(12))

        // Design: a plain "Me" heading and one line under it
        col.addView(Afterlight.text(c, name, 26f, text, true).apply { letterSpacing = -.02f })
        col.addView(Afterlight.text(c, sub, 13f, muted).apply { setPadding(0, dp(2), 0, 0) })

        // Settings groups
        groups.forEach { g ->
            col.addView(TextView(c).apply {
                this.text = g.title.uppercase(); textSize = 12f; letterSpacing = .1f
                setTypeface(null, Typeface.BOLD); setTextColor(muted)
            }, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(20); bottomMargin = dp(8)
            })
            val box = android.widget.LinearLayout(c).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(UiColors.surface(c)); setStroke(dp(1), UiColors.line(c)); cornerRadius = dp(20).toFloat()
                }
                clipToOutline = true
            }
            g.rows.forEachIndexed { i, r ->
                if (i > 0) box.addView(View(c).apply { setBackgroundColor(UiColors.line(c)) },
                    android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
                if (r.segments.isNotEmpty()) {
                    // Design: "Theme" with Dark / Light / System side by side
                    val seg = android.widget.LinearLayout(c).apply {
                        orientation = android.widget.LinearLayout.VERTICAL
                        setPadding(dp(16), dp(14), dp(16), dp(14))
                    }
                    seg.addView(TextView(c).apply { this.text = r.label; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(text) })
                    val group = android.widget.LinearLayout(c).apply {
                        setPadding(dp(4), dp(4), dp(4), dp(4))
                        background = android.graphics.drawable.GradientDrawable().apply { setColor(UiColors.background(c)); cornerRadius = dp(14).toFloat() }
                    }
                    r.segments.forEachIndexed { k, name ->
                        val on = k == r.segIndex
                        group.addView(TextView(c).apply {
                            this.text = name; textSize = 14f; setTypeface(null, Typeface.BOLD)
                            gravity = android.view.Gravity.CENTER
                            setTextColor(if (on) onAccent else text)
                            background = if (on) android.graphics.drawable.GradientDrawable().apply { setColor(accent); cornerRadius = dp(10).toFloat() } else null
                            isFocusable = true
                            isSelected = on
                            setOnClickListener { if (!on) r.onSegment?.invoke(k) }
                        }, android.widget.LinearLayout.LayoutParams(0, dp(40), 1f).apply { if (k > 0) marginStart = dp(4) })
                    }
                    seg.addView(group, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2).apply { topMargin = dp(10) })
                    box.addView(seg)
                    return@forEachIndexed
                }
                val row = android.widget.LinearLayout(c).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    minimumHeight = dp(62)
                    setPadding(dp(16), dp(10), dp(16), dp(10))
                    r.onClick?.let { action ->
                        background = drawable(R.drawable.bg_row_ripple)
                        isFocusable = true
                        setOnClickListener { action() }
                    }
                }
                row.addView(ImageView(c).apply {
                    setImageResource(r.icon)
                    imageTintList = android.content.res.ColorStateList.valueOf(text)
                    background = android.graphics.drawable.GradientDrawable().apply { setColor(UiColors.surface2(c)); cornerRadius = dp(12).toFloat() }
                    setPadding(dp(9), dp(9), dp(9), dp(9))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, android.widget.LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                    marginEnd = dp(14)
                })
                val copy = android.widget.LinearLayout(c).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                }
                copy.addView(TextView(c).apply {
                    this.text = r.label; textSize = 15f
                    setTypeface(null, Typeface.BOLD); setTextColor(text)
                })
                if (r.value.isNotEmpty()) copy.addView(TextView(c).apply {
                    this.text = r.value; textSize = 12f; setTextColor(muted)
                    setPadding(0, dp(3), 0, 0)
                })
                row.addView(copy, android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (r.toggle != null) {
                    val on = r.toggle == true
                    val track = android.widget.FrameLayout(c).apply {
                        background = drawable(if (on) R.drawable.bg_switch_on else R.drawable.bg_switch_off)
                        setPadding(dp(3), dp(3), dp(3), dp(3))
                    }
                    track.addView(View(c).apply { background = drawable(R.drawable.bg_switch_knob) },
                        android.widget.FrameLayout.LayoutParams(dp(22), dp(22),
                            if (on) android.view.Gravity.END else android.view.Gravity.START))
                    row.addView(track, android.widget.LinearLayout.LayoutParams(dp(48), dp(28)).apply {
                        marginStart = dp(12)
                    })
                } else if (r.onClick != null) {
                    row.addView(ImageView(c).apply {
                        setImageResource(R.drawable.ic_chevron_down)
                        rotation = -90f
                        imageTintList = android.content.res.ColorStateList.valueOf(muted)
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, android.widget.LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(12) })
                }
                box.addView(row, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            col.addView(box)
        }
        // Four balanced touch targets; keep complete labels in every locale.
        val config = c.resources.configuration
        val columns = if (config.screenWidthDp / config.fontScale.coerceAtLeast(1f) < 342) 2 else 4
        if (tiles.isNotEmpty() && false) tiles.chunked(columns).forEachIndexed { rowIndex, shortcuts ->
            val tileRow = android.widget.LinearLayout(c).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
            }
            shortcuts.forEachIndexed { i, t ->
                val tile = android.widget.LinearLayout(c).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                    gravity = android.view.Gravity.CENTER
                    background = drawable(R.drawable.bg_tile)
                    foreground = drawable(android.R.drawable.list_selector_background)
                    isFocusable = true
                    contentDescription = t.label
                    setOnClickListener { t.onClick() }
                }
                tile.addView(ImageView(c).apply {
                    setImageResource(t.icon)
                    imageTintList = android.content.res.ColorStateList.valueOf(UiColors.icon(c))
                    background = drawable(R.drawable.bg_command_tile)
                    setPadding(dp(7), dp(7), dp(7), dp(7))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, android.widget.LinearLayout.LayoutParams(dp(34), dp(34)))
                tile.addView(TextView(c).apply {
                    this.text = t.label; textSize = 12f
                    setTypeface(null, Typeface.BOLD); setTextColor(text)
                    gravity = android.view.Gravity.CENTER
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    setPadding(dp(3), 0, dp(3), 0)
                }, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(6)
                })
                val lp = android.widget.LinearLayout.LayoutParams(0, dp(90), 1f)
                if (i > 0) lp.marginStart = dp(7)
                tileRow.addView(tile, lp)
            }
            col.addView(tileRow, android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(if (rowIndex == 0) 14 else 7) })
        }
    }
}

// ---------------------------------------------------------------- Home B: Poster Wall

/** Big banner: the last unfinished (or newest) video with Resume and Info. */
class BannerAdapter(
    private val video: Video,
    private val label: String,
    private val savedMs: Long,
    private val actionText: String,
    private val onPlay: () -> Unit,
    private val onInfo: () -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_banner, parent, false)
        v.findViewById<View>(R.id.bn_card).clipToOutline = true
        return object : RecyclerView.ViewHolder(v) {}
    }

    override fun getItemCount() = 1

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        val v = h.itemView
        v.findViewById<TextView>(R.id.bn_label).text = label
        v.findViewById<TextView>(R.id.bn_title).text = video.name.substringBeforeLast('.')
        v.findViewById<TextView>(R.id.bn_resume).text = actionText
        val bar = v.findViewById<View>(R.id.bn_progress)
        if (savedMs > 5000 && video.durationMs > 0) {
            bar.visibility = View.VISIBLE
            bar.pivotX = 0f
            bar.scaleX = (savedMs.toFloat() / video.durationMs).coerceIn(0.02f, 1f)
        } else bar.visibility = View.GONE
        val thumb = v.findViewById<ImageView>(R.id.bn_thumb)
        // Zoom past the black bars that wide movies carry inside their frame
        thumb.scaleX = 1.25f
        thumb.scaleY = 1.25f
        Glide.with(thumb).load(video.uri).centerCrop().into(thumb)
        v.findViewById<View>(R.id.bn_card).setOnClickListener { onPlay() }
        v.findViewById<View>(R.id.bn_resume).setOnClickListener { onPlay() }
        v.findViewById<View>(R.id.bn_info).setOnClickListener { onInfo() }
    }
}

/** Section heading with an optional action on the right ("Recently added · See all"). */
class SectionAdapter(
    private val title: String,
    private val action: String?,
    private val mutedAction: Boolean = false,
    private val onAction: () -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val c = parent.context
        val d = c.resources.displayMetrics.density
        val row = android.widget.LinearLayout(c)
        row.orientation = android.widget.LinearLayout.HORIZONTAL
        row.gravity = android.view.Gravity.CENTER_VERTICAL
        row.setPadding((20 * d).toInt(), (22 * d).toInt(), (12 * d).toInt(), (4 * d).toInt())
        row.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        row.addView(TextView(c).apply {
            textSize = 19f
            typeface = Fonts.heading(c)
            setTextColor(UiColors.text(c))
            maxLines = 1
        }, android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(c).apply {
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(UiColors.accent(c))
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
        })
        return object : RecyclerView.ViewHolder(row) {}
    }

    override fun getItemCount() = 1

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        val row = h.itemView as android.widget.LinearLayout
        (row.getChildAt(0) as TextView).text = title
        val a = row.getChildAt(1) as TextView
        a.text = action ?: ""
        a.visibility = if (action == null) View.GONE else View.VISIBLE
        a.setTextColor(if (mutedAction) UiColors.muted(a.context) else UiColors.accent(a.context))
        a.setTypeface(null, if (mutedAction) Typeface.NORMAL else Typeface.BOLD)
        a.setOnClickListener { onAction() }
    }
}

/** 3-column poster grid; one RecyclerView item per row of three. */
class PosterGridAdapter(
    private val videos: List<Video>,
    private val resume: SharedPreferences,
    private val onClick: (Int) -> Unit,
    private val onLongClick: (Int) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private val rows = (videos.indices).chunked(3)

    override fun getItemCount() = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val c = parent.context
        val d = c.resources.displayMetrics.density
        val gap = (8 * d).toInt()
        val side = (16 * d).toInt()
        val w = (parent.width.takeIf { it > 0 } ?: c.resources.displayMetrics.widthPixels)
        val cell = (w - side * 2 - gap * 2) / 3
        val row = android.widget.LinearLayout(c)
        row.orientation = android.widget.LinearLayout.HORIZONTAL
        row.setPadding(side, 0, side, gap)
        row.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        repeat(3) { i ->
            val f = FrameLayout(c)
            f.background = androidx.core.content.ContextCompat.getDrawable(c, R.drawable.bg_poster)
            f.clipToOutline = true
            f.foreground = androidx.core.content.ContextCompat.getDrawable(c, R.drawable.bg_row_ripple)
            f.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP },
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            f.addView(View(c).apply {
                background = androidx.core.content.ContextCompat.getDrawable(c, R.drawable.bg_poster_scrim)
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (44 * d).toInt(), android.view.Gravity.BOTTOM))
            f.addView(TextView(c).apply {
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setTextColor(0xFFFFFFFF.toInt())
                setShadowLayer(4f, 0f, 1f, 0xCC000000.toInt())
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM or android.view.Gravity.END).apply { setMargins(0, 0, (6 * d).toInt(), (6 * d).toInt()) })
            f.addView(View(c).apply { setBackgroundColor(UiColors.accent(c)) },
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (3 * d).toInt(), android.view.Gravity.BOTTOM))
            val lp = android.widget.LinearLayout.LayoutParams(cell, (cell * 1.36f).toInt())
            if (i > 0) lp.marginStart = gap
            row.addView(f, lp)
        }
        return object : RecyclerView.ViewHolder(row) {}
    }

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        val row = h.itemView as android.widget.LinearLayout
        val idx = rows[position]
        for (i in 0 until 3) {
            val f = row.getChildAt(i) as FrameLayout
            if (i >= idx.size) {
                f.visibility = View.INVISIBLE
                continue
            }
            f.visibility = View.VISIBLE
            val n = idx[i]
            val v = videos[n]
            val img = f.getChildAt(0) as ImageView
            Glide.with(img).load(v.uri).centerCrop().into(img)
            (f.getChildAt(2) as TextView).text = formatTime(v.durationMs)
            val bar = f.getChildAt(3)
            val saved = resume.getLong(v.uri.toString(), 0L)
            if (saved > 5000 && v.durationMs > 0) {
                bar.visibility = View.VISIBLE
                bar.pivotX = 0f
                bar.scaleX = (saved.toFloat() / v.durationMs).coerceIn(0.02f, 1f)
            } else bar.visibility = View.GONE
            f.contentDescription = v.name
            f.setOnClickListener { onClick(n) }
            f.setOnLongClickListener { onLongClick(n); true }
        }
    }
}


/** Home: the song that is loaded in the shared player, with play/pause, next and live progress. */
class SongContinueAdapter(
    private val player: androidx.media3.exoplayer.ExoPlayer,
    private val onOpen: () -> Unit,
) : RecyclerView.Adapter<SongContinueAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val card: View = v.findViewById(R.id.sg_card)
        val art: ImageView = v.findViewById(R.id.sg_art)
        val title: TextView = v.findViewById(R.id.sg_title)
        val artist: TextView = v.findViewById(R.id.sg_artist)
        val progress: android.widget.ProgressBar = v.findViewById(R.id.sg_progress)
        val time: TextView = v.findViewById(R.id.sg_time)
        val play: ImageButton = v.findViewById(R.id.sg_play)
        val next: ImageButton = v.findViewById(R.id.sg_next)
        var ticker: Runnable? = null
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_song_continue, parent, false)).also {
            it.art.clipToOutline = true
        }

    override fun getItemCount() = 1

    override fun onBindViewHolder(h: VH, position: Int) {
        val c = h.itemView.context
        val meta = player.mediaMetadata
        h.title.text = meta.title ?: player.currentMediaItem?.mediaMetadata?.title ?: c.getString(R.string.now_playing)
        h.artist.text = meta.artist ?: c.getString(R.string.now_playing)
        val art = meta.artworkData
        if (art != null) {
            h.art.setPadding(0, 0, 0, 0)
            h.art.imageTintList = null
            h.art.setImageBitmap(android.graphics.BitmapFactory.decodeByteArray(art, 0, art.size))
        }
        h.card.setOnClickListener { onOpen() }
        h.play.setOnClickListener {
            if (player.playWhenReady) player.pause() else player.play()
            refresh(h)
        }
        h.next.isEnabled = player.hasNextMediaItem()
        h.next.alpha = if (h.next.isEnabled) 1f else 0.4f
        h.next.setOnClickListener { player.seekToNextMediaItem(); onBindViewHolder(h, 0) }
        refresh(h)
        h.ticker?.let { h.itemView.removeCallbacks(it) }
        val tick = object : Runnable {
            override fun run() {
                if (!h.itemView.isAttachedToWindow) return
                refresh(h)
                h.itemView.postDelayed(this, 1000)
            }
        }
        h.ticker = tick
        h.itemView.postDelayed(tick, 1000)
    }

    private fun refresh(h: VH) {
        val c = h.itemView.context
        val playing = player.playWhenReady
        h.play.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        h.play.contentDescription = c.getString(if (playing) R.string.pause else R.string.play)
        val dur = player.duration.takeIf { it > 0 } ?: 0L
        val pos = player.currentPosition.coerceAtLeast(0L)
        h.progress.progress = if (dur > 0) (pos * 1000 / dur).toInt() else 0
        h.time.text = if (dur > 0) formatTime(pos) + " / " + formatTime(dur) else formatTime(pos)
    }

    override fun onViewRecycled(h: VH) {
        h.ticker?.let { h.itemView.removeCallbacks(it) }
        h.ticker = null
    }
}


/** Folders tab: "248 videos in 9 folders · 38.4 GB" with a bar showing which folders use the space. */
class FolderSummaryAdapter(
    private val videos: Int,
    private val folders: Int,
    private val totalBytes: Long,
    private val top: List<Pair<String, Long>>,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val c = parent.context
        val d = c.resources.displayMetrics.density
        fun dp(v: Int) = (v * d + .5f).toInt()
        val outer = android.widget.FrameLayout(c).apply {
            layoutParams = RecyclerView.LayoutParams(-1, -2)
            setPadding(dp(16), dp(4), dp(16), dp(6))
        }
        val card = android.widget.LinearLayout(c).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setBackgroundResource(R.drawable.bg_home_video_card)
        }
        outer.addView(card, android.widget.FrameLayout.LayoutParams(-1, -2))
        return object : RecyclerView.ViewHolder(outer) {}
    }

    override fun getItemCount() = 1

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        val c = h.itemView.context
        val d = c.resources.displayMetrics.density
        fun dp(v: Int) = (v * d + .5f).toInt()
        val card = (h.itemView as ViewGroup).getChildAt(0) as android.widget.LinearLayout
        card.removeAllViews()
        val head = android.widget.LinearLayout(c).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        head.addView(TextView(c).apply {
            text = c.getString(R.string.folders_summary, videos, folders)
            textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(UiColors.text(c))
        }, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(TextView(c).apply {
            text = formatSize(totalBytes); textSize = 13f; setTextColor(UiColors.muted(c))
        })
        card.addView(head)
        val colours = intArrayOf(UiColors.accent(c), 0xFF5D86F2.toInt(), 0xFF3FB950.toInt())
        val bar = android.widget.LinearLayout(c).apply { clipToOutline = true; background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(4).toFloat() } }
        val legend = android.widget.LinearLayout(c).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        var used = 0L
        top.take(3).forEachIndexed { i, (name, bytes) ->
            used += bytes
            bar.addView(View(c).apply { setBackgroundColor(colours[i]) },
                android.widget.LinearLayout.LayoutParams(0, -1, bytes.toFloat().coerceAtLeast(1f)).apply { marginEnd = dp(3) })
            legend.addView(View(c).apply {
                background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(colours[i]) }
            }, android.widget.LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(5) })
            legend.addView(TextView(c).apply {
                text = name; textSize = 12f; setTextColor(UiColors.muted(c)); maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END; maxWidth = dp(92)
            }, android.widget.LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(12) })
        }
        val rest = (totalBytes - used).coerceAtLeast(0L)
        if (rest > 0) {
            bar.addView(View(c).apply { setBackgroundColor(UiColors.line(c)) },
                android.widget.LinearLayout.LayoutParams(0, -1, rest.toFloat()))
            legend.addView(TextView(c).apply { text = c.getString(R.string.other_folders); textSize = 12f; setTextColor(UiColors.muted(c)) })
        }
        card.addView(bar, android.widget.LinearLayout.LayoutParams(-1, dp(8)).apply { topMargin = dp(10) })
        card.addView(legend, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        h.itemView.contentDescription = c.getString(R.string.folders_summary, videos, folders) + ", " + formatSize(totalBytes)
    }
}


/** Folders tab rows, as in the design: the tile colour follows the folder kind. */
class FolderRowAdapter(private val rows: List<Row>) : RecyclerView.Adapter<FolderRowAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val icon: ImageView = v.findViewById(R.id.fr_icon)
        val name: TextView = v.findViewById(R.id.fr_name)
        val meta: TextView = v.findViewById(R.id.fr_meta)
        val badge: TextView = v.findViewById(R.id.fr_badge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_folder_row, parent, false))

    override fun getItemCount() = rows.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val r = rows[position]
        val c = h.itemView.context
        h.name.text = r.name
        h.meta.text = r.sub
        h.badge.text = r.badge.orEmpty()
        h.badge.visibility = if (r.badge.isNullOrEmpty()) View.GONE else View.VISIBLE
        val accent = UiColors.accent(c)
        val (bg, fg) = when (r.icon) {
            R.drawable.ic_camera -> androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 0x29) to accent
            R.drawable.ic_film -> 0x2E5D86F2 to 0xFF8EAAF7.toInt()
            R.drawable.ic_chat -> 0x2E3FB950 to 0xFF6FD17E.toInt()
            else -> UiColors.surface2(c) to UiColors.text(c)
        }
        h.icon.setImageResource(r.icon)
        h.icon.imageTintList = android.content.res.ColorStateList.valueOf(fg)
        h.icon.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(bg); cornerRadius = 16 * c.resources.displayMetrics.density
        }
        h.itemView.contentDescription = listOf(r.name, r.sub, r.badge.orEmpty()).filter { it.isNotEmpty() }.joinToString(", ")
        h.itemView.setOnClickListener { r.onClick() }
    }
}


/** Playlists page, as designed: a Favourites card, a two-column grid of playlists, and a dashed "New playlist" button. */
class PlaylistsPageAdapter(
    private val favCount: Int,
    private val favSub: String,
    private val lists: List<PlaylistCard>,
    private val onFavourites: () -> Unit,
    private val onNew: () -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    data class PlaylistCard(val name: String, val sub: String, val thumbs: List<Uri>, val onClick: () -> Unit, val onLongClick: () -> Unit)

    private val rows get() = (lists.size + 1) / 2
    override fun getItemCount() = 3 + rows  // favourites, header, grid rows, new button
    override fun getItemViewType(position: Int) = when {
        position == 0 -> 0
        position == 1 -> 1
        position == itemCount - 1 -> 3
        else -> 2
    }

    private fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density + .5f).toInt()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val c = parent.context
        val v: View = when (viewType) {
            0 -> android.widget.LinearLayout(c).apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_fav_card)
                setPadding(dp(c, 14), dp(c, 14), dp(c, 10), dp(c, 14))
                isFocusable = true
                foreground = c.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)).let { a -> a.getDrawable(0).also { a.recycle() } }
                addView(ImageView(c).apply {
                    setImageResource(R.drawable.ic_star)
                    imageTintList = android.content.res.ColorStateList.valueOf(UiColors.onAccent(c))
                    background = android.graphics.drawable.GradientDrawable().apply { setColor(UiColors.accent(c)); cornerRadius = dp(c, 16).toFloat() }
                    setPadding(dp(c, 14), dp(c, 14), dp(c, 14), dp(c, 14))
                }, android.widget.LinearLayout.LayoutParams(dp(c, 52), dp(c, 52)))
                addView(android.widget.LinearLayout(c).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                    addView(TextView(c).apply { textSize = 16f; setTypeface(null, Typeface.BOLD); setTextColor(UiColors.text(c)) })
                    addView(TextView(c).apply { textSize = 13f; setTextColor(UiColors.muted(c)); setPadding(0, dp(c, 2), 0, 0) })
                }, android.widget.LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 14) })
                addView(ImageView(c).apply {
                    setImageResource(R.drawable.ic_chevron_down); rotation = -90f
                    imageTintList = android.content.res.ColorStateList.valueOf(UiColors.muted(c))
                }, android.widget.LinearLayout.LayoutParams(dp(c, 18), dp(c, 18)))
            }.let { card -> android.widget.FrameLayout(c).apply { setPadding(dp(c, 16), dp(c, 4), dp(c, 16), 0); addView(card) } }
            1 -> android.widget.LinearLayout(c).apply {
                gravity = android.view.Gravity.BOTTOM
                setPadding(dp(c, 20), dp(c, 20), dp(c, 20), dp(c, 10))
                addView(TextView(c).apply { textSize = 19f; typeface = Fonts.heading(c); setTextColor(UiColors.text(c)) },
                    android.widget.LinearLayout.LayoutParams(0, -2, 1f))
                addView(TextView(c).apply { textSize = 13f; setTextColor(UiColors.muted(c)) })
            }
            3 -> android.widget.FrameLayout(c).apply {
                setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 12))
                addView(TextView(c).apply {
                    gravity = android.view.Gravity.CENTER
                    textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(UiColors.text(c))
                    setBackgroundResource(R.drawable.bg_dashed_button)
                    text = "+  " + c.getString(R.string.new_playlist)
                    isFocusable = true
                }, android.widget.FrameLayout.LayoutParams(-1, dp(c, 52)))
            }
            else -> android.widget.LinearLayout(c).apply { setPadding(dp(c, 16), 0, dp(c, 4), dp(c, 12)) }
        }
        v.layoutParams = RecyclerView.LayoutParams(-1, -2)
        return object : RecyclerView.ViewHolder(v) {}
    }

    private fun card(c: Context, p: PlaylistCard): View {
        val box = android.widget.LinearLayout(c).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_home_video_card)
            setPadding(dp(c, 10), dp(c, 10), dp(c, 10), dp(c, 10))
            isFocusable = true
            contentDescription = p.name + ", " + p.sub
            setOnClickListener { p.onClick() }
            setOnLongClickListener { p.onLongClick(); true }
        }
        val mosaic = android.widget.GridLayout(c).apply {
            columnCount = 2; rowCount = 2
            clipToOutline = true
            background = android.graphics.drawable.GradientDrawable().apply { setColor(UiColors.surface2(c)); cornerRadius = dp(c, 14).toFloat() }
        }
        box.addView(mosaic, android.widget.LinearLayout.LayoutParams(-1, -2))
        mosaic.post {
            val w = mosaic.width
            if (w <= 0) return@post
            val cellW = (w - dp(c, 2)) / 2
            val cellH = (w * 10 / 16 - dp(c, 2)) / 2
            for (i in 0 until 4) {
                val iv = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(UiColors.surface2(c)) }
                mosaic.addView(iv, android.widget.GridLayout.LayoutParams().apply {
                    width = cellW; height = cellH
                    setMargins(if (i % 2 == 1) dp(c, 2) else 0, if (i >= 2) dp(c, 2) else 0, 0, 0)
                })
                p.thumbs.getOrNull(i)?.let { Glide.with(iv).load(it).centerCrop().into(iv) }
            }
        }
        box.addView(TextView(c).apply {
            text = p.name; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(UiColors.text(c)); maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(c, 8), 0, 0)
        })
        box.addView(TextView(c).apply { text = p.sub; textSize = 12f; setTextColor(UiColors.muted(c)); setPadding(0, dp(c, 2), 0, 0) })
        return box
    }

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        val c = h.itemView.context
        when (getItemViewType(position)) {
            0 -> {
                val card = (h.itemView as ViewGroup).getChildAt(0) as android.widget.LinearLayout
                val words = card.getChildAt(1) as android.widget.LinearLayout
                (words.getChildAt(0) as TextView).setText(R.string.favourites)
                (words.getChildAt(1) as TextView).text = favSub
                card.setOnClickListener { onFavourites() }
            }
            1 -> {
                val row = h.itemView as ViewGroup
                (row.getChildAt(0) as TextView).setText(R.string.my_playlists)
                (row.getChildAt(1) as TextView).text = lists.size.toString()
            }
            3 -> ((h.itemView as ViewGroup).getChildAt(0)).setOnClickListener { onNew() }
            else -> {
                val row = h.itemView as android.widget.LinearLayout
                row.removeAllViews()
                val i = (position - 2) * 2
                for (k in 0..1) {
                    val p = lists.getOrNull(i + k)
                    val lp = android.widget.LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(c, 12) }
                    row.addView(if (p != null) card(c, p) else View(c), lp)
                }
            }
        }
    }
}
