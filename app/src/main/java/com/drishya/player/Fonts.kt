package com.drishya.player

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat

/** The design's two typefaces: Space Grotesk for headings and the wordmark, Inter for everything else. */
object Fonts {
    private var head: Typeface? = null
    private val inter = HashMap<Int, Typeface>()

    fun heading(c: Context): Typeface = head ?: (runCatching { ResourcesCompat.getFont(c, R.font.space_grotesk_700) }.getOrNull()
        ?: Typeface.DEFAULT_BOLD).also { head = it }

    fun body(c: Context, weight: Int = 400): Typeface = inter.getOrPut(weight) {
        val id = when {
            weight >= 700 -> R.font.inter_700
            weight >= 600 -> R.font.inter_600
            weight >= 500 -> R.font.inter_500
            else -> R.font.inter_400
        }
        runCatching { ResourcesCompat.getFont(c, id) }.getOrNull() ?: if (weight >= 600) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }
}
