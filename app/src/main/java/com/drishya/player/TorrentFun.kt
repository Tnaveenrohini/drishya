package com.drishya.player

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.animation.LinearInterpolator
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/** Roju ki entha download ayyindo lekka (daily stats card kosam). */
object TorrentStats {
    private val last = HashMap<String, Long>()
    private val fmt = SimpleDateFormat("yyyyMMdd", Locale.US)

    private fun prefs(c: Context) = c.getSharedPreferences("torrent_stats", Context.MODE_PRIVATE)

    private fun key(d: Date) = "d_" + fmt.format(d)

    /** hash -> ippati varaku download ayina bytes. Kotha bytes ni ee roju lo kaluputhundi. */
    @Synchronized
    fun sample(c: Context, done: Map<String, Long>) {
        var add = 0L
        done.forEach { (h, v) ->
            val prev = last[h]
            if (prev != null && v > prev) add += v - prev
            last[h] = v
        }
        if (add <= 0) return
        val p = prefs(c)
        val k = key(Date())
        p.edit().putLong(k, p.getLong(k, 0) + add).apply()
    }

    fun today(c: Context): Long = prefs(c).getLong(key(Date()), 0)

    /** Last 7 days, paatadi modhata. */
    fun week(c: Context): List<Long> {
        val p = prefs(c)
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -6)
        return (0 until 7).map {
            val v = p.getLong(key(cal.time), 0)
            cal.add(Calendar.DAY_OF_YEAR, 1)
            v
        }
    }
}

object TorrentText {
    private val SITE = Regex(
        "^\\s*(?:\\[[^\\]]*]\\s*|(?:www\\.)?[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,6}\\s*[-–—_|:]+\\s*)+"
    )
    private val RES = Regex("(2160p|1440p|1080p|720p|576p|480p|4K)", RegexOption.IGNORE_CASE)

    /** "www.site.xyz - Movie (2018) 1080p WEB-DL" -> "Movie (2018)" */
    fun clean(raw: String): String {
        var n = raw.replace(SITE, "")
        if (!n.contains(' ')) n = n.replace('.', ' ').replace('_', ' ')
        // quality / codec tokens nunchi mundu varaku matrame title
        val cut = Regex("\\s(2160p|1440p|1080p|720p|576p|480p|4K|WEB|HDRip|BluRay|BRRip|DVDRip|HDTV|x264|x265|HEVC)\\b",
            RegexOption.IGNORE_CASE).find(n)
        if (cut != null && cut.range.first > 3) n = n.substring(0, cut.range.first)
        n = n.trim(' ', '-', '_', '.', '[', '(').trim()
        return n.ifBlank { raw.trim() }
    }

    fun resolution(raw: String): String? = RES.find(raw)?.value?.lowercase()?.replace("4k", "4K")

    fun speedLevel(bytesPerSec: Long): Int = when {
        bytesPerSec <= 0 -> 0
        bytesPerSec < 100_000 -> 1
        bytesPerSec < 1_000_000 -> 2
        bytesPerSec < 5_000_000 -> 3
        else -> 4
    }

    fun eta(c: Context, remaining: Long, rate: Long): String {
        if (rate <= 0) return c.getString(R.string.tf_eta_unknown)
        val min = (remaining / rate / 60).toInt()
        return when {
            min < 1 -> c.getString(R.string.tf_eta_blink)
            min <= 10 -> c.getString(R.string.tf_eta_coffee, min)
            min <= 45 -> c.getString(R.string.tf_eta_episode, min)
            min <= 150 -> c.getString(R.string.tf_eta_movie, min)
            else -> c.getString(R.string.tf_eta_nap, (min + 59) / 60)
        }
    }
}

/** Download complete ayinappudu B&W confetti. */
class ConfettiView(c: Context) : View(c) {
    private class Bit(var x: Float, var y: Float, val vx: Float, val vy: Float, val w: Float, val h: Float,
                      var rot: Float, val vr: Float, val color: Int)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bits = ArrayList<Bit>()
    private var t = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2600
        interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }

    fun burst(onEnd: () -> Unit) {
        post {
            val d = resources.displayMetrics.density
            val colors = intArrayOf(0xFF4F46E5.toInt(), 0xFF8B86FF.toInt(), 0xFFC7C9F9.toInt())
            repeat(90) {
                bits += Bit(
                    x = width / 2f + Random.nextFloat() * 60 * d - 30 * d,
                    y = height * 0.35f,
                    vx = (Random.nextFloat() - 0.5f) * width * 1.3f,
                    vy = -(Random.nextFloat() * 0.9f + 0.3f) * height,
                    w = (4 + Random.nextFloat() * 5) * d,
                    h = (7 + Random.nextFloat() * 8) * d,
                    rot = Random.nextFloat() * 360,
                    vr = (Random.nextFloat() - 0.5f) * 900,
                    color = colors[it % colors.size],
                )
            }
            anim.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) = onEnd()
            })
            anim.start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val g = height * 1.6f
        bits.forEach { b ->
            val x = b.x + b.vx * t
            val y = b.y + b.vy * t + g * t * t
            paint.color = b.color
            paint.alpha = (255 * (1 - t * t)).toInt().coerceIn(0, 255)
            canvas.save()
            canvas.rotate(b.rot + b.vr * t, x, y)
            canvas.drawRect(x - b.w / 2, y - b.h / 2, x + b.w / 2, y + b.h / 2, paint)
            canvas.restore()
        }
    }
}
