package com.drishya.player

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout

/** First launch: says what the app does and why it asks, before Android's own question appears. */
object PermissionIntro {
    private const val TAG = "filmi_permission_intro"

    fun isShowing(a: Activity) = a.findViewById<ViewGroup>(android.R.id.content).findViewWithTag<View>(TAG) != null

    fun dismiss(a: Activity) {
        val root = a.findViewById<ViewGroup>(android.R.id.content)
        root.findViewWithTag<View>(TAG)?.let { v -> v.animate().alpha(0f).setDuration(200L).withEndAction { root.removeView(v) }.start() }
    }

    fun show(a: Activity, allow: () -> Unit, choose: () -> Unit) {
        val root = a.findViewById<ViewGroup>(android.R.id.content)
        if (root.findViewWithTag<View>(TAG) != null) return
        fun dp(n: Int) = Neo.dp(a, n)
        val page = FrameLayout(a).apply {
            tag = TAG
            setBackgroundColor(UiColors.background(a))
            isClickable = true; isFocusable = true
            @Suppress("DEPRECATION")
            setOnApplyWindowInsetsListener { v, ins -> v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom); ins }
        }
        val col = Neo.column(a).apply { setPadding(dp(20), dp(44), dp(20), dp(22)) }
        col.addView(Theatre(a), LinearLayout.LayoutParams(-1, dp(240)))
        col.addView(Neo.head(a, a.getString(R.string.pg_welcome), 36f).apply { maxLines = 3 }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(28); bottomMargin = dp(12) })
        listOf(
            Triple(R.drawable.pi_film, Neo.pink(a), R.string.pg_w1),
            Triple(R.drawable.pi_lock, Neo.yellow(a), R.string.pg_w2),
            Triple(R.drawable.pi_info, Neo.cyan(a), R.string.pg_w3),
        ).forEach { (icon, color, words) ->
            col.addView(Neo.row(a).apply {
                addView(Neo.icon(a, icon, color), LinearLayout.LayoutParams(dp(24), dp(24)))
                addView(Neo.text(a, a.getString(words), 16f, lines = 3), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(15) })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        }
        col.addView(View(a), LinearLayout.LayoutParams(-1, dp(28), 1f))
        col.addView(Neo.filled(a, a.getString(R.string.pg_w_allow)) { allow() }, LinearLayout.LayoutParams(-1, dp(56)))
        col.addView(Neo.text(a, a.getString(R.string.perm_choose), 15f, UiColors.muted(a), 600).apply {
            gravity = android.view.Gravity.CENTER; background = Neo.press(a, null, 24); isFocusable = true; Neo.asButton(this)
            setOnClickListener { choose() }
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(6) })
        page.addView(android.widget.ScrollView(a).apply { isFillViewport = true; addView(col) }, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, FrameLayout.LayoutParams(-1, -1))
        page.requestApplyInsets()
    }

    /** A line-drawn screen, its curtain rail and a row of seats. */
    private class Theatre(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
        private val path = Path()
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        override fun onDraw(canvas: Canvas) {
            val k = minOf(width / 350f, height / 240f)
            canvas.translate((width - 350 * k) / 2, 0f)
            canvas.scale(k, k)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 4f; p.color = Neo.violet(context); canvas.drawLine(20f, 6f, 330f, 6f, p)
            p.style = Paint.Style.FILL; p.color = UiColors.surface(context); canvas.drawRect(40f, 14f, 310f, 144f, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2.5f; p.color = Neo.cyan(context); canvas.drawRect(40f, 14f, 310f, 144f, p)
            p.color = Neo.yellow(context)
            path.rewind(); path.moveTo(155f, 52f); path.lineTo(199f, 79f); path.lineTo(155f, 106f); path.close(); canvas.drawPath(path, p)
            p.color = Neo.pink(context)
            for (i in 0 until 6) {
                val x = 28f + i * 52
                path.rewind(); path.moveTo(x, 234f); path.lineTo(x, 200f); path.arcTo(x, 183f, x + 34, 217f, 180f, 180f, false); path.lineTo(x + 34, 234f)
                canvas.drawPath(path, p)
            }
        }
    }
}
