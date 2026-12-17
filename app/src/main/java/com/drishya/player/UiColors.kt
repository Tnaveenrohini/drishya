package com.drishya.player

import android.content.Context
import android.util.TypedValue

/** Colors from the current activity theme. */
object UiColors {
    private fun attr(c: Context, id: Int, fallback: Long): Int {
        val tv = TypedValue()
        return if (c.theme.resolveAttribute(id, tv, true)) tv.data else fallback.toInt()
    }

    fun accent(c: Context) = attr(c, R.attr.flikkAccent, 0xFFA3500C)
    fun onAccent(c: Context) = attr(c, R.attr.flikkOnAccent, 0xFFFFFFFF)
    fun text(c: Context) = attr(c, R.attr.flikkText, 0xFF1B1033)
    fun muted(c: Context) = attr(c, R.attr.flikkMuted, 0xFF5D4F7A)
    fun line(c: Context) = attr(c, R.attr.flikkLine, 0xFFE0D5FA)
    fun background(c: Context) = attr(c, R.attr.flikkBg, 0xFFF7F3FF)
    fun surface(c: Context) = attr(c, R.attr.flikkSurface, 0xFFFFFFFF)
    fun surface2(c: Context) = attr(c, R.attr.flikkSurface2, 0xFFEAE1FF)
    fun icon(c: Context) = attr(c, R.attr.flikkIcon, 0xFF1B1033)

    /** True when the page background is light (light theme). */
    fun isLight(c: Context) = androidx.core.graphics.ColorUtils.calculateLuminance(background(c)) > 0.5
}
