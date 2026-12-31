package com.drishya.player

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import kotlin.math.roundToInt
import kotlin.random.Random

/** How the Torrents page looks. Everyone starts with the popcorn tub and can pick another. */
internal enum class TorrentLook(val id: String, val label: Int, val icon: Int, val color: Int) {
    POPCORN("popcorn", R.string.tl_popcorn, R.drawable.look_popcorn, R.color.neon_yellow),
    RING("ring", R.string.tl_ring, R.drawable.look_ring, R.color.neon_cyan),
    GRAPH("graph", R.string.tl_graph, R.drawable.look_graph, R.color.neon_green),
    TICKET("ticket", R.string.tl_ticket, R.drawable.look_ticket, R.color.neon_pink),
    RACE("race", R.string.tl_race, R.drawable.look_race, R.color.neon_orange);

    fun accent(c: Context) = ContextCompat.getColor(c, color)

    companion object {
        const val PREF = "torrent_look"

        fun current(c: Context): TorrentLook {
            val id = c.getSharedPreferences(Prefs.SETTINGS, Context.MODE_PRIVATE).getString(PREF, null)
            return entries.firstOrNull { it.id == id } ?: POPCORN
        }

        fun choose(a: Activity, onPicked: () -> Unit) = Afterlight.choose(
            a, a.getString(R.string.tl_title), entries.map { Afterlight.Option(a.getString(it.label), icon = it.icon) }, current(a).ordinal,
        ) { i ->
            a.getSharedPreferences(Prefs.SETTINGS, Context.MODE_PRIVATE).edit().putString(PREF, entries[i].id).apply()
            onPicked()
        }
    }
}

/** One drawing of a download's progress. It moves only while [moving] and when the phone's animations are on. */
internal class TorrentArt(c: Context, private val kind: Kind, var color: Int) : View(c) {
    /** [w] x [h] is the box each picture is drawn in; 0 means it takes the size it is given, in dp. */
    enum class Kind(val w: Float, val h: Float) {
        RING(196f, 196f), RING_SMALL(46f, 46f), TUB(200f, 230f), TUB_SMALL(200f, 230f), RACE(350f, 180f),
        LANE(0f, 12f), LINE(0f, 5f), BARCODE(0f, 0f), GRAPH(0f, 0f)
    }

    enum class State { RUNNING, PAUSED, DONE }

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val rect = RectF()
    private val path = Path()
    private val track = UiColors.line(c)
    private val muted = UiColors.muted(c)
    private val ground = UiColors.background(c)
    private val yellow = ContextCompat.getColor(c, R.color.neon_yellow)
    private val orange = ContextCompat.getColor(c, R.color.neon_orange)
    private val pink = ContextCompat.getColor(c, R.color.neon_pink)
    private val green = ContextCompat.getColor(c, R.color.neon_green)
    private val violet = ContextCompat.getColor(c, R.color.neon_violet)
    private var t = 0f
    private var last = 0L

    private var pct = 0
    private var state = State.RUNNING
    private var moving = false
    private var samples = LongArray(0)

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun bind(pct: Int, state: State, moving: Boolean = false, color: Int = this.color) {
        if (pct == this.pct && state == this.state && moving == this.moving && color == this.color) return
        if (moving != this.moving) last = 0L
        this.pct = pct; this.state = state; this.moving = moving; this.color = color
        invalidate()
    }

