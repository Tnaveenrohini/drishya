package com.drishya.player

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide

/** The pieces every page is built from: outlined pills, line icons, thin progress lines, one neon colour per tab. */
internal object Neo {
    fun dp(c: Context, n: Int) = Afterlight.dp(c, n)
    fun pink(c: Context) = ContextCompat.getColor(c, R.color.neon_pink)
    fun violet(c: Context) = ContextCompat.getColor(c, R.color.neon_violet)
    fun cyan(c: Context) = ContextCompat.getColor(c, R.color.neon_cyan)
    fun yellow(c: Context) = ContextCompat.getColor(c, R.color.neon_yellow)
    fun green(c: Context) = ContextCompat.getColor(c, R.color.neon_green)
    fun orange(c: Context) = ContextCompat.getColor(c, R.color.neon_orange)

    /** Text that stays readable on [fill]. */
    fun inkOn(fill: Int) =
        if (ColorUtils.calculateContrast(0xFF08090D.toInt(), fill) >= ColorUtils.calculateContrast(Color.WHITE, fill)) 0xFF08090D.toInt() else Color.WHITE

    fun soft(color: Int, alpha: Int = 0x24) = ColorUtils.setAlphaComponent(color, alpha)

    fun box(c: Context, line: Int?, radius: Int, fill: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(c, radius).toFloat()
        line?.let { setStroke((1.5f * c.resources.displayMetrics.density + .5f).toInt(), it) }
    }

    /** The same shape with a touch ripple that stays inside it. */
    fun press(c: Context, line: Int?, radius: Int, fill: Int = Color.TRANSPARENT): Drawable =
        RippleDrawable(ColorStateList.valueOf(soft(UiColors.text(c), 0x30)), box(c, line, radius, fill), box(c, null, radius, Color.WHITE))

    fun text(c: Context, value: CharSequence, size: Float, color: Int = UiColors.text(c), weight: Int = 400, lines: Int = 1) = TextView(c).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = Fonts.body(c, weight)
        includeFontPadding = true
        if (lines > 0) { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
    }

    fun head(c: Context, value: CharSequence, size: Float, color: Int = UiColors.text(c)) = text(c, value, size, color).apply {
        typeface = Fonts.heading(c)
        ViewCompat.setAccessibilityHeading(this, true)
    }

