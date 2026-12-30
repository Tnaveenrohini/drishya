package com.drishya.player

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.animation.DecelerateInterpolator

/** High-contrast accents on their corresponding light/dark button fills. */
internal enum class DockAccent(
    val key: String, val label: Int, private val light: Int = 0, private val dark: Int = 0,
) {
    THEME("theme", R.string.dock_colour_theme),
    VIOLET("violet", R.string.dock_colour_violet, 0xFF5C2CCD.toInt(), 0xFFC4B5FD.toInt()),
    OCEAN("ocean", R.string.dock_colour_ocean, 0xFF095CA5.toInt(), 0xFF8DD0FF.toInt()),
    MINT("mint", R.string.dock_colour_mint, 0xFF006350.toInt(), 0xFF80E9C9.toInt()),
    ROSE("rose", R.string.dock_colour_rose, 0xFFA02C5F.toInt(), 0xFFFFA8CD.toInt()),
    AMBER("amber", R.string.dock_colour_amber, 0xFF804B00.toInt(), 0xFFFFD383.toInt());

    fun color(context: Context): Int = if (this == THEME) UiColors.accent(context) else {
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (night == Configuration.UI_MODE_NIGHT_YES) dark else light
    }

    companion object {
        const val PREF = "floating_dock_accent_v1"
        fun read(value: String?) = entries.firstOrNull { it.key == value } ?: THEME
    }
}

