package com.drishya.player

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.TextView

/** Native Afterlight controls. Shares the app's palette and never puts a solid card over video. */
internal object Afterlight {
    val lime get() = AccentColour.bright      // primary action (app colour)
    val iris get() = AccentColour.light       // selection outline
    val ink get() = AccentColour.onBright     // text on the accent
    private val warm = 0xFFF5F1EB.toInt()
    private val muted = 0xFFB8B3C6.toInt()

    fun dp(c: Context, n: Int) = (n * c.resources.displayMetrics.density + .5f).toInt()
    fun shape(c: Context, color: Int, radius: Int, line: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(c, radius).toFloat()
        line?.let { setStroke(dp(c, 1), it) }
    }
    fun gradient(c: Context, start: Int, end: Int, radius: Int = 0,
                 orientation: GradientDrawable.Orientation = GradientDrawable.Orientation.LEFT_RIGHT) =
        GradientDrawable(orientation, intArrayOf(start, end)).apply { cornerRadius = dp(c, radius).toFloat() }
    fun text(c: Context, value: CharSequence, size: Float, color: Int, bold: Boolean = false) = TextView(c).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }
    fun tap(c: Context, title: CharSequence, main: Boolean = false, action: () -> Unit) =
        text(c, title, 13f, if (main) ink else warm, true).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(c, 48)
            setPadding(dp(c, 14), dp(c, 9), dp(c, 14), dp(c, 9))
            background = shape(c, if (main) iris else 0xFF1C1D28.toInt(), 16, if (main) null else 0xFF555062.toInt())
            isFocusable = true
            setOnClickListener { action() }
        }
    data class Option(val title: String, val detail: String = "", val swatch: Int? = null)
    data class Delay(val current: () -> Long, val change: (Long) -> Unit)

    fun choose(
        activity: Activity, title: String, choices: List<Option>, selected: Int,
        subtitle: String? = null, side: Boolean = false, commit: Boolean = false,
        delay: Delay? = null, onPick: (Int) -> Unit,
    ) {
        if (choices.isEmpty() || activity.isFinishing || activity.isDestroyed) return
        val c = activity
        val dialog = Dialog(c)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = FrameLayout(c)
        root.background = if (side) gradient(c, Color.TRANSPARENT, 0xF7090911.toInt()) else ColorDrawable(0xD9090911.toInt())
        root.setOnClickListener { dialog.dismiss() }
        val fullWidth = c.resources.configuration.screenWidthDp
        val width = if (side) (fullWidth * .48f).toInt().coerceIn(270, 454) else (fullWidth - 44).coerceIn(220, 448)
        val pane = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12))
            isClickable = true
        }
        val scroll = ScrollView(c).apply {
            isFillViewport = false
            addView(pane, ViewGroup.LayoutParams(-1, -2))
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val verticalPadding = if (side) 12 else 24
        root.addView(scroll, FrameLayout.LayoutParams(dp(c, minOf(width, fullWidth - 16)), -2,
            if (side) Gravity.CENTER_VERTICAL or Gravity.END else Gravity.CENTER).apply {
            marginEnd = if (side) dp(c, 12) else 0
            topMargin = dp(c, verticalPadding); bottomMargin = dp(c, verticalPadding)
        })
        pane.addView(text(c, title, 27f, warm, true))
        pane.addView(text(c, subtitle ?: c.getString(R.string.afterlight_choose_one), 13f, muted).apply {
            setPadding(0, dp(c, 5), 0, dp(c, 15))
        })
        var pending = selected
        val rows = ArrayList<Pair<LinearLayout, RadioButton>>()
        fun refresh() {
            rows.forEachIndexed { i, (row, radio) ->
                val active = i == pending
                radio.isChecked = active
                row.isSelected = active
                row.background = shape(c, Color.TRANSPARENT, 14, if (active) iris else 0x4DAD9AC4)
            }
        }
        fun confirm() {
            val index = pending
            dialog.dismiss()
            if (index in choices.indices && !c.isFinishing && !c.isDestroyed) onPick(index)
        }
        choices.forEachIndexed { i, option ->
            val row = LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(c, 55)
                setPadding(dp(c, 12), dp(c, 5), dp(c, 5), dp(c, 5))
                isFocusable = true
                contentDescription = listOf(option.title, option.detail).filter { it.isNotEmpty() }.joinToString(", ")
                setOnClickListener { pending = i; refresh(); if (!commit) confirm() }
            }
            option.swatch?.let { col ->
                row.addView(View(c).apply { background = shape(c, col, 7, iris) },
                    LinearLayout.LayoutParams(dp(c, 36), dp(c, 27)).apply { marginEnd = dp(c, 12) })
            }
            val words = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                addView(text(c, option.title, 15f, warm, true))
                if (option.detail.isNotBlank()) addView(text(c, option.detail, 11f, muted))
            }
            row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
            val radio = RadioButton(c).apply {
                isClickable = false; isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                buttonTintList = android.content.res.ColorStateList.valueOf(iris)
            }
            row.addView(radio, LinearLayout.LayoutParams(dp(c, 46), dp(c, 46)))
            rows += row to radio
            pane.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(c, 7) })
        }
        if (delay != null) {
            val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
            row.addView(text(c, c.getString(R.string.audio_delay), 13f, warm, true), LinearLayout.LayoutParams(0, -2, 1f))
            val value = text(c, c.getString(R.string.afterlight_ms, delay.current()), 13f, warm, true).apply {
                gravity = Gravity.CENTER; minWidth = dp(c, 56)
            }
            fun change(delta: Long) {
                delay.change((delay.current() + delta).coerceIn(-5000L, 5000L))
                value.text = c.getString(R.string.afterlight_ms, delay.current())
            }
            row.addView(tap(c, "−") { change(-50L) }.apply { contentDescription = c.getString(R.string.afterlight_less_delay) })
            row.addView(value)
            row.addView(tap(c, "+") { change(50L) }.apply { contentDescription = c.getString(R.string.afterlight_more_delay) })
            pane.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        val buttons = LinearLayout(c).apply { gravity = Gravity.END }
        buttons.addView(tap(c, c.getString(if (commit) R.string.cancel else R.string.close)) { dialog.dismiss() })
        if (commit) buttons.addView(tap(c, c.getString(R.string.afterlight_apply), true) { confirm() },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 10) })
        pane.addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 9) })
        refresh()
        dialog.setContentView(root)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        dialog.show()
        dialog.window?.setLayout(-1, -1)
        if (side) dialog.window?.let { w ->
            androidx.core.view.WindowInsetsControllerCompat(w, w.decorView).hide(
                androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }

    fun labels(a: Activity, title: Int, items: Array<out CharSequence>, selected: Int, onPick: (Int) -> Unit) =
        choose(a, a.getString(title), items.map { Option(it.toString()) }, selected,
            side = a is PlayerActivity && a.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
            onPick = onPick)
}
