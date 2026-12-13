package com.drishya.player

import android.app.Activity
import android.content.Context
import android.util.TypedValue

/** Black & White theme: accent eppudu white. */
object ThemeColors {
    /** Player screens: the user's app colour in its bright, always-dark form. */
    fun apply(a: Activity) {
        AccentColour.apply(a, player = true)
    }

    fun accent(c: Context): Int {
        val tv = TypedValue()
        return if (c.theme.resolveAttribute(R.attr.flikkAccent, tv, true)) tv.data else 0xFFFFFFFF.toInt()
    }
}
