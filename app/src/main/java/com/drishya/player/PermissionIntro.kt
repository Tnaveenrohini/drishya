package com.drishya.player

import android.app.Activity
import android.content.res.ColorStateList
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils

/** First launch (design: Permission artboard): explains access before Android's own dialog appears. */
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
        val dp = { n: Int -> Afterlight.dp(a, n) }
        val accent = UiColors.accent(a)
        val muted = 0xFFABA5B5.toInt()
        val text = 0xFFF6F1E7.toInt()
        val page = FrameLayout(a).apply {
            tag = TAG
            setBackgroundColor(0xFF0E0D12.toInt())
            isClickable = true; isFocusable = true
            setOnApplyWindowInsetsListener { v, ins -> v.setPadding(0, ins.systemWindowInsetTop, 0, ins.systemWindowInsetBottom); ins }
        }
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(64), dp(28), dp(34))
        }
        col.addView(ImageView(a).apply { setImageResource(R.drawable.ic_logo) },
            LinearLayout.LayoutParams(dp(96), dp(96)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        col.addView(TextView(a).apply {
            setText(R.string.perm_title); textSize = 30f; typeface = Fonts.heading(a); setTextColor(text)
            gravity = Gravity.CENTER; letterSpacing = -.02f; setLineSpacing(0f, 1.05f)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(28) })
        col.addView(TextView(a).apply {
            setText(R.string.perm_sub); textSize = 15f; typeface = Fonts.body(a); setTextColor(muted)
            gravity = Gravity.CENTER; setLineSpacing(0f, 1.3f)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        listOf(
            Triple(R.drawable.ic_lock, R.string.perm_point1, R.string.perm_point1_sub),
            Triple(R.drawable.ic_folder, R.string.perm_point2, R.string.perm_point2_sub),
            Triple(R.drawable.ic_check, R.string.perm_point3, R.string.perm_point3_sub),
        ).forEachIndexed { i, (icon, title, sub) ->
            val row = LinearLayout(a)
            row.addView(ImageView(a).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(accent)
                background = Afterlight.shape(a, ColorUtils.setAlphaComponent(accent, 0x29), 10)
                setPadding(dp(7), dp(7), dp(7), dp(7))
            }, LinearLayout.LayoutParams(dp(32), dp(32)))
            val words = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            words.addView(TextView(a).apply { setText(title); textSize = 15f; typeface = Fonts.body(a, 600); setTextColor(text) })
            words.addView(TextView(a).apply {
                setText(sub); textSize = 13f; typeface = Fonts.body(a); setTextColor(muted); setLineSpacing(0f, 1.25f)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
            row.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
            col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (i == 0) 30 else 16) })
        }
        col.addView(View(a), LinearLayout.LayoutParams(-1, 0, 1f))
        val onAccent = if (ColorUtils.calculateContrast(0xFF1A1306.toInt(), accent) >= ColorUtils.calculateContrast(0xFFFFFFFF.toInt(), accent)) 0xFF1A1306.toInt() else 0xFFFFFFFF.toInt()
        col.addView(TextView(a).apply {
            setText(R.string.perm_allow); textSize = 16f; typeface = Fonts.body(a, 700); setTextColor(onAccent)
            gravity = Gravity.CENTER; background = Afterlight.shape(a, accent, 27)
            isFocusable = true; setOnClickListener { allow() }
        }, LinearLayout.LayoutParams(-1, dp(54)))
        col.addView(TextView(a).apply {
            setText(R.string.perm_choose); textSize = 15f; typeface = Fonts.body(a, 600); setTextColor(text)
            gravity = Gravity.CENTER; background = Afterlight.shape(a, 0, 27, 0xFF34303D.toInt())
            ellipsize = TextUtils.TruncateAt.END; maxLines = 1
            isFocusable = true; setOnClickListener { choose() }
        }, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(10) })
        page.addView(android.widget.ScrollView(a).apply { isFillViewport = true; addView(col) }, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, FrameLayout.LayoutParams(-1, -1))
        page.requestApplyInsets()
    }
}