    fun graph(values: LongArray, moving: Boolean) {
        samples = values
        this.moving = moving
        invalidate()
    }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        if (kind.w > 0f && MeasureSpec.getMode(hs) != MeasureSpec.EXACTLY) setMeasuredDimension(w, (w * kind.h / kind.w).roundToInt())
        else setMeasuredDimension(w, if (MeasureSpec.getMode(hs) == MeasureSpec.EXACTLY) MeasureSpec.getSize(hs) else (kind.h * d).roundToInt())
    }

    override fun onDraw(canvas: Canvas) {
        val move = moving && ValueAnimator.areAnimatorsEnabled()
        if (move) {
            val now = SystemClock.uptimeMillis()
            if (last != 0L) t += (now - last).coerceAtMost(50L) / 1000f
            last = now
        }
        val k = if (kind.w > 0f) minOf(width / kind.w, height / kind.h) else d
        if (k <= 0f) return
        canvas.save()
        if (kind.w > 0f) canvas.translate((width - kind.w * k) / 2f, (height - kind.h * k) / 2f)
        canvas.scale(k, k)
        val w = width / k
        val h = height / k
        when (kind) {
            Kind.RING -> ring(canvas)
            Kind.RING_SMALL -> smallRing(canvas)
            Kind.TUB -> tub(canvas, 3f, move)
            Kind.TUB_SMALL -> tub(canvas, 8f, false)
            Kind.RACE -> race(canvas, move)
            Kind.LANE -> lane(canvas, w, h)
            Kind.LINE -> bar(canvas, 0f, w, h / 2, h)
            Kind.BARCODE -> barcode(canvas, w, h)
            Kind.GRAPH -> graph(canvas, w, h, move)
        }
        canvas.restore()
        if (move) postInvalidateOnAnimation()
    }

    private fun stroke(ink: Int, width: Float) = p.apply { style = Paint.Style.STROKE; this.color = ink; strokeWidth = width; pathEffect = null }
    private fun fill(ink: Int) = p.apply { style = Paint.Style.FILL; this.color = ink; pathEffect = null }
    private fun soft(color: Int, a: Float) = ColorUtils.setAlphaComponent(color, (a * 255).toInt())

    // ---- neon ring

    private fun ring(c: Canvas) {
        c.drawCircle(98f, 98f, 88f, stroke(track, 5f))
        rect.set(10f, 10f, 186f, 186f)
        if (pct > 0) {
            c.drawArc(rect, -90f, 3.6f * pct, false, stroke(soft(color, .16f), 18f))
            c.drawArc(rect, -90f, 3.6f * pct, false, stroke(color, 5f))
        }
        c.save()
        c.rotate(t * 40f % 360f, 98f, 98f)
        c.drawCircle(98f, 25f, 4f, fill(pink))
        c.drawCircle(171f, 98f, 4f, fill(yellow))
        c.drawCircle(98f, 171f, 4f, fill(green))
        c.drawCircle(25f, 98f, 4f, fill(violet))
        c.restore()
    }

    private fun smallRing(c: Canvas) {
        c.drawCircle(23f, 23f, 20f, stroke(track, 3f))
        rect.set(3f, 3f, 43f, 43f)
        if (pct > 0) c.drawArc(rect, -90f, 3.6f * pct, false, stroke(color, 3f))
        path.rewind()
        when (state) {
            State.DONE -> path.apply { moveTo(16f, 23.5f); lineTo(21f, 28.5f); lineTo(30.5f, 18f) }
            State.PAUSED -> path.apply { moveTo(20f, 17.5f); lineTo(20f, 28.5f); moveTo(26f, 17.5f); lineTo(26f, 28.5f) }
            State.RUNNING -> path.apply { moveTo(23f, 16f); lineTo(23f, 29f); moveTo(17.5f, 24f); lineTo(23f, 29.5f); lineTo(28.5f, 24f) }
        }
        c.drawPath(path, stroke(color, 1.8f))
    }

    // ---- popcorn tub: the rim is at y 66, the floor at y 220

    private fun kernel(c: Canvas, x: Float, y: Float, turn: Float, color: Int, alpha: Float = 1f) {
        c.save()
        c.translate(x, y); c.rotate(turn); c.scale(1.05f, 1.05f)
        if (alpha == 1f) c.drawPath(KERNEL, fill(ground))
        c.drawPath(KERNEL, stroke(soft(color, alpha), 1.8f))
        c.drawPath(CREASE, stroke(soft(color, alpha), 1.4f))
        c.restore()
    }

    private fun tub(c: Canvas, line: Float, move: Boolean) {
        val level = 220f - 154f * pct / 100f
        for (k in PILE) if (k[1] > level || (pct > 0 && k[1] > 205f)) kernel(c, k[0], k[1], k[2], if (k[3] > 0f) orange else yellow)
        if (move) for (i in 0..2) {
            val f = (t / 1.5f + i / 3f) % 1f
            val drop = if (f < .85f) -34f + 50f * (f / .85f) * (f / .85f) else 16f + 2f * (f - .85f) / .15f
            val a = if (f < .25f) f / .25f else if (f < .85f) 1f else 1f - (f - .85f) / .15f
            kernel(c, FLY_X[i], maxOf(level - 26f - i * 16f, 28f) + drop, 40f * i + f * 120f, yellow, a.coerceIn(0f, .99f))
        }
        c.drawPath(TUB, stroke(pink, line))
        c.drawLine(16f, 66f, 184f, 66f, stroke(pink, line + 2f))
    }

    // ---- race track

    private fun race(c: Canvas, move: Boolean) {
        c.drawPath(ROAD, stroke(track, 24f))
        c.drawPath(ROAD, stroke(ground, 19f))
        c.drawPath(ROAD, stroke(soft(muted, .5f), 1.5f).apply { pathEffect = DASH })
        val at = LENGTH * pct / 100f
        path.rewind()
        if (at > 0f) {
            PathMeasure(ROAD, false).getSegment(0f, at, path, true)
            c.drawPath(path, stroke(soft(color, .2f), 16f))
            c.drawPath(path, stroke(color, 4f))
        }
        val spot = FloatArray(2)
        val road = PathMeasure(ROAD, false)
        for (q in 1..3) {
            road.getPosTan(LENGTH * q / 4f, spot, null)
            c.drawCircle(spot[0], spot[1], 4f, fill(ground))
            c.drawCircle(spot[0], spot[1], 4f, stroke(if (pct >= q * 25) color else muted, 2f))
        }
        c.drawPath(FLAG, stroke(green, 2.5f))
        road.getPosTan(at, spot, null)
        c.translate(spot[0].coerceIn(23f, 327f), spot[1])
        c.drawCircle(0f, 0f, 21f, fill(ground))
        c.drawCircle(0f, 0f, 21f, stroke(color, 2f))
        val step = if (move) kotlin.math.sin(t * 15f) else 0f
        c.translate(0f, step * 2f); c.rotate(step * 3.5f)
        // The middle straight runs right to left.
        if (pct in 36..64) c.scale(-1f, 1f)
        c.drawPath(RUNNER, stroke(color, 2.2f))
    }

    private fun bar(c: Canvas, x: Float, w: Float, y: Float, thick: Float) {
        c.drawLine(x + thick / 2, y, x + w - thick / 2, y, stroke(track, thick))
        if (pct > 0) c.drawLine(x + thick / 2, y, x + thick / 2 + (w - thick) * pct / 100f, y, stroke(color, thick))
    }

    private fun lane(c: Canvas, w: Float, h: Float) {
        rect.set(.75f, .75f, w - .75f, h - .75f)
        c.drawRoundRect(rect, h / 2, h / 2, stroke(track, 1.5f))
        if (pct > 0) c.drawLine(6f, h / 2, 6f + (w - 12f) * pct / 100f, h / 2, stroke(color, 4f))
    }

    // ---- ticket barcode

    private fun barcode(c: Canvas, w: Float, h: Float) {
        val r = Random(11)
        var x = 0f
        while (x < w - 5f) {
            val b = BARS[r.nextInt(4)]
            c.drawRect(x, 0f, x + b, h, fill(if (x < w * pct / 100f) color else track))
            x += b + 2 + r.nextInt(3)
        }
    }

    // ---- speed graph

    private fun graph(c: Canvas, w: Float, h: Float, move: Boolean) {
        for (i in 0..2) c.drawLine(0f, 14f + i * (h - 20f) / 2, w, 14f + i * (h - 20f) / 2, stroke(track, 1f).apply { pathEffect = DOTS })
        if (samples.size < 2) return
        val top = samples.max().coerceAtLeast(50_000L).toFloat()
        val end = w - 14f
        fun x(i: Int) = end * i / (samples.size - 1)
        fun y(i: Int) = h - 8f - (h - 22f) * samples[i] / top
        path.rewind()
        path.moveTo(x(0), y(0))
        for (i in 1 until samples.size) {
            val mid = (x(i - 1) + x(i)) / 2
            path.cubicTo(mid, y(i - 1), mid, y(i), x(i), y(i))
        }
        val shade = if (moving) color else muted
        c.drawPath(path, stroke(soft(shade, .15f), 10f))
        c.drawPath(path, stroke(shade, 2.5f))
        val ly = y(samples.size - 1)
        if (move) (t / 1.4f % 1f).let { c.drawCircle(end, ly, 5f + 9f * it, fill(soft(shade, .3f * (1f - it)))) }
        c.drawCircle(end, ly, 5f, fill(shade))
    }

    private companion object {
        val KERNEL: Path = PathParser.createPathFromPathData("M-7 3a5 5 0 0 1 -1 -9a5.5 5.5 0 0 1 10 -1.5a5 5 0 0 1 6 6.5a4.6 4.6 0 0 1 -5 6.5a5.5 5.5 0 0 1 -10 -2.5z")!!
        val CREASE: Path = PathParser.createPathFromPathData("M-2 -1.5q2 .5 2.5 2.5")!!
        val TUB: Path = PathParser.createPathFromPathData("M22 66L42 220Q43 226 50 226H150Q157 226 158 220L178 66")!!
        val ROAD: Path = PathParser.createPathFromPathData("M16 30H304A30 30 0 0 1 304 90H46A30 30 0 0 0 46 150H334")!!
        val FLAG: Path = PathParser.createPathFromPathData("M328 150V108M328 109h20l-5 8l5 8h-20")!!
        val RUNNER: Path = PathParser.createPathFromPathData("M6 -10a2.5 2.5 0 1 1 -5 0a2.5 2.5 0 1 1 5 0M1.5 -5.5L-1.5 1.5l5 3.5l-1 6M-1.5 1.5l-2.5 5h-5M1.5 -5.5l-6 1l-2.500 4M1.500 -5.500l3.500 4l4 -.5")!!
        val LENGTH = PathMeasure(ROAD, false).length
        val DASH = android.graphics.DashPathEffect(floatArrayOf(6f, 9f), 0f)
        val DOTS = android.graphics.DashPathEffect(floatArrayOf(2f, 7f), 0f)
        val BARS = intArrayOf(2, 3, 3, 5)
        val FLY_X = floatArrayOf(78f, 122f, 100f)

        /** Every popcorn piece of a full tub, floor first: x, y, turn, 1 = orange. */
        val PILE: List<FloatArray> = Random(7).let { r ->
            val out = ArrayList<FloatArray>()
            var y = 210f
            while (y > 66f) {
                val f = (220f - y) / 154f
                val left = 42f - 20f * f + 13f
                val right = 158f + 20f * f - 11f
                val n = ((right - left) / 17f).toInt()
                for (i in 0..n) out += floatArrayOf(left + (right - left) * i / n + r.nextFloat() * 4 - 2, y + r.nextFloat() * 4 - 2,
                    r.nextFloat() * 340f, if (r.nextFloat() < .2f) 1f else 0f)
                y -= 14f
            }
            out
        }
    }
}

