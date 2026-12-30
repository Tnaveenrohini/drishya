package com.drishya.player

import android.app.Dialog
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import java.util.Calendar

/** Settings > Month: hours watched as popcorn in a tub, the week as bars, and the videos watched the most. */
internal object MonthPage {
    /** An ordinary full film, for "that's 5 full films". */
    private const val FILM_MS = 108 * 60_000L

    fun open(a: AppCompatActivity, videos: List<Video>, play: (Video) -> Unit, more: (Video) -> Unit) {
        fun dp(n: Int) = Neo.dp(a, n)
        val dialog = Dialog(a, R.style.Theme_Flikk_Fullscreen)
        val key = WatchStats.thisMonth()
        val m = WatchStats.month(a, key)
        val page = Neo.column(a).apply { setBackgroundColor(UiColors.background(a)) }
        page.addView(Neo.back(a, a.getString(R.string.pg_this_month),
            Neo.iconButton(a, R.drawable.pi_share, a.getString(R.string.share), UiColors.text(a)) { Recap.open(a) }) { dialog.dismiss() })
        val col = Neo.column(a).apply { setPadding(dp(20), dp(10), dp(20), dp(32)) }

        val hours = m.ms / 3_600_000L
        val films = (m.ms / FILM_MS).toInt()
        col.addView(Neo.row(a).apply {
            // Twenty hours fill the tub.
            val pct = if (m.ms < 60_000L) 0 else (m.ms * 100 / (20 * 3_600_000L)).toInt().coerceIn(6, 100)
            addView(tub(a, pct), LinearLayout.LayoutParams(dp(132), dp(152)))
            addView(Neo.column(a).apply {
                addView(Neo.head(a, if (hours > 0) Neo.length(a, hours * 3_600_000L).substringBefore(" 0") else Neo.length(a, m.ms), 46f, Neo.yellow(a)))
                addView(Neo.text(a, a.getString(R.string.pg_watched_in, monthName(a)) +
                    if (films > 0) ",\n" + a.resources.getQuantityString(R.plurals.pg_films, films, films) else "", 16f, lines = 4).apply { setLineSpacing(0f, 1.25f) })
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(26) })
        })
        if (m.ms < 60_000L) col.addView(Neo.text(a, a.getString(R.string.recap_empty), 15f, UiColors.muted(a), lines = 3), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        col.addView(Neo.head(a, a.getString(R.string.pg_this_week), 20f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(26); bottomMargin = dp(12) })
        col.addView(week(a))

        val byHash = videos.associateBy { it.uri.toString().hashCode() }
        val most = m.perVideo.entries.sortedByDescending { it.value }.mapNotNull { e -> byHash[e.key]?.let { it to e.value } }.filter { it.second >= 60_000L }.take(5)
        if (most.isNotEmpty()) {
            col.addView(Neo.head(a, a.getString(R.string.pg_most), 20f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(26); bottomMargin = dp(8) })
            most.forEach { (v, ms) ->
                col.addView(videoLine(a, v.title, Neo.length(a, ms), v.uri, null, { dialog.dismiss(); more(v) }) { dialog.dismiss(); play(v) },
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7); bottomMargin = dp(7) })
            }
        }
        page.addView(ScrollView(a).apply { addView(col) }, LinearLayout.LayoutParams(-1, 0, 1f))
        UiKit.fitSystemBars(page)
        dialog.setContentView(page)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        dialog.show()
    }

    private fun monthName(c: Context): String =
        java.text.SimpleDateFormat("LLLL", c.resources.configuration.locales[0]).format(Calendar.getInstance().time)

    private fun week(c: Context): View {
        fun dp(n: Int) = Neo.dp(c, n)
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -((cal.get(Calendar.DAY_OF_WEEK) + 5) % 7))
        val name = java.text.SimpleDateFormat("EEE", c.resources.configuration.locales[0])
        val days = (0 until 7).map { val r = Triple(WatchStats.day(c, cal), name.format(cal.time), java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL, c.resources.configuration.locales[0]).format(cal.time)); cal.add(Calendar.DAY_OF_YEAR, 1); r }
        val best = days.maxOf { it.first }
        return LinearLayout(c).apply {
            days.forEach { (ms, label, full) ->
                val top = best >= 60_000L && ms == best
                addView(Neo.column(c).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    contentDescription = full + ", " + Neo.length(c, ms)
                    addView(FrameLayout(c).apply {
                        val h = if (best <= 0) 5 else (110 * ms / best).toInt().coerceAtLeast(5)
                        addView(View(c).apply { background = Neo.box(c, null, minOf(9, h / 2), if (top) Neo.yellow(c) else UiColors.line(c)) },
                            FrameLayout.LayoutParams(dp(26), dp(h), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
                    }, LinearLayout.LayoutParams(-1, dp(110)))
                    addView(Neo.text(c, label, 14f, UiColors.muted(c)).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }
    }
}
