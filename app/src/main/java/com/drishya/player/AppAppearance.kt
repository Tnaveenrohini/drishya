package com.drishya.player

import android.app.Activity
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

/** Keep stable IDs 0–2 compatible with the settings of existing installs. */
internal enum class AppAppearance(val id: Int, val label: Int, val nightMode: Int) {
    SYSTEM(0, R.string.afterlight_theme_dark, AppCompatDelegate.MODE_NIGHT_YES),
    PEARL_GLASS(1, R.string.afterlight_theme_white, AppCompatDelegate.MODE_NIGHT_NO),
    MIDNIGHT_VIOLET(2, R.string.afterlight_theme_dark, AppCompatDelegate.MODE_NIGHT_YES),
    OCEAN_BLUE(3, R.string.afterlight_theme_clear, AppCompatDelegate.MODE_NIGHT_YES),
    FOLLOW_PHONE(4, R.string.theme_system_short, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM),
    PURE_BLACK(5, R.string.theme_black, AppCompatDelegate.MODE_NIGHT_YES);

    fun isNight(context: Context): Boolean = when (this) {
        PEARL_GLASS -> false
        MIDNIGHT_VIOLET, OCEAN_BLUE, PURE_BLACK -> true
        SYSTEM -> true
        FOLLOW_PHONE -> (context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    companion object {
        fun current(context: Context): AppAppearance {
            val id = context.getSharedPreferences(Prefs.SETTINGS, Context.MODE_PRIVATE)
                .getInt(Prefs.THEME, 0)
            return entries.firstOrNull { it.id == id } ?: SYSTEM
        }

        /** Called only on library/command screens, before views are inflated. */
        fun applyPalette(activity: Activity) {
            if (current(activity) == OCEAN_BLUE) activity.theme.applyStyle(R.style.NexPlayTransparentOverlay, true)
            if (current(activity) == PURE_BLACK) activity.theme.applyStyle(R.style.NexPlayBlackOverlay, true)
            val prefs = activity.getSharedPreferences(Prefs.SETTINGS, Context.MODE_PRIVATE)
            val iconColour = AppIconColour.read(prefs.getString(AppIconColour.PREF, null))
            if (iconColour.overlay != 0) activity.theme.applyStyle(iconColour.overlay, true)
            AccentColour.apply(activity)
        }
    }
}
