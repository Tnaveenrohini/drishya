package com.drishya.player

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import kotlin.math.abs

private fun onColour(accent: Int) =
    if (ColorUtils.calculateContrast(0xFF1A1306.toInt(), accent) >= ColorUtils.calculateContrast(Color.WHITE, accent)) 0xFF1A1306.toInt() else Color.WHITE

/** Home top: "Good evening" and a short line; around festivals a festival greeting with kites or lamps. */
internal class GreetingAdapter(private val festival: Festival.Kind?) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun getItemCount() = 1
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val c = parent.context
        fun dp(n: Int) = Afterlight.dp(c, n)
        val (hi, sub) = Greeting.lines(c, festival)
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(4), dp(16), dp(10))
            layoutParams = RecyclerView.LayoutParams(-1, -2)
        }
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(c).apply {
            text = hi
            textSize = 13f
            typeface = Fonts.body(c, 700)
            setTextColor(UiColors.accent(c))
        })
        col.addView(TextView(c).apply {
            text = sub
            textSize = 20f
            typeface = Fonts.heading(c)
            setTextColor(UiColors.text(c))
        })
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        if (festival != null) row.addView(ImageView(c).apply {
            setImageResource(when (festival) {
                Festival.Kind.SANKRANTI -> R.drawable.festival_kites
                Festival.Kind.DIWALI -> R.drawable.festival_lamps
                Festival.Kind.CHRISTMAS -> R.drawable.festival_christmas
                Festival.Kind.NEW_YEAR -> R.drawable.festival_new_year
            })
            contentDescription = null
        }, LinearLayout.LayoutParams(dp(96), dp(64)))
        if (festival != Festival.Kind.CHRISTMAS && festival != Festival.Kind.NEW_YEAR) return object : RecyclerView.ViewHolder(row) {}
        // Christmas: soft snow; New Year: gold sparkles. Drawn behind the greeting for a few seconds only.
        val box = FrameLayout(c).apply { layoutParams = RecyclerView.LayoutParams(-1, -2) }
        box.addView(FestiveSky(c, festival == Festival.Kind.CHRISTMAS), FrameLayout.LayoutParams(-1, -1))
        row.layoutParams = FrameLayout.LayoutParams(-1, -2)
        box.addView(row)
        return object : RecyclerView.ViewHolder(box) {}
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {}
}

/** Falling snow or rising gold sparkles behind the festival greeting; stops after a few seconds and when animations are off. */
private class FestiveSky(c: android.content.Context, private val snow: Boolean) : View(c) {
    private val rnd = java.util.Random(7)
    private val n = 26
    private val xs = FloatArray(n) { rnd.nextFloat() }
    private val ys = FloatArray(n) { rnd.nextFloat() }
    private val rs = FloatArray(n) { 1f + rnd.nextFloat() * 2.2f }
    private val sp = FloatArray(n) { 0.04f + rnd.nextFloat() * 0.08f }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var start = 0L
    private val runMs = 8_000L
    private val density = resources.displayMetrics.density

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); start = 0L; invalidate() }

    override fun onDraw(canvas: Canvas) {
        val now = android.os.SystemClock.uptimeMillis()
        if (start == 0L) start = now
        val animate = android.animation.ValueAnimator.areAnimatorsEnabled() && now - start < runMs
        val t = if (animate) (now - start) / 1000f else 2.5f
        // Fade out at the end so the dots do not just stop in the air.
        val fade = if (animate) (1f - ((now - start - (runMs - 1500)).coerceAtLeast(0) / 1500f)).coerceIn(0f, 1f) else 0.55f
        for (i in 0 until n) {
            var y = (ys[i] + sp[i] * t) % 1f
            if (!snow) y = 1f - y
            val x = xs[i] + 0.02f * kotlin.math.sin(t * 1.3f + i).toFloat()
            val a = if (snow) 150 else (90 + 110 * abs(kotlin.math.sin(t * 2f + i))).toInt()
            paint.color = ColorUtils.setAlphaComponent(if (snow) Color.WHITE else 0xFFFFCF6A.toInt(), (a * fade).toInt())
            canvas.drawCircle(x * width, y * height, rs[i] * density * (if (snow) 1f else 0.8f), paint)
        }
        if (animate) postInvalidateOnAnimation()
    }
}

