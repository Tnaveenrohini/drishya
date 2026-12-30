package com.drishya.player

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** The popcorn bucket, drawn in a 390 x 430 box. Shared by the download screen and the monthly recap card. */
internal object PopcornArt {
    const val W = 390f
    const val H = 430f
    const val RED = 0xFFCF2521.toInt()
    const val DARK_RED = 0xFF8E1512.toInt()
    const val YELLOW = 0xFFFFC53D.toInt()
    const val INK = 0xFF3A0504.toInt()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ease = PathInterpolator(.3f, .1f, .6f, 1f)
    private val stripes = Path().apply {
        moveTo(136f, 240f); lineTo(174f, 240f); lineTo(177f, 405f); lineTo(147f, 405f); close()
        moveTo(212f, 240f); lineTo(250f, 240f); lineTo(239f, 405f); lineTo(209f, 405f); close()
    }
    private val bucket = Path().apply { moveTo(98f, 240f); lineTo(288f, 240f); lineTo(266f, 405f); lineTo(120f, 405f); close() }
    private val smile = Path().apply { moveTo(165f, 335f); quadTo(193f, 378f, 221f, 335f); close() }
    private val tongue = Path().apply { moveTo(182f, 355f); quadTo(193f, 368f, 206f, 354f); quadTo(194f, 346f, 182f, 355f) }

    /** x of each jumping piece and how late it starts, in seconds. */
    private val jumpers = arrayOf(130f to 0f, 165f to .7f, 200f to .3f, 235f to 1.1f, 260f to .5f, 185f to 1.4f)
    private val pile = floatArrayOf(120f, 232f, 148f, 220f, 176f, 226f, 205f, 218f, 233f, 226f, 262f, 232f, 160f, 238f, 220f, 240f, 190f, 240f)

    private fun dot(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        paint.color = color
        c.drawCircle(x, y, r, paint)
    }

    private fun piece(c: Canvas) {
        dot(c, -9f, 2f, 11f, 0xFFFFF3D0.toInt())
        dot(c, 8f, -3f, 12f, 0xFFFFF9E8.toInt())
        dot(c, 1f, 10f, 10f, 0xFFFFE7A8.toInt())
        dot(c, 1f, 1f, 4f, 0xFFF2B33A.toInt())
    }

    private fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k

    fun draw(c: Canvas, t: Float) {
        for ((x, delay) in jumpers) {
            if (t < delay) continue
            val p = ((t - delay) % 1.8f) / 1.8f
            c.save()
            c.translate(x, 215f)
            c.scale(.9f, .9f)
            if (p < .45f) {
                val k = ease.getInterpolation(p / .45f)
                c.translate(mix(0f, 14f, k), mix(30f, -185f, k)); c.rotate(mix(0f, 200f, k))
            } else {
                val k = ease.getInterpolation((p - .45f) / .55f)
                c.translate(mix(14f, 30f, k), mix(-185f, 30f, k)); c.rotate(mix(200f, 380f, k))
            }
            piece(c)
            c.restore()
        }
        for (i in pile.indices step 2) {
            c.save(); c.translate(pile[i], pile[i + 1]); c.scale(1.15f, 1.15f); piece(c); c.restore()
        }
        val s = (1f - kotlin.math.cos(t / .45f * 2f * Math.PI.toFloat())) / 2f
        c.save()
        c.scale(1f + .04f * s, 1f - .05f * s, 193f, 405f)
        paint.color = 0xFFFFF6E0.toInt(); c.drawPath(bucket, paint)
        paint.color = YELLOW; c.drawPath(stripes, paint)
        for (x in floatArrayOf(168f, 218f)) { dot(c, x, 300f, 15f, Color.WHITE); dot(c, x + 2f, 300f, 7f, 0xFF16121C.toInt()) }
        paint.color = 0xFF5A0E0C.toInt(); c.drawPath(smile, paint)
        paint.color = 0xFFFF8A8A.toInt(); c.drawPath(tongue, paint)
        c.restore()
    }
}

/** Moves only while [running], on screen, and when the phone's animations are on. */
internal class PopcornView(c: Context) : View(c) {
    private var t = 1.5f
    private var last = 0L
    var running = false
        set(v) {
            if (field == v) return
            field = v
            last = 0L
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val move = running && ValueAnimator.areAnimatorsEnabled()
        if (move) {
            val now = SystemClock.uptimeMillis()
            if (last != 0L) t += (now - last).coerceAtMost(50L) / 1000f
            last = now
        }
        val k = minOf(width / PopcornArt.W, height / PopcornArt.H)
        canvas.translate((width - PopcornArt.W * k) / 2f, (height - PopcornArt.H * k) / 2f)
        canvas.scale(k, k)
        PopcornArt.draw(canvas, t)
        if (move) postInvalidateOnAnimation()
    }
}

