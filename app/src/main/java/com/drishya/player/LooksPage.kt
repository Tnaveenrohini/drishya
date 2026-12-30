package com.drishya.player

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout

/** Settings > Looks: colours, Downloads page look, background, app icon and the small extras, all on one page. */
internal object LooksPage {
    class Colour(val name: String, val swatch: Int, val on: Boolean, val pick: () -> Unit)
    class Tile(val name: String, val on: Boolean, val icon: Int = 0, val color: Int = 0, val art: Drawable? = null, val pick: () -> Unit)
    class Block(val title: String, val tiles: List<Tile>)

    fun page(colours: List<Colour>, blocks: List<Block>, lines: List<SettingsPage.Line>) = One { c ->
        fun dp(n: Int) = Neo.dp(c, n)
        Neo.column(c).apply {
            setPadding(0, dp(4), 0, dp(8))
            addView(title(c, c.getString(R.string.pg_colour)))
            addView(strip(c, colours.map { disc(c, it) }, 12))
            blocks.forEach { b ->
                addView(title(c, b.title), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
                addView(strip(c, b.tiles.map { tile(c, it) }, 10))
            }
            addView(Neo.dashes(c), LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(20), dp(22), dp(20), dp(8)) })
            lines.forEach { l ->
                addView(if (l.on == null) Neo.line(c, l.icon, l.color, l.name, l.sub) { l.open() } else Neo.toggle(c, l.icon, l.color, l.name, l.on, l.sub) { l.open() },
                    LinearLayout.LayoutParams(-1, -2).apply { marginStart = dp(20); marginEnd = dp(20) })
            }
        }
    }

    private fun title(c: Context, t: String) = Neo.text(c, t, 16f, weight = 600).apply {
        setPadding(Neo.dp(c, 20), 0, Neo.dp(c, 20), Neo.dp(c, 10))
        androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
    }

    private fun strip(c: Context, views: List<View>, gap: Int) = HorizontalScrollView(c).apply {
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        setPadding(Neo.dp(c, 20), 0, Neo.dp(c, 20 - gap), 0)
        addView(LinearLayout(c).apply {
            views.forEach { v -> addView(v, LinearLayout.LayoutParams(v.layoutParams.width, v.layoutParams.height).apply { marginEnd = Neo.dp(c, gap) }) }
        })
    }

    private fun disc(c: Context, k: Colour): View = FrameLayout(c).apply {
        fun dp(n: Int) = Neo.dp(c, n)
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        if (k.on) background = Neo.box(c, UiColors.text(c), 24)
        addView(View(c).apply { background = Neo.box(c, null, 19, k.swatch) }, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER))
        contentDescription = k.name
        isSelected = k.on
        isFocusable = true
        Neo.asButton(this)
        setOnClickListener { k.pick() }
    }

    private fun tile(c: Context, t: Tile): View = Neo.column(c).apply {
        fun dp(n: Int) = Neo.dp(c, n)
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(104), dp(104))
        background = Neo.press(c, if (t.on) UiColors.accent(c) else UiColors.line(c), 20)
        addView(ImageView(c).apply {
            if (t.art != null) { setImageDrawable(t.art); background = Neo.box(c, null, 12); clipToOutline = true }
            else { setImageResource(t.icon); imageTintList = android.content.res.ColorStateList.valueOf(t.color) }
        }, LinearLayout.LayoutParams(dp(if (t.art != null) 48 else 32), dp(if (t.art != null) 48 else 32)))
        addView(Neo.text(c, t.name, 14f, if (t.on) UiColors.accent(c) else UiColors.text(c), 600, 2).apply {
            gravity = Gravity.CENTER; setPadding(dp(6), 0, dp(6), 0)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        isSelected = t.on
        isFocusable = true
        Neo.asButton(this)
        setOnClickListener { t.pick() }
    }
}
