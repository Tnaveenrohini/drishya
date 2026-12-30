package com.drishya.player

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Calendar
import java.util.Locale

/**
 * How long videos were really played, per month. Kept on the phone only, and without any names:
 * a video is remembered as a number, just to count different ones.
 */
object WatchStats {
    class Month(val ms: Long, val videos: Set<Int>, val days: Set<Int>, val parts: LongArray,
                val perDay: Map<Int, Long> = emptyMap(), val perVideo: Map<Int, Long> = emptyMap())

    private const val STEP = 20_000L
    private const val COUNTS_AFTER = 15_000L
    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var id: String? = null
    private var since = 0L
    private val tick = object : Runnable {
        override fun run() {
            save()
            main.postDelayed(this, STEP)
        }
    }

    private fun prefs(c: Context) = c.getSharedPreferences("watch_stats", Context.MODE_PRIVATE)

    /** Main thread. [video] is the playing video, or null when nothing (or only music) plays. */
    fun playing(c: Context, video: String?) {
        app = c.applicationContext
        if (video == id) return
        save()
        main.removeCallbacks(tick)
        id = video
        since = SystemClock.elapsedRealtime()
        if (video != null) main.postDelayed(tick, STEP)
    }

    private fun save() {
        val c = app ?: return
        val v = id ?: return
        val now = SystemClock.elapsedRealtime()
        val ms = now - since
        since = now
        if (ms < 1_000) return
        add(c, v, ms, Calendar.getInstance())
    }

    fun add(c: Context, video: String, ms: Long, at: Calendar) {
        val key = key(at)
        val m = month(c, key)
        val part = when (at.get(Calendar.HOUR_OF_DAY)) { in 5..11 -> 0; in 12..16 -> 1; in 17..20 -> 2; else -> 3 }
        m.parts[part] += ms
        val videos = if (ms >= COUNTS_AFTER) m.videos + video.hashCode() else m.videos
        val day = at.get(Calendar.DAY_OF_MONTH)
        val perDay = m.perDay + (day to (m.perDay[day] ?: 0L) + ms)
        // Only the longest ones matter; a full list would grow without end.
        val perVideo = (m.perVideo + (video.hashCode() to (m.perVideo[video.hashCode()] ?: 0L) + ms)).entries.sortedByDescending { it.value }.take(200)
        prefs(c).edit().putString(key, JSONObject().put("ms", m.ms + ms).put("videos", JSONArray(videos))
            .put("days", JSONArray(m.days + day)).put("parts", JSONArray(m.parts.toList()))
            .put("day_ms", JSONObject(perDay.mapKeys { it.key.toString() })).put("video_ms", JSONObject(perVideo.associate { it.key.toString() to it.value })).toString()).apply()
    }

    private fun key(at: Calendar) = String.format(Locale.US, "%04d%02d", at.get(Calendar.YEAR), at.get(Calendar.MONTH) + 1)

    fun thisMonth() = key(Calendar.getInstance())

    /** Newest first, at most a year. */
    fun months(c: Context): List<String> = prefs(c).all.keys.filter { it.length == 6 }.sortedDescending().take(12)

    fun month(c: Context, key: String): Month = runCatching {
        val o = JSONObject(prefs(c).getString(key, null)!!)
        fun ints(n: String) = o.getJSONArray(n).let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }
        val parts = o.getJSONArray("parts")
        Month(o.getLong("ms"), ints("videos"), ints("days"), LongArray(4) { parts.optLong(it) }, times(o, "day_ms"), times(o, "video_ms"))
    }.getOrElse { Month(0, emptySet(), emptySet(), LongArray(4)) }

    private fun times(o: JSONObject, name: String): Map<Int, Long> = o.optJSONObject(name)?.let { t ->
        t.keys().asSequence().mapNotNull { k -> k.toIntOrNull()?.let { it to t.optLong(k) } }.toMap()
    } ?: emptyMap()

    /** How long videos were played on that date. */
    fun day(c: Context, at: Calendar): Long = month(c, key(at)).perDay[at.get(Calendar.DAY_OF_MONTH)] ?: 0L
}

/** Me > "My month in films": one card, ready to share as a picture. */
internal object Recap {
    private const val W = 1080
    private const val H = 1350

    private class Card(c: Context, private val monthName: String, private val m: WatchStats.Month) : View(c) {
        override fun onMeasure(w: Int, h: Int) {
            val width = MeasureSpec.getSize(w)
            setMeasuredDimension(width, width * H / W)
        }

        override fun onDraw(canvas: Canvas) {
            canvas.save()
            canvas.scale(width / W.toFloat(), width / W.toFloat())
            paint(context, canvas, monthName, m)
            canvas.restore()
        }
    }

    private fun duration(c: Context, ms: Long): String {
        val min = ms / 60_000
        return if (min >= 60) c.getString(R.string.pl_len_hm, (min / 60).toInt(), (min % 60).toInt()) else c.getString(R.string.pl_len_m, min.toInt())
    }

    private fun partOfDay(m: WatchStats.Month) = when (m.parts.indices.maxByOrNull { m.parts[it] }) {
        0 -> R.string.recap_morning
        1 -> R.string.recap_afternoon
        2 -> R.string.recap_evening
        else -> R.string.recap_night
    }

