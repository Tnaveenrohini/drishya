package com.drishya.player

import android.content.Context
import android.util.TypedValue

/** Colors from the current activity theme. */
object UiColors {
    private fun attr(c: Context, id: Int, fallback: Long): Int {
        val tv = TypedValue()
        return if (c.theme.resolveAttribute(id, tv, true)) tv.data else fallback.toInt()
    }

    fun accent(c: Context) = attr(c, R.attr.flikkAccent, 0xFF9BCCFF)
    fun onAccent(c: Context) = attr(c, R.attr.flikkOnAccent, 0xFF101E35)
    fun text(c: Context) = attr(c, R.attr.flikkText, 0xFFF4F7FF)
    fun muted(c: Context) = attr(c, R.attr.flikkMuted, 0xFFB7C7DF)
    fun line(c: Context) = attr(c, R.attr.flikkLine, 0xFF3F5574)
    fun surface(c: Context) = attr(c, R.attr.flikkSurface, 0xFF18263D)
    fun surface2(c: Context) = attr(c, R.attr.flikkSurface2, 0xFF223552)
    fun icon(c: Context) = attr(c, R.attr.flikkIcon, 0xFFF4F7FF)
}
