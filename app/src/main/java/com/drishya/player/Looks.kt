package com.drishya.player

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import java.util.Calendar

/** Launcher icon styles. Classic keeps the old component name, so icons already on home screens keep working. */
internal enum class IconPack(val key: String, val alias: String, val label: Int, val swatch: Int) {
    CLASSIC("classic", "com.drishya.player.SplashActivity", R.string.icon_classic, 0xFF141826.toInt()),
    DARK("dark", "com.drishya.player.IconDark", R.string.icon_dark, 0xFF000000.toInt()),
    GOLD("gold", "com.drishya.player.IconGold", R.string.icon_gold, 0xFFC99A3A.toInt());

    companion object {
        private const val PREF = "icon_pack_v1"

        fun current(c: Context) = entries.firstOrNull {
            it.key == c.getSharedPreferences(Prefs.SETTINGS, Context.MODE_PRIVATE).getString(PREF, CLASSIC.key)
        } ?: CLASSIC

        /** Turn the chosen icon on before the others off, so there is never a moment with no icon. */
        fun use(c: Context, pack: IconPack) {
            val pm = c.packageManager
            fun set(p: IconPack, on: Boolean) = pm.setComponentEnabledSetting(
                ComponentName(c.packageName, p.alias),
                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP)
            set(pack, true)
            entries.filter { it != pack }.forEach { set(it, false) }
            c.getSharedPreferences(Prefs.SETTINGS, Context.MODE_PRIVATE).edit().putString(PREF, pack.key).apply()
        }
    }
}

/** Festival looks: around Sankranti, Diwali, Christmas and New Year the home greeting changes and gets decorations. */
internal object Festival {
    const val PREF = "festival_looks"
    enum class Kind { SANKRANTI, DIWALI, CHRISTMAS, NEW_YEAR }

    /** Diwali moves every year (Lakshmi Puja day). */
    private val diwali = mapOf(2026 to (Calendar.NOVEMBER to 8), 2027 to (Calendar.OCTOBER to 29), 2028 to (Calendar.OCTOBER to 17))

    fun enabled(c: Context) = c.getSharedPreferences(Prefs.SETTINGS, Context.MODE_PRIVATE).getBoolean(PREF, true)

    fun today(c: Context, now: Calendar = Calendar.getInstance()): Kind? {
        if (!enabled(c)) return null
        val m = now.get(Calendar.MONTH)
        val d = now.get(Calendar.DAY_OF_MONTH)
        if (m == Calendar.JANUARY && d in 12..16) return Kind.SANKRANTI
        // Christmas week, then New Year until 3 January.
        if (m == Calendar.DECEMBER && d in 20..27) return Kind.CHRISTMAS
        if ((m == Calendar.DECEMBER && d >= 28) || (m == Calendar.JANUARY && d <= 3)) return Kind.NEW_YEAR
        val (dm, dd) = diwali[now.get(Calendar.YEAR)] ?: return null
        val day = Calendar.getInstance().apply { clear(); set(now.get(Calendar.YEAR), dm, dd) }
        val diff = (now.timeInMillis - day.timeInMillis) / 86_400_000.0
        return if (diff >= -2.0 && diff < 3.0) Kind.DIWALI else null
    }
}

internal object Greeting {
    /** Greeting line and a short second line for the home header. */
    fun lines(c: Context, festival: Festival.Kind?): Pair<String, String> {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val sub = c.getString(when {
            h in 5..11 -> R.string.greet_morning_sub
            h in 12..16 -> R.string.greet_afternoon_sub
            h in 17..21 -> R.string.greet_evening_sub
            else -> R.string.greet_night_sub
        })
        val festiveSub = when (festival) {
            Festival.Kind.CHRISTMAS -> c.getString(R.string.greet_christmas_sub)
            Festival.Kind.NEW_YEAR -> c.getString(R.string.greet_new_year_sub)
            else -> null
        }
        val hi = when (festival) {
            Festival.Kind.SANKRANTI -> c.getString(R.string.greet_sankranti)
            Festival.Kind.DIWALI -> c.getString(R.string.greet_diwali)
            Festival.Kind.CHRISTMAS -> c.getString(R.string.greet_christmas)
            Festival.Kind.NEW_YEAR -> c.getString(R.string.greet_new_year)
            null -> c.getString(when {
                h in 5..11 -> R.string.greet_morning
                h in 12..16 -> R.string.greet_afternoon
                h in 17..21 -> R.string.greet_evening
                else -> R.string.greet_night
            })
        }
        return hi to (festiveSub ?: sub)
    }
}