/** Folder page top: blurred backdrop from the first video, a poster, name, count · size · length, Play all and Shuffle. */
internal class FolderPosterAdapter(
    private val name: String,
    private val videos: List<Video>,
    private val playAll: () -> Unit,
    private val shuffle: () -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun getItemCount() = 1
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val c = parent.context
        fun dp(n: Int) = Afterlight.dp(c, n)
        val bg = UiColors.background(c)
        val frame = FrameLayout(c).apply { layoutParams = RecyclerView.LayoutParams(-1, -2) }
        val first = videos.firstOrNull()
        val back = ImageView(c).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0.8f
            if (Build.VERSION.SDK_INT >= 31) setRenderEffect(android.graphics.RenderEffect.createBlurEffect(dp(24).toFloat(), dp(24).toFloat(), android.graphics.Shader.TileMode.CLAMP))
        }
        // A tiny decode is already blurry when stretched; on Android 12+ a real blur goes on top.
        first?.let { runCatching { Glide.with(back).load(it.uri).override(48, 27).centerCrop().into(back) } }
        frame.addView(back, FrameLayout.LayoutParams(-1, dp(240)))
        frame.addView(View(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(ColorUtils.setAlphaComponent(bg, 40), ColorUtils.setAlphaComponent(bg, 200), bg))
        }, FrameLayout.LayoutParams(-1, dp(240)))
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(28), dp(16), dp(10)) }
        val top = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        val poster = ImageView(c).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = Afterlight.shape(c, 0xFF2E2540.toInt(), 16)
            clipToOutline = true
            elevation = dp(8).toFloat()
        }
        first?.let { runCatching { Glide.with(poster).load(it.uri).centerCrop().into(poster) } }
        top.addView(poster, LinearLayout.LayoutParams(dp(110), dp(140)))
        val words = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, dp(4)) }
        words.addView(TextView(c).apply {
            setText(R.string.folder_label); textSize = 11f; letterSpacing = 0.08f; typeface = Fonts.body(c, 700)
            setTextColor(UiColors.accent(c))
        })
        words.addView(TextView(c).apply {
            text = name; textSize = 26f; typeface = Fonts.heading(c); setTextColor(UiColors.text(c)); maxLines = 2
        })
        val total = videos.sumOf { it.durationMs.coerceAtLeast(0L) }
        val h = total / 3_600_000L
        val m = (total / 60_000L) % 60
        val len = if (h > 0) c.getString(R.string.pl_len_hm, h, m) else c.getString(R.string.pl_len_m, m)
        words.addView(TextView(c).apply {
            text = listOf(c.resources.getQuantityString(R.plurals.pl_videos, videos.size, videos.size), formatSize(videos.sumOf { it.sizeBytes }), len).joinToString(" · ")
            textSize = 12f; typeface = Fonts.body(c); setTextColor(UiColors.muted(c))
        })
        top.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(top)
        val accent = UiColors.accent(c)
        val on = onColour(accent)
        val btns = LinearLayout(c)
        listOf(Triple(R.string.pl_play_all, R.drawable.neon_play, true), Triple(R.string.pl_shuffle, R.drawable.neon_shuffle, false)).forEachIndexed { i, (label, icon, main) ->
            val b = FrameLayout(c).apply {
                background = Afterlight.shape(c, if (main) accent else ColorUtils.setAlphaComponent(UiColors.text(c), 26), 22)
                isFocusable = true
                isClickable = true
                setOnClickListener { if (main) playAll() else shuffle() }
            }
            b.addView(TextView(c).apply {
                setText(label); textSize = 14f; typeface = Fonts.body(c, if (main) 700 else 600)
                val ink = if (main) on else UiColors.text(c)
                setTextColor(ink)
                setCompoundDrawablesRelative(c.getDrawable(icon)?.mutate()?.apply { setBounds(0, 0, dp(20), dp(20)); setTint(if (main) ink else androidx.core.content.ContextCompat.getColor(c, R.color.neon_orange)) }, null, null, null)
                compoundDrawablePadding = dp(8)
            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            NeonIcons.greet(b)
            btns.addView(b, LinearLayout.LayoutParams(0, dp(44), 1f).apply { if (i == 1) marginStart = dp(10) })
        }
        col.addView(btns, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        frame.addView(col, FrameLayout.LayoutParams(-1, -2))
        return object : RecyclerView.ViewHolder(frame) {}
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {}
}

/**
 * Swipe a video row left to show Playlist, Share and Delete behind it.
 * Only rows from a [VideoRowAdapter] slide; everything else scrolls as usual.
 */
internal class SwipeRows(
    private val recycler: RecyclerView,
    private val enabled: () -> Boolean,
    private val onAction: (video: Video, action: Int) -> Unit,
) : RecyclerView.ItemDecoration(), RecyclerView.OnItemTouchListener {
    companion object {
        const val PLAYLIST = 0
        const val SHARE = 1
        const val DELETE = 2
    }

    private val c = recycler.context
    private val slot = Afterlight.dp(c, 72).toFloat()
    private val width = slot * 3
    private val slop = ViewConfiguration.get(c).scaledTouchSlop
    private val colours = intArrayOf(0xFF3D5AFE.toInt(), 0xFF2E9B6A.toInt(), 0xFFE5484D.toInt())
    private val icons = intArrayOf(R.drawable.ic_playlist_add, R.drawable.ic_share, R.drawable.ic_delete)
    private val labels = intArrayOf(R.string.swipe_playlist, R.string.share, R.string.delete)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = Afterlight.dp(c, 11).toFloat()
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private var downX = 0f
    private var downY = 0f
    private var dragging: View? = null
    private var startTx = 0f
    private var open: View? = null

    init {
        recycler.addItemDecoration(this)
        recycler.addOnItemTouchListener(this)
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) close()
            }
        })
    }

    private fun rowAt(x: Float, y: Float): View? {
        val v = recycler.findChildViewUnder(x, y) ?: return null
        val h = recycler.getChildViewHolder(v)
        return if (h.bindingAdapter is VideoRowAdapter) v else null
    }

    fun close() {
        open?.animate()?.translationX(0f)?.setDuration(180)?.start()
        open = null
    }

    override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; dragging = null
                val o = open
                if (o != null) {
                    // A tap on the open row's buttons runs the action; a tap anywhere else closes it.
                    if (e.y >= o.top && e.y <= o.bottom && e.x >= o.right + o.translationX) return true
                    if (!(e.y >= o.top && e.y <= o.bottom)) { close(); return true }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!enabled()) return false
                val dx = e.x - downX
                val dy = e.y - downY
                if (dragging == null && abs(dx) > slop && abs(dx) > abs(dy) * 1.5f) {
                    val row = rowAt(downX, downY) ?: return false
                    if (open != null && open !== row) close()
                    dragging = row
                    startTx = row.translationX
                    rv.parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
        val row = dragging
        if (row == null) {
            // Tap handling for an open row.
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                val o = open ?: return
                if (e.y >= o.top && e.y <= o.bottom && e.x >= o.right + o.translationX) {
                    val i = ((e.x - (o.right + o.translationX)) / slot).toInt().coerceIn(0, 2)
                    val h = rv.getChildViewHolder(o)
                    val ad = h.bindingAdapter as? VideoRowAdapter
                    val pos = h.bindingAdapterPosition
                    close()
                    if (ad != null && pos != RecyclerView.NO_POSITION) ad.videoAt(pos)?.let { onAction(it, i) }
                }
            }
            return
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                row.translationX = (startTx + e.x - downX).coerceIn(-width, 0f)
                rv.invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val keep = row.translationX < -width / 2
                row.animate().translationX(if (keep) -width else 0f).setDuration(180)
                    .setUpdateListener { rv.invalidate() }.start()
                open = if (keep) row else null
                dragging = null
            }
        }
    }

    override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {}

    override fun onDraw(cv: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        for (i in 0 until parent.childCount) {
            val v = parent.getChildAt(i)
            if (v.translationX >= 0f) continue
            val left = v.right + v.translationX
            for (k in 0..2) {
                val l = v.right - width + k * slot
                val r = l + slot
                if (r <= left) continue
                paint.color = colours[k]
                cv.save()
                cv.clipRect(left, v.top.toFloat(), v.right.toFloat(), v.bottom.toFloat())
                cv.drawRect(RectF(l, v.top.toFloat(), r, v.bottom.toFloat()), paint)
                val cx = (l + r) / 2
                val cy = (v.top + v.bottom) / 2f
                val s = Afterlight.dp(c, 20)
                ContextCompat.getDrawable(c, icons[k])?.mutate()?.let { d ->
                    d.setTint(Color.WHITE)
                    d.setBounds((cx - s / 2).toInt(), (cy - s).toInt(), (cx + s / 2).toInt(), cy.toInt())
                    d.draw(cv)
                }
                cv.drawText(c.getString(labels[k]), cx, cy + Afterlight.dp(c, 16), text)
                cv.restore()
            }
        }
    }
}