    private fun paint(c: Context, canvas: Canvas, monthName: String, m: WatchStats.Month) {
        canvas.drawColor(PopcornArt.RED)
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG)
        fun write(s: String, x: Float, y: Float, size: Float, color: Int, head: Boolean, room: Float) {
            p.typeface = if (head) Fonts.heading(c) else Fonts.body(c, 600)
            p.color = color
            p.textSize = size
            val wide = p.measureText(s)
            if (wide > room) p.textSize = (size * room / wide).coerceAtLeast(size * .5f)
            canvas.drawText(TextUtils.ellipsize(s, p, room, TextUtils.TruncateAt.END).toString(), x, y, p)
        }
        write(monthName, 80f, 150f, 52f, PopcornArt.YELLOW, false, 920f)
        write(duration(c, m.ms), 76f, 320f, 170f, Color.WHITE, true, 928f)
        write(c.getString(R.string.recap_watched), 80f, 390f, 46f, Color.WHITE, false, 920f)

        write(m.videos.size.toString(), 80f, 570f, 110f, Color.WHITE, true, 300f)
        write(c.resources.getQuantityString(R.plurals.recap_videos, m.videos.size), 80f, 625f, 40f, Color.WHITE, false, 300f)
        write(m.days.size.toString(), 80f, 790f, 110f, Color.WHITE, true, 300f)
        write(c.resources.getQuantityString(R.plurals.recap_days, m.days.size), 80f, 845f, 40f, Color.WHITE, false, 300f)

        canvas.save()
        canvas.translate(330f, 440f)
        canvas.scale(1.95f, 1.95f)
        PopcornArt.draw(canvas, 2.2f)
        canvas.restore()

        p.color = PopcornArt.DARK_RED
        canvas.drawRect(0f, 1230f, W.toFloat(), H.toFloat(), p)
        write(c.getString(partOfDay(m)), 80f, 1305f, 42f, Color.WHITE, false, 600f)
        p.typeface = Fonts.heading(c); p.textSize = 42f
        write("Filmi Play", 1000f - p.measureText("Filmi Play"), 1305f, 42f, PopcornArt.YELLOW, true, 300f)
    }

    private fun monthName(c: Context, key: String): String {
        val cal = Calendar.getInstance().apply { clear(); set(key.take(4).toInt(), key.drop(4).toInt() - 1, 1) }
        return android.text.format.DateUtils.formatDateTime(c, cal.timeInMillis,
            android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_NO_MONTH_DAY or android.text.format.DateUtils.FORMAT_SHOW_YEAR)
    }

    fun open(a: AppCompatActivity) {
        val months = WatchStats.months(a).filter { WatchStats.month(a, it).ms >= 60_000 }
        if (months.isEmpty()) {
            Toast.makeText(a, R.string.recap_empty, Toast.LENGTH_LONG).show()
            return
        }
        show(a, months, 0)
    }

    private fun show(a: AppCompatActivity, months: List<String>, index: Int) {
        val dp = { n: Int -> Afterlight.dp(a, n) }
        val key = months[index]
        val m = WatchStats.month(a, key)
        val name = monthName(a, key)
        val dialog = Dialog(a)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Card(a, name, m).apply {
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, dp(24).toFloat())
            }
            clipToOutline = true
            contentDescription = listOf(name, duration(a, m.ms) + " " + a.getString(R.string.recap_watched),
                "${m.videos.size} " + a.resources.getQuantityString(R.plurals.recap_videos, m.videos.size),
                "${m.days.size} " + a.resources.getQuantityString(R.plurals.recap_days, m.days.size), a.getString(partOfDay(m))).joinToString(", ")
        }, LinearLayout.LayoutParams(-1, -2))
        val row = LinearLayout(a)
        fun button(label: String, main: Boolean, act: () -> Unit) {
            row.addView(TextView(a).apply {
                text = label; textSize = 15f; typeface = Fonts.body(a, 700); gravity = Gravity.CENTER; isFocusable = true; maxLines = 1
                ellipsize = TextUtils.TruncateAt.END; setPadding(dp(10), 0, dp(10), 0)
                setTextColor(if (main) PopcornArt.INK else Color.WHITE)
                background = Afterlight.shape(a, if (main) PopcornArt.YELLOW else 0xFF1E212B.toInt(), 25)
                setOnClickListener { act() }
            }, LinearLayout.LayoutParams(0, dp(50), 1f).apply { if (row.childCount > 0) marginStart = dp(8) })
        }
        if (index + 1 < months.size) button(monthName(a, months[index + 1]), false) { dialog.dismiss(); show(a, months, index + 1) }
        else if (index > 0) button(monthName(a, months[0]), false) { dialog.dismiss(); show(a, months, 0) }
        button(a.getString(R.string.share), true) { share(a, name, m, key) }
        col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        dialog.setContentView(ScrollView(a).apply { addView(col) })
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(.85f)
            setLayout(minOf(a.resources.displayMetrics.widthPixels - dp(40), dp(420)), -2)
        }
        dialog.show()
    }

    private fun share(a: AppCompatActivity, name: String, m: WatchStats.Month, key: String) {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        paint(a, Canvas(bmp), name, m)
        Thread {
            val png = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            val uri = Saver.save(a.applicationContext, "filmi_play_$key.png", "image/png", "Filmi Play") { png.inputStream() }
            a.runOnUiThread {
                if (a.isFinishing || a.isDestroyed) return@runOnUiThread
                if (uri == null) Toast.makeText(a, R.string.recap_failed, Toast.LENGTH_LONG).show() else ClipMaker.share(a, uri, "image/png")
            }
        }.start()
    }
}
