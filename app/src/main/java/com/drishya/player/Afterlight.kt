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
    private val warm = 0xFFF6F1E7.toInt()
    private val muted = 0xFFB8B1A4.toInt()
    private val card = 0xFF1A1820.toInt()
    private val hairline = 0xFF34303D.toInt()
    /** The accent at a low alpha, for the selected row's fill. */
    private fun accentTint(alpha: Int) = (lime and 0x00FFFFFF) or (alpha shl 24)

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
        if (bold) typeface = if (size >= 19f) Fonts.heading(c) else Fonts.body(c, 700)
    }
    fun tap(c: Context, title: CharSequence, main: Boolean = false, action: () -> Unit) =
        text(c, title, 13f, if (main) ink else warm, true).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(c, 48)
            textSize = 15f
            setPadding(dp(c, 16), dp(c, 9), dp(c, 16), dp(c, 9))
            background = shape(c, if (main) lime else Color.TRANSPARENT, 24, if (main) null else hairline)
            isFocusable = true
            setOnClickListener { action() }
        }
    data class Option(val title: String, val detail: String = "", val swatch: Int? = null, val icon: Int? = null, val danger: Boolean = false,
                      val drawable: android.graphics.drawable.Drawable? = null, val current: Boolean = false)
    data class Delay(val current: () -> Long, val change: (Long) -> Unit)

    fun choose(
        activity: Activity, title: String, choices: List<Option>, selected: Int,
        subtitle: String? = null, side: Boolean = false, commit: Boolean = false,
        delay: Delay? = null, menu: Boolean = false, multi: BooleanArray? = null, onPick: (Int) -> Unit,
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
            setPadding(dp(c, 18), dp(c, 20), dp(c, 18), dp(c, 16))
            isClickable = true
            if (!side) background = shape(c, card, 28, hairline)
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
        pane.addView(text(c, title, 22f, warm, true))
        val sub = subtitle ?: if (menu) null else c.getString(if (multi != null) R.string.afterlight_choose_any else R.string.afterlight_choose_one)
        if (sub != null) pane.addView(text(c, sub, 13f, muted).apply { setPadding(0, dp(c, 3), 0, dp(c, 16)) })
        else pane.addView(View(c), LinearLayout.LayoutParams(1, dp(c, 14)))
        var pending = selected
        val rows = ArrayList<Pair<LinearLayout, android.widget.CompoundButton>>()
        fun refresh() {
            rows.forEachIndexed { i, (row, radio) ->
                if (menu) return@forEachIndexed
                val active = if (multi != null) multi[i] else i == pending
                radio.isChecked = active
                row.isSelected = active
                row.background = shape(c, if (active) accentTint(if (side) 0x24 else 0x1A) else Color.TRANSPARENT, 18,
                    if (active) lime else if (side) 0x38F6F1E7 else hairline)
            }
        }
        fun confirm() {
            val index = pending
            dialog.dismiss()
            if (c.isFinishing || c.isDestroyed) return
            if (multi != null) onPick(-1) else if (index in choices.indices) onPick(index)
        }
        choices.forEachIndexed { i, option ->
            val row = LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(c, 58)
                setPadding(dp(c, 14), dp(c, 6), dp(c, 6), dp(c, 6))
                isFocusable = true
                contentDescription = listOf(option.title, option.detail).filter { it.isNotEmpty() }.joinToString(", ")
                setOnClickListener {
                    if (multi != null) { multi[i] = !multi[i]; refresh() }
                    else { pending = i; refresh(); if (!commit) confirm() }
                }
                if (menu) background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x22FFFFFF), null, shape(c, Color.WHITE, 16))
            }
            if (option.icon != null || option.drawable != null) {
                val tint = if (option.danger) 0xFFFF8A80.toInt() else warm
                row.addView(android.widget.ImageView(c).apply {
                    if (option.drawable != null) setImageDrawable(option.drawable.mutate()) else setImageResource(option.icon!!)
                    imageTintList = android.content.res.ColorStateList.valueOf(tint)
                    setPadding(dp(c, 10), dp(c, 10), dp(c, 10), dp(c, 10))
                    background = shape(c, if (option.danger) 0x24FF8A80 else 0xFF26232E.toInt(), 12)
                }, LinearLayout.LayoutParams(dp(c, 40), dp(c, 40)).apply { marginEnd = dp(c, 14) })
            }
            option.swatch?.let { col ->
                row.addView(View(c).apply { background = shape(c, col, 7, iris) },
                    LinearLayout.LayoutParams(dp(c, 36), dp(c, 27)).apply { marginEnd = dp(c, 12) })
            }
            val words = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                addView(text(c, option.title, 15f, if (option.danger) 0xFFFF8A80.toInt() else warm, true))
                if (option.detail.isNotBlank()) addView(text(c, option.detail, 12f, muted).apply { setPadding(0, dp(c, 2), 0, 0) })
            }
            row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
            if ((!menu && multi == null && i == selected && choices.size > 2) || (menu && option.current)) {
                row.addView(text(c, c.getString(R.string.afterlight_current), 10f, iris, true).apply {
                    letterSpacing = 0.06f
                    setPadding(dp(c, 8), dp(c, 3), dp(c, 8), dp(c, 3))
                    background = shape(c, 0xFF26232E.toInt(), 8)
                })
            }
            if (menu) row.addView(android.widget.ImageView(c).apply {
                setImageResource(R.drawable.ic_chev_right)
                imageTintList = android.content.res.ColorStateList.valueOf(0xFF6E6879.toInt())
            }, LinearLayout.LayoutParams(dp(c, 18), dp(c, 18)).apply { marginEnd = dp(c, 8) })
            val radio = (if (multi != null) android.widget.CheckBox(c) else RadioButton(c)).apply {
                isClickable = false; isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                buttonTintList = android.content.res.ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(lime, 0xFF8C8696.toInt()))
            }
            if (!menu) row.addView(radio, LinearLayout.LayoutParams(dp(c, 46), dp(c, 46)))
            rows += row to radio
            pane.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(c, if (menu) 2 else 8) })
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
        val twoButtons = commit || multi != null
        buttons.addView(tap(c, c.getString(if (twoButtons) R.string.cancel else R.string.close)) { dialog.dismiss() },
            if (twoButtons) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-2, -2))
        if (twoButtons) buttons.addView(tap(c, c.getString(R.string.afterlight_apply), true) { confirm() },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 10) })
        pane.addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 10) })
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

    /** An action list in the same card (design: "Video options"): icon, words, a chevron; taps act at once. */
    fun menu(a: Activity, title: String, items: List<Option>, subtitle: String? = null, onPick: (Int) -> Unit) =
        choose(a, title, items, -1, subtitle = subtitle, menu = true,
            side = a is PlayerActivity && a.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
            onPick = onPick)

    /** Shows a PopupMenu's items (visible ones, in order) as the designed card instead of a popup. */
    fun popup(a: Activity, title: String, m: android.view.Menu, onItem: (android.view.MenuItem) -> Boolean) {
        val items = (0 until m.size()).map { m.getItem(it) }.filter { it.isVisible && it.isEnabled }
        menu(a, title, items.map { Option(it.title.toString(), drawable = it.icon, current = it.isCheckable && it.isChecked) }) { onItem(items[it]) }
    }

    /** Tick any number; [checked] is updated in place and [done] runs on Apply. */
    fun many(a: Activity, title: String, items: List<Option>, checked: BooleanArray, done: () -> Unit) =
        choose(a, title, items, -1, multi = checked, onPick = { done() })

    fun labels(a: Activity, title: Int, items: Array<out CharSequence>, selected: Int, onPick: (Int) -> Unit) =
        choose(a, a.getString(title), items.map { Option(it.toString()) }, selected,
            side = a is PlayerActivity && a.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
            onPick = onPick)
}