/** A cinema ticket: rounded card, two bites and a dotted tear line [stub] px from the right. */
internal class TicketShape(c: Context, private val stub: Int, ink: Int) : Drawable() {
    private val d = c.resources.displayMetrics.density
    private val path = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = UiColors.surface(c) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.8f * d; strokeCap = Paint.Cap.ROUND; this.color = ink }
    private val tear = Paint(line).apply { pathEffect = android.graphics.DashPathEffect(floatArrayOf(2 * d, 7 * d), 0f) }

    var color: Int
        get() = line.color
        set(v) { if (line.color != v) { line.color = v; tear.color = v; invalidateSelf() } }

    override fun draw(canvas: Canvas) {
        val i = d
        val l = bounds.left + i
        val t = bounds.top + i
        val r = bounds.right - i
        val b = bounds.bottom - i
        val q = bounds.right - stub.toFloat()
        val n = 9 * d
        val k = 34 * d
        path.rewind()
        path.moveTo(l + k / 2, t)
        path.lineTo(q - n, t); path.arcTo(q - n, t - n, q + n, t + n, 180f, -180f, false)
        path.lineTo(r - k / 2, t); path.arcTo(r - k, t, r, t + k, -90f, 90f, false)
        path.lineTo(r, b - k / 2); path.arcTo(r - k, b - k, r, b, 0f, 90f, false)
        path.lineTo(q + n, b); path.arcTo(q - n, b - n, q + n, b + n, 0f, -180f, false)
        path.lineTo(l + k / 2, b); path.arcTo(l, b - k, l + k, b, 90f, 90f, false)
        path.lineTo(l, t + k / 2); path.arcTo(l, t, l + k, t + k, 180f, 90f, false)
        path.close()
        canvas.drawPath(path, fill)
        canvas.drawPath(path, line)
        canvas.drawLine(q, t + 17 * d, q, b - 15 * d, tear)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
