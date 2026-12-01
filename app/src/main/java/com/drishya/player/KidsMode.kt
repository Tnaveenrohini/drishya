package com.drishya.player

import android.content.Context

/** Kids mode: only chosen folders, a daily watch-time limit, PIN to leave. */
object KidsMode {
    private fun p(c: Context) = c.getSharedPreferences("kids_mode", Context.MODE_PRIVATE)
    private fun today() = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())

    fun on(c: Context) = p(c).getBoolean("on", false)
    fun folders(c: Context): Set<String> = p(c).getStringSet("folders", emptySet()) ?: emptySet()

    /** Minutes per day; 0 = no limit. */
    fun limitMin(c: Context) = p(c).getInt("limit", 60)

    fun usedMs(c: Context): Long =
        if (p(c).getString("day", "") == today()) p(c).getLong("used", 0L) else 0L

    fun addUsed(c: Context, ms: Long) {
        p(c).edit().putString("day", today()).putLong("used", usedMs(c) + ms).apply()
    }

    /** Parent unlocked: give 30 more minutes today. */
    fun extend(c: Context) {
        val used = (usedMs(c) - 30 * 60_000L).coerceAtLeast(0L)
        p(c).edit().putString("day", today()).putLong("used", used).apply()
    }

    fun timeUp(c: Context) = on(c) && limitMin(c) > 0 && usedMs(c) >= limitMin(c) * 60_000L

    fun enable(c: Context, folders: Set<String>, limitMin: Int) {
        p(c).edit().putBoolean("on", true).putStringSet("folders", folders).putInt("limit", limitMin).apply()
    }

    fun disable(c: Context) = p(c).edit().putBoolean("on", false).apply()
}