    fun icon(c: Context, res: Int, tint: Int) = ImageView(c).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun iconButton(c: Context, res: Int, label: CharSequence, tint: Int, pad: Int = 10, act: (View) -> Unit) = ImageButton(c).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
        setBackgroundResource(R.drawable.bg_icon_ripple)
        scaleType = ImageView.ScaleType.FIT_CENTER
        dp(c, pad).let { setPadding(it, it, it, it) }
        contentDescription = label
        setOnClickListener { act(it) }
    }

    fun column(c: Context) = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    fun row(c: Context) = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    fun inlineIcon(c: Context, res: Int, tint: Int, size: Int = 20) =
        ContextCompat.getDrawable(c, res)?.mutate()?.apply { setBounds(0, 0, dp(c, size), dp(c, size)); setTint(tint) }

    /** Outlined pill button; [tinted] gives it a light wash of its colour. */
    fun pill(c: Context, label: CharSequence, color: Int, line: Int = color, icon: Int? = null, tinted: Boolean = false, act: () -> Unit): View {
        val t = text(c, label, 16f, color, 600).apply {
            gravity = Gravity.CENTER
            icon?.let { setCompoundDrawablesRelative(inlineIcon(c, it, color), null, null, null); compoundDrawablePadding = dp(c, 8) }
        }
        return FrameLayout(c).apply {
            background = press(c, line, 28, if (tinted) soft(color) else Color.TRANSPARENT)
            minimumHeight = dp(c, 50)
            setPadding(dp(c, 14), 0, dp(c, 14), 0)
            addView(t, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            isFocusable = true
            asButton(this)
            NeonIcons.onTouch(this)
            setOnClickListener { act() }
        }
    }

    fun filled(c: Context, label: CharSequence, fill: Int = UiColors.accent(c), act: () -> Unit) = text(c, label, 17f, inkOn(fill), 700).apply {
        gravity = Gravity.CENTER
        background = press(c, null, 28, fill)
        minimumHeight = dp(c, 56)
        setPadding(dp(c, 28), dp(c, 8), dp(c, 28), dp(c, 8))
        isFocusable = true
        asButton(this)
        setOnClickListener { act() }
    }

    fun asButton(v: View) = ViewCompat.setAccessibilityDelegate(v, object : androidx.core.view.AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: androidx.core.view.accessibility.AccessibilityNodeInfoCompat) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = "android.widget.Button"
        }
    })

    /** Round play button. */
    fun disc(c: Context, size: Int, color: Int, label: CharSequence, outlined: Boolean = false, icon: Int = R.drawable.neon_play, act: () -> Unit) = ImageButton(c).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(if (outlined) color else inkOn(color))
        background = press(c, if (outlined) color else null, size / 2, if (outlined) Color.TRANSPARENT else color)
        scaleType = ImageView.ScaleType.FIT_CENTER
        dp(c, (size * .28f).toInt()).let { setPadding(it, it, it, it) }
        contentDescription = label
        NeonIcons.onTouch(this)
        setOnClickListener { act() }
    }

    /** A row of choices in one outlined pill. */
    fun segments(c: Context, labels: List<CharSequence>, selected: Int, accent: Int = UiColors.accent(c), solid: Boolean = true, pick: (Int) -> Unit) = row(c).apply {
        background = box(c, UiColors.line(c), 26)
        dp(c, 4).let { setPadding(it, it, it, it) }
        labels.forEachIndexed { i, l ->
            val on = i == selected
            addView(text(c, l, 15f, if (!on) UiColors.text(c) else if (solid) inkOn(accent) else accent, 600).apply {
                gravity = Gravity.CENTER
                isSelected = on
                isFocusable = true
                background = press(c, null, 22, if (!on) Color.TRANSPARENT else if (solid) accent else soft(accent, 0x30))
                setPadding(dp(c, 4), 0, dp(c, 4), 0)
                asButton(this)
                setOnClickListener { if (!on) pick(i) }
            }, LinearLayout.LayoutParams(0, dp(c, 44), 1f))
        }
    }

    /** On / off switch in the row's own colour. */
    fun switch(c: Context, on: Boolean, color: Int) = FrameLayout(c).apply {
        background = box(c, if (on) color else UiColors.line(c), 16, if (on) soft(color, 0x38) else Color.TRANSPARENT)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(View(c).apply { background = box(c, null, 11, if (on) color else UiColors.muted(c)) },
            FrameLayout.LayoutParams(dp(c, 21), dp(c, 21), Gravity.CENTER_VERTICAL or if (on) Gravity.END else Gravity.START).apply {
                marginStart = dp(c, 5); marginEnd = dp(c, 5)
            })
        layoutParams = LinearLayout.LayoutParams(dp(c, 56), dp(c, 32))
    }

    fun picture(c: Context, uri: Any?, radius: Int): ImageView = ImageView(c).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = box(c, null, radius, UiColors.surface2(c))
        clipToOutline = true
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        uri?.let { u -> runCatching { Glide.with(this).load(u).centerCrop().into(this) } }
    }

    /** Settings-style line: coloured icon, title and a small line under it, then [right] or a chevron. */
    fun line(c: Context, icon: Int, color: Int, title: CharSequence, sub: CharSequence? = null, right: View? = null, on: Boolean? = null, act: () -> Unit) = row(c).apply {
        minimumHeight = dp(c, 58)
        background = press(c, null, 14)
        setPadding(0, dp(c, 6), 0, dp(c, 6))
        isFocusable = true
        addView(icon(c, icon, color), LinearLayout.LayoutParams(dp(c, 26), dp(c, 26)))
        addView(column(c).apply {
            addView(text(c, title, 16f, weight = 600, lines = 2))
            if (!sub.isNullOrBlank()) addView(text(c, sub, 14f, UiColors.muted(c), lines = 2), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 1) })
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 16); marginEnd = dp(c, 12) })
        if (right != null) addView(right)
        else if (on == null) addView(icon(c, R.drawable.pi_next, UiColors.muted(c)), LinearLayout.LayoutParams(dp(c, 18), dp(c, 18)))
        if (on != null) ViewCompat.setAccessibilityDelegate(this, object : androidx.core.view.AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: androidx.core.view.accessibility.AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Switch"
                info.isCheckable = true
                info.isChecked = on
            }
        }) else asButton(this)
        setOnClickListener { act() }
    }

    fun toggle(c: Context, icon: Int, color: Int, title: CharSequence, on: Boolean, sub: CharSequence? = null, act: () -> Unit) =
        line(c, icon, color, title, sub, switch(c, on, color), on, act)

    fun dashes(c: Context): View = object : View(c) {
        private val p = Paint().apply {
            style = Paint.Style.STROKE; color = UiColors.line(c); strokeWidth = dp(c, 1).toFloat()
            pathEffect = DashPathEffect(floatArrayOf(dp(c, 4).toFloat(), dp(c, 3).toFloat()), 0f)
        }
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), dp(c, 1))
        override fun onDraw(canvas: Canvas) = canvas.drawLine(0f, height / 2f, width.toFloat(), height / 2f, p)
    }

    fun back(c: Context, title: CharSequence, vararg right: View, act: () -> Unit) = row(c).apply {
        setPadding(dp(c, 10), dp(c, 10), dp(c, 10), dp(c, 6))
        addView(iconButton(c, R.drawable.pi_back, c.getString(R.string.back), UiColors.text(c)) { act() }, LinearLayout.LayoutParams(dp(c, 44), dp(c, 44)))
        addView(head(c, title, 23f), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 4) })
        right.forEach { addView(it, LinearLayout.LayoutParams(dp(c, 44), dp(c, 44))) }
    }

    fun length(c: Context, ms: Long): String {
        val min = ((ms + 30_000L) / 60_000L).coerceAtLeast(if (ms > 0) 1L else 0L)
        return if (min >= 60) c.getString(R.string.pl_len_hm, min / 60, min % 60) else c.getString(R.string.pl_len_m, min)
    }
}