private class PillBar(c: Context) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var pct = 0
        set(v) { field = v; invalidate() }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paint.color = PopcornArt.DARK_RED
        canvas.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, paint)
        if (pct <= 0) return
        paint.color = PopcornArt.YELLOW
        canvas.drawRoundRect(0f, 0f, (w * pct / 100f).coerceAtLeast(h), h, h / 2, h / 2, paint)
    }
}

/** Full-screen "Popcorn pop" view of one download. The Downloader feeds it a fresh [State] every second. */
internal class PopcornScreen(private val a: Activity, val key: String, onClosed: () -> Unit) {
    class State(val title: String, val pct: Int, val side: String, val line: String, val moving: Boolean,
                val done: Boolean, val button: String, val onButton: () -> Unit)

    private val dp = { n: Int -> Afterlight.dp(a, n) }
    private val dialog = Dialog(a, android.R.style.Theme_Material_NoActionBar)
    private val art = PopcornView(a)
    private val bar = PillBar(a)
    private val pct = label(0f, true).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 72f); includeFontPadding = false; letterSpacing = -.04f; maxLines = 1
    }
    private val side = label(15f, weight = 600).apply { gravity = Gravity.END }
    private val title = label(18f, weight = 700).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val line = label(14f)
    private val button = label(17f, weight = 700).apply {
        gravity = Gravity.CENTER; setTextColor(PopcornArt.INK); setPadding(dp(16), dp(12), dp(16), dp(12))
        background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33000000),
            GradientDrawable().apply { setColor(PopcornArt.YELLOW); cornerRadius = dp(27).toFloat() }, null)
        isClickable = true; isFocusable = true
        ViewCompat.setAccessibilityDelegate(this, object : androidx.core.view.AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(v: View, i: androidx.core.view.accessibility.AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(v, i); i.className = "android.widget.Button"
            }
        })
    }
    private var wasDone: Boolean? = null
    val isShowing get() = dialog.isShowing

    private fun label(size: Float, head: Boolean = false, weight: Int = 400) = TextView(a).apply {
        if (size > 0) textSize = size
        setTextColor(Color.WHITE)
        typeface = if (head) Fonts.heading(a) else Fonts.body(a, weight)
    }

    init {
        val wide = a.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val root = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(PopcornArt.RED) }
        val head = FrameLayout(a)
        head.addView(ImageButton(a).apply {
            setImageResource(R.drawable.ic_back); imageTintList = ColorStateList.valueOf(Color.WHITE)
            background = null; contentDescription = a.getString(R.string.back); setOnClickListener { dialog.dismiss() }
        }, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START or Gravity.CENTER_VERTICAL))
        head.addView(label(20f, true).apply { setText(R.string.downloader); ViewCompat.setAccessibilityHeading(this, true) },
            FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        root.addView(head, LinearLayout.LayoutParams(-1, dp(56)).apply { marginStart = dp(8); marginEnd = dp(8) })

        val info = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), 0, dp(24), dp(20)) }
        val top = LinearLayout(a).apply { gravity = Gravity.BOTTOM }
        top.addView(pct)
        top.addView(side, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12); bottomMargin = dp(4) })
        info.addView(top)
        info.addView(bar, LinearLayout.LayoutParams(-1, dp(14)).apply { topMargin = dp(12) })
        info.addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        info.addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        info.addView(button.apply { minHeight = dp(54) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

        val body = LinearLayout(a).apply { orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL }
        if (wide) {
            body.addView(art, LinearLayout.LayoutParams(0, -1, 1f))
            body.addView(android.widget.ScrollView(a).apply { addView(info) }, LinearLayout.LayoutParams(0, -2, 1f).apply { gravity = Gravity.CENTER_VERTICAL })
        } else {
            body.addView(art, LinearLayout.LayoutParams(-1, 0, 1f))
            body.addView(info)
        }
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        dialog.setContentView(root, ViewGroup.LayoutParams(-1, -1))
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(PopcornArt.RED))
            w.setLayout(-1, -1)
            WindowCompat.setDecorFitsSystemWindows(w, false)
            @Suppress("DEPRECATION")
            if (android.os.Build.VERSION.SDK_INT < 35) { w.statusBarColor = Color.TRANSPARENT; w.navigationBarColor = Color.TRANSPARENT }
            WindowCompat.getInsetsController(w, w.decorView).apply { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, i ->
            val b = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            i
        }
        dialog.setOnDismissListener { art.running = false; onClosed() }
    }

    fun bind(s: State) {
        pct.text = "${s.pct}%"
        bar.pct = s.pct
        side.text = s.side
        title.text = s.title
        line.text = s.line
        button.text = s.button
        button.setOnClickListener { s.onButton() }
        art.running = s.moving
        if (s.done && wasDone == false) celebrate()
        wasDone = s.done
        if (!dialog.isShowing) dialog.show()
    }

    private fun celebrate() {
        val root = dialog.window?.decorView as? ViewGroup ?: return
        val c = ConfettiView(a)
        root.addView(c, ViewGroup.LayoutParams(-1, -1))
        c.burst { root.removeView(c) }
    }

    fun close() { if (dialog.isShowing) dialog.dismiss() }
}
