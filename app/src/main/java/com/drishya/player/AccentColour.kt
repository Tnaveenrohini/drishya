package com.drishya.player

import android.app.Activity
import android.content.Context

/**
 * App colour: the user's accent (Filmi gold by default). Library screens get a theme overlay
 * with a text-safe shade; the always-dark player gets the bright shade. Code-drawn controls
 * (Afterlight sheets, player buttons) read [bright], [light] and [onBright].
 */
internal object AccentColour {
    const val PREF = "app_accent_v1"
    const val GOLD = "gold"

    data class Choice(val key: String, val swatch: Int, val bright: Int, val onBright: Int, val overlay: Int, val playerOverlay: Int)

    private val gold = Choice(GOLD, 0xFFF5B83D.toInt(), 0xFFF5B83D.toInt(), 0xFF1A1306.toInt(), 0, 0)

    /** Presets first (gold + 7), then 24 hues for "Custom shade". */
    val choices: List<Choice> = listOf(gold) + listOf(
        Choice("saffron", 0xFFFF9933.toInt(), 0xFFFF9933.toInt(), 0xFF1A1306.toInt(), R.style.Accent_saffron, R.style.Accent_Player_saffron),
        Choice("blue", 0xFF5D86F2.toInt(), 0xFF5D86F2.toInt(), 0xFF1A1306.toInt(), R.style.Accent_blue, R.style.Accent_Player_blue),
        Choice("green", 0xFF3FB950.toInt(), 0xFF3FB950.toInt(), 0xFF1A1306.toInt(), R.style.Accent_green, R.style.Accent_Player_green),
        Choice("rose", 0xFFF0729A.toInt(), 0xFFF0729A.toInt(), 0xFF1A1306.toInt(), R.style.Accent_rose, R.style.Accent_Player_rose),
        Choice("teal", 0xFF2EC4B6.toInt(), 0xFF2EC4B6.toInt(), 0xFF1A1306.toInt(), R.style.Accent_teal, R.style.Accent_Player_teal),
        Choice("violet", 0xFFA78BFA.toInt(), 0xFFA78BFA.toInt(), 0xFF1A1306.toInt(), R.style.Accent_violet, R.style.Accent_Player_violet),
        Choice("red", 0xFFF25C54.toInt(), 0xFFF25C54.toInt(), 0xFF1A1306.toInt(), R.style.Accent_red, R.style.Accent_Player_red),
        Choice("hue00", 0xFFF04242.toInt(), 0xFFF04242.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue00, R.style.Accent_Player_hue00),
        Choice("hue01", 0xFFF06E42.toInt(), 0xFFF06E42.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue01, R.style.Accent_Player_hue01),
        Choice("hue02", 0xFFF09942.toInt(), 0xFFF09942.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue02, R.style.Accent_Player_hue02),
        Choice("hue03", 0xFFF0C442.toInt(), 0xFFF0C442.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue03, R.style.Accent_Player_hue03),
        Choice("hue04", 0xFFF0F042.toInt(), 0xFFF0F042.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue04, R.style.Accent_Player_hue04),
        Choice("hue05", 0xFFC4F042.toInt(), 0xFFC4F042.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue05, R.style.Accent_Player_hue05),
        Choice("hue06", 0xFF99F042.toInt(), 0xFF99F042.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue06, R.style.Accent_Player_hue06),
        Choice("hue07", 0xFF6EF042.toInt(), 0xFF6EF042.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue07, R.style.Accent_Player_hue07),
        Choice("hue08", 0xFF42F042.toInt(), 0xFF42F042.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue08, R.style.Accent_Player_hue08),
        Choice("hue09", 0xFF42F06E.toInt(), 0xFF42F06E.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue09, R.style.Accent_Player_hue09),
        Choice("hue10", 0xFF42F099.toInt(), 0xFF42F099.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue10, R.style.Accent_Player_hue10),
        Choice("hue11", 0xFF42F0C4.toInt(), 0xFF42F0C4.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue11, R.style.Accent_Player_hue11),
        Choice("hue12", 0xFF42F0F0.toInt(), 0xFF42F0F0.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue12, R.style.Accent_Player_hue12),
        Choice("hue13", 0xFF42C4F0.toInt(), 0xFF42C4F0.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue13, R.style.Accent_Player_hue13),
        Choice("hue14", 0xFF4299F0.toInt(), 0xFF4299F0.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue14, R.style.Accent_Player_hue14),
        Choice("hue15", 0xFF426EF0.toInt(), 0xFF5E84F2.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue15, R.style.Accent_Player_hue15),
        Choice("hue16", 0xFF4242F0.toInt(), 0xFF7676F4.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue16, R.style.Accent_Player_hue16),
        Choice("hue17", 0xFF6E42F0.toInt(), 0xFF9676F4.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue17, R.style.Accent_Player_hue17),
        Choice("hue18", 0xFF9942F0.toInt(), 0xFFA85EF2.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue18, R.style.Accent_Player_hue18),
        Choice("hue19", 0xFFC442F0.toInt(), 0xFFC442F0.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue19, R.style.Accent_Player_hue19),
        Choice("hue20", 0xFFF042F0.toInt(), 0xFFF042F0.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue20, R.style.Accent_Player_hue20),
        Choice("hue21", 0xFFF042C4.toInt(), 0xFFF042C4.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue21, R.style.Accent_Player_hue21),
        Choice("hue22", 0xFFF04299.toInt(), 0xFFF04299.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue22, R.style.Accent_Player_hue22),
        Choice("hue23", 0xFFF0426E.toInt(), 0xFFF0426E.toInt(), 0xFF1A1306.toInt(), R.style.Accent_hue23, R.style.Accent_Player_hue23)
    )
    val presets get() = choices.take(8)
    val hues get() = choices.drop(8)

    @Volatile var current: Choice = gold
        private set

    val bright get() = current.bright
    val onBright get() = current.onBright
    /** A softer tint of the accent for selection outlines. */
    val light get() = blend(current.bright, 0xFFFFFFFF.toInt(), 0.35f)

    fun load(context: Context) {
        val key = context.getSharedPreferences(Prefs.SETTINGS, Context.MODE_PRIVATE).getString(PREF, GOLD)
        current = choices.firstOrNull { it.key == key } ?: gold
    }

    fun save(context: Context, choice: Choice) {
        context.getSharedPreferences(Prefs.SETTINGS, Context.MODE_PRIVATE).edit().putString(PREF, choice.key).apply()
        current = choice
    }

    /** Call before views are inflated. */
    fun apply(activity: Activity, player: Boolean = false) {
        load(activity)
        val style = if (player) current.playerOverlay else current.overlay
        if (style != 0) activity.theme.applyStyle(style, true)
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(c: Int, s: Int) = (c shr s) and 0xFF
        fun mix(s: Int) = (ch(a, s) + (ch(b, s) - ch(a, s)) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }
}