/** A single built view as one list item. */
internal class One(private val make: (Context) -> View) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun getItemCount() = 1
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val v = make(parent.context)
        v.layoutParams = RecyclerView.LayoutParams(-1, -2)
        return object : RecyclerView.ViewHolder(v) {}
    }
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {}
}

/** Thin rounded progress line. */
class ThinBar @JvmOverloads constructor(c: Context, attrs: AttributeSet? = null) : View(c, attrs) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val track = UiColors.line(c)
    var color = ContextCompat.getColor(c, R.color.neon_pink)
        set(v) { field = v; invalidate() }
    var part = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), Afterlight.dp(context, 4))

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        p.strokeWidth = height.toFloat()
        if (layoutDirection == LAYOUT_DIRECTION_RTL) canvas.scale(-1f, 1f, width / 2f, 0f)
        p.color = track
        canvas.drawLine(r, r, width - r, r, p)
        if (part <= 0f) return
        p.color = color
        canvas.drawLine(r, r, r + (width - 2 * r) * part, r, p)
    }
}

/** Progress line with a piece of popcorn as its knob. Can be dragged when [onSeek] is set. */
class PopcornLine @JvmOverloads constructor(c: Context, attrs: AttributeSet? = null) : View(c, attrs) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val d = resources.displayMetrics.density
    var track = UiColors.line(c)
    var ground = UiColors.background(c)
    var color = ContextCompat.getColor(c, R.color.neon_pink)
        set(v) { field = v; invalidate() }
    var part = 0f
        set(v) { val n = v.coerceIn(0f, 1f); if (n != field) { field = n; invalidate() } }
    var dragging = false
        private set
    /** How far the video is loaded, and small ticks (bookmarks, A-B points), as parts of the whole. */
    var buffered = 0f
        set(v) { val n = v.coerceIn(0f, 1f); if (n != field) { field = n; invalidate() } }
    var marks: List<Float> = emptyList()
        set(v) { field = v; invalidate() }
    /** Second value is true when the finger lifts. */
    var onSeek: ((Float, Boolean) -> Unit)? = null

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w),
        if (MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) MeasureSpec.getSize(h) else (28 * d).toInt())

    override fun onDraw(canvas: Canvas) {
        val y = height / 2f
        val r = 2f * d
        val x = r + (width - 2 * r) * part
        p.style = Paint.Style.STROKE
        p.strokeWidth = 4 * d
        p.color = track
        canvas.drawLine(r, y, width - r, y, p)
        if (buffered > part) canvas.drawLine(r, y, r + (width - 2 * r) * buffered, y, p)
        p.color = color
        if (part > 0f) canvas.drawLine(r, y, x, y, p)
        if (marks.isNotEmpty()) {
            p.color = UiColors.text(context)
            p.strokeWidth = 3 * d
            marks.forEach { m -> (r + (width - 2 * r) * m).let { canvas.drawLine(it, y - 6 * d, it, y + 6 * d, p) } }
            p.strokeWidth = 4 * d
        }
        PopcornPiece.draw(canvas, x.coerceIn(17 * d, width - 17 * d), y, d * (if (dragging) 1.6f else 1.3f), ContextCompat.getColor(context, R.color.neon_yellow), ground, p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val seek = onSeek ?: return super.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = true
                part = e.x / width.coerceAtLeast(1)
                seek(part, false)
            }
            MotionEvent.ACTION_UP -> { dragging = false; seek(part, true); invalidate(); performClick() }
            MotionEvent.ACTION_CANCEL -> { dragging = false; seek(part, true); invalidate() }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
    override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (onSeek != null) SeekAccess.describe(info, part)
    }
    override fun performAccessibilityAction(action: Int, args: android.os.Bundle?): Boolean =
        onSeek != null && SeekAccess.act(action, part) { part = it; onSeek?.invoke(it, true) } || super.performAccessibilityAction(action, args)
}

