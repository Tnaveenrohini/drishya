package com.drishya.player

import android.content.Context
import android.view.View
import android.widget.LinearLayout

/** The Settings tab: theme, three shortcuts, then one plain line per setting. */
internal object SettingsPage {
    class Tile(val icon: Int, val color: Int, val name: String, val sub: String, val open: () -> Unit)
    class Line(val icon: Int, val color: Int, val name: String, val sub: String?, val on: Boolean? = null, val open: () -> Unit)

    fun page(themes: List<String>, theme: Int, pickTheme: (Int) -> Unit, tiles: List<Tile>, lines: List<Line>) = One { c ->
        fun dp(n: Int) = Neo.dp(c, n)
        Neo.column(c).apply {
            setPadding(dp(20), dp(2), dp(20), dp(8))
            addView(Neo.segments(c, themes, theme) { pickTheme(it) })
            addView(LinearLayout(c).apply {
                tiles.forEachIndexed { i, t -> addView(tile(c, t), LinearLayout.LayoutParams(0, -1, 1f).apply { if (i > 0) marginStart = dp(10) }) }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16); bottomMargin = dp(8) })
            lines.forEach { l ->
                addView(if (l.on == null) Neo.line(c, l.icon, l.color, l.name, l.sub) { l.open() } else Neo.toggle(c, l.icon, l.color, l.name, l.on, l.sub) { l.open() })
            }
        }
    }

    private fun tile(c: Context, t: Tile): View = Neo.column(c).apply {
        fun dp(n: Int) = Neo.dp(c, n)
        background = Neo.press(c, t.color, 20)
        setPadding(dp(14), dp(16), dp(8), dp(14))
        isFocusable = true
        Neo.asButton(this)
        addView(Neo.icon(c, t.icon, t.color), LinearLayout.LayoutParams(dp(24), dp(24)))
        addView(Neo.text(c, t.name, 15f, weight = 600), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        addView(Neo.text(c, t.sub, 13f, UiColors.muted(c)), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(1) })
        setOnClickListener { t.open() }
    }
}