/** Hold a thumbnail: a small muted 3-second clip from the middle of the video plays above it until you let go. */
@OptIn(UnstableApi::class)
internal object PreviewPeek {
    private var popup: PopupWindow? = null
    private var player: ExoPlayer? = null

    @SuppressLint("ClickableViewAccessibility")
    fun attach(thumb: View, video: () -> Video?) {
        thumb.setOnLongClickListener {
            video()?.let { show(thumb, it) }
            true
        }
        thumb.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) dismiss()
            false
        }
    }

    private fun show(anchor: View, v: Video) {
        dismiss()
        val c = anchor.context
        fun dp(n: Int) = Afterlight.dp(c, n)
        val w = dp(260)
        val h = dp(146)
        val box = FrameLayout(c).apply {
            background = Afterlight.shape(c, Color.BLACK, 16)
            clipToOutline = true
            elevation = dp(12).toFloat()
        }
        val texture = TextureView(c)
        box.addView(texture, FrameLayout.LayoutParams(-1, -1))
        box.addView(TextView(c).apply {
            setText(R.string.preview_label)
            textSize = 9f
            typeface = Fonts.body(c, 700)
            setTextColor(Color.WHITE)
            background = Afterlight.shape(c, 0x99000000.toInt(), 6)
            setPadding(dp(6), dp(1), dp(6), dp(1))
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(6), dp(6), 0) })
        val start = if (v.durationMs > 20_000) v.durationMs / 2 else 0L
        val p = ExoPlayer.Builder(c).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ALL
            setVideoTextureView(texture)
            setMediaItem(MediaItem.Builder().setUri(v.uri).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(start).setEndPositionMs(start + 3000).build()).build())
            prepare()
            play()
        }
        player = p
        val pw = PopupWindow(box, w, h, false).apply {
            elevation = dp(12).toFloat()
            isTouchable = false
            animationStyle = android.R.style.Animation_Dialog
        }
        popup = pw
        anchor.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val y = (loc[1] - h - dp(8)).coerceAtLeast(dp(40))
        runCatching { pw.showAtLocation(anchor.rootView, Gravity.TOP or Gravity.START, loc[0].coerceAtMost(anchor.rootView.width - w - dp(8)).coerceAtLeast(dp(8)), y) }
    }

    fun dismiss() {
        runCatching { popup?.dismiss() }
        popup = null
        player?.release()
        player = null
    }
}
