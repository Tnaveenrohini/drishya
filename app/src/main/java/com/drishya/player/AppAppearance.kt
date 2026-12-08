package com.drishya.player

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate

/** Keep stable IDs 0–2 compatible with the settings of existing installs. */
internal enum class AppAppearance(val id: Int, val label: Int, val nightMode: Int) {
    SYSTEM(0, R.string.theme_system, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM),
    PEARL_GLASS(1, R.string.theme_pearl_glass, AppCompatDelegate.MODE_NIGHT_NO),
    MIDNIGHT_VIOLET(2, R.string.theme_midnight_violet, AppCompatDelegate.MODE_NIGHT_YES),
    OCEAN_BLUE(3, R.string.theme_ocean_blue, AppCompatDelegate.MODE_NIGHT_YES);

    fun isNight(context: Context): Boolean = when (this) {
        PEARL_GLASS -> false
        MIDNIGHT_VIOLET, OCEAN_BLUE -> true
        SYSTEM -> (context.applicationContext.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    companion object {
        fun current(context: Context): AppAppearance {
            val id = context.getSharedPreferences(Prefs.SETTINGS, Context.MODE_PRIVATE)
                .getInt(Prefs.THEME, 0)
            return entries.firstOrNull { it.id == id } ?: SYSTEM
        }

        /** Called only on library/command screens, before views are inflated. */
        fun applyPalette(activity: Activity) {
            if (current(activity) == OCEAN_BLUE) activity.setTheme(R.style.Theme_Flikk_Command_Ocean)
            val prefs = activity.getSharedPreferences(Prefs.SETTINGS, Context.MODE_PRIVATE)
            val iconColour = AppIconColour.read(prefs.getString(AppIconColour.PREF, null))
            if (iconColour.overlay != 0) activity.theme.applyStyle(iconColour.overlay, true)
        }
    }
}
