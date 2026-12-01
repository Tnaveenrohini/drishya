package com.drishya.player

import android.content.Context
import android.util.TypedValue

/** Daylight colours from the current theme (light app, dark video player). */
object UiColors {
    private fun attr(c: Context, id: Int, fallback: Long): Int {
        val tv = TypedValue()
        return if (c.theme.resolveAttribute(id, tv, true)) tv.data else fallback.toInt()
    }

    fun accent(c: Context) = attr(c, R.attr.flikkAccent, 0xFF4F46E5)
    fun onAccent(c: Context) = attr(c, R.attr.flikkOnAccent, 0xFFFFFFFF)
    fun text(c: Context) = attr(c, R.attr.flikkText, 0xFF12141C)
    fun muted(c: Context) = attr(c, R.attr.flikkMuted, 0xFF5B6172)
    fun line(c: Context) = attr(c, R.attr.flikkLine, 0xFFE1E4EC)
    fun surface(c: Context) = attr(c, R.attr.flikkSurface, 0xFFFFFFFF)
    fun surface2(c: Context) = attr(c, R.attr.flikkSurface2, 0xFFECEEF4)
    fun icon(c: Context) = attr(c, R.attr.flikkIcon, 0xFF12141C)
}