/** The small outlined popcorn piece used as a knob. */
internal object PopcornPiece {
    fun draw(c: Canvas, x: Float, y: Float, scale: Float, color: Int, ground: Int, p: Paint) {
        val wide = p.strokeWidth
        c.save()
        c.translate(x, y)
        c.scale(scale, scale)
        p.style = Paint.Style.FILL
        p.color = ground
        c.drawPath(TorrentArt.KERNEL, p)
        p.style = Paint.Style.STROKE
        p.color = color
        p.strokeWidth = 1.7f
        c.drawPath(TorrentArt.KERNEL, p)
        p.strokeWidth = 1.4f
        c.drawPath(TorrentArt.CREASE, p)
        c.restore()
        p.strokeWidth = wide
    }
}

/** A line-drawn popcorn tub, [pct] full. */
internal fun tub(c: Context, pct: Int, small: Boolean = false, moving: Boolean = false) =
    TorrentArt(c, if (small) TorrentArt.Kind.TUB_SMALL else TorrentArt.Kind.TUB, Neo.pink(c)).apply {
        bind(pct, TorrentArt.State.RUNNING, moving)
    }

/** Thumbnail, name and a small line: a video shown inside a page (not the long list). */
internal fun videoLine(c: Context, title: CharSequence, sub: CharSequence, uri: Uri?, part: Float?, more: ((View) -> Unit)?, open: (View) -> Unit) = Neo.row(c).apply {
    fun dp(n: Int) = Neo.dp(c, n)
    background = Neo.press(c, null, 14)
    isFocusable = true
    addView(Neo.picture(c, uri, 12), LinearLayout.LayoutParams(dp(104), dp(60)))
    addView(Neo.column(c).apply {
        addView(Neo.text(c, title, 16f, weight = 600))
        addView(Neo.text(c, sub, 14f, UiColors.muted(c)), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(1) })
        part?.let { addView(ThinBar(c).apply { this.part = it }, LinearLayout.LayoutParams(-1, dp(4)).apply { topMargin = dp(6) }) }
    }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14); marginEnd = dp(4) })
    if (more != null) addView(Neo.iconButton(c, R.drawable.pi_dots, c.getString(R.string.more) + ", " + title, UiColors.muted(c), 11) { more(it) },
        LinearLayout.LayoutParams(dp(44), dp(44)))
    setOnClickListener { open(it) }
}
