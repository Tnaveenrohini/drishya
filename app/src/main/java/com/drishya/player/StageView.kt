package com.drishya.player

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator

/** The opening page's backdrop: a dark stage with a soft light from above. [light] 0..1 turns the light on. */
internal class StageView @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a) {
    var light = 1f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    private val floor = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val pool = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val soft = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val edge = Path()
    private var beam: Bitmap? = null

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w == 0 || h == 0) return
        val cx = w / 2f
        val dip = resources.displayMetrics.density
        val top = h * FLOOR
        val curve = minOf(h * .036f, w * .08f)
        edge.reset(); edge.moveTo(0f, top + curve)
        edge.quadTo(cx, top - curve, w.toFloat(), top + curve)
        edge.lineTo(w.toFloat(), h.toFloat()); edge.lineTo(0f, h.toFloat()); edge.close()
        floor.shader = LinearGradient(0f, top, 0f, top + (h - top) * .62f, 0xFF1D1E28.toInt(), BASE, Shader.TileMode.CLAMP)
        pool.shader = RadialGradient(0f, 0f, 190 * dip, 0x6B7E86AE, 0x007E86AE, Shader.TileMode.CLAMP)
        shadow.shader = RadialGradient(0f, 0f, 84 * dip, 0xD9000000.toInt(), 0, Shader.TileMode.CLAMP)
        // The beam's blur is drawn once, small, and stretched: cheap, and the same on every Android version.
        val k = 6f
        val u = minOf(w.toFloat(), 480 * dip) / 390f
        beam = Bitmap.createBitmap((w / k).toInt().coerceAtLeast(1), (h / k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { b ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
            p.shader = LinearGradient(0f, 0f, 0f, top, 0x578C93B8, 0x088C93B8, Shader.TileMode.CLAMP)
            p.maskFilter = BlurMaskFilter(40 * u, BlurMaskFilter.Blur.NORMAL)
            Canvas(b).apply {
                scale(1 / k, 1 / k)
                drawPath(Path().apply {
                    moveTo(cx - 75 * u, -90 * u); lineTo(cx + 75 * u, -90 * u)
                    lineTo(cx + 150 * u, top + 20 * dip); lineTo(cx - 150 * u, top + 20 * dip); close()
                }, p)
            }
        }
    }

    override fun onDraw(c: Canvas) {
        val dip = resources.displayMetrics.density
        c.drawColor(BASE)
        soft.alpha = (255 * light).toInt()
        beam?.let { c.drawBitmap(it, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), soft) }
        floor.alpha = (255 * (.25f + .75f * light)).toInt()
        c.drawPath(edge, floor)
        val top = height * FLOOR
        pool.alpha = (255 * light).toInt(); shadow.alpha = pool.alpha
        c.save(); c.clipPath(edge)
        c.translate(width / 2f, top + 37 * dip); c.scale(1f, .326f); c.drawCircle(0f, 0f, 190 * dip, pool)
        c.restore()
        c.save(); c.translate(width / 2f, top + 19 * dip); c.scale(1f, .155f); c.drawCircle(0f, 0f, 84 * dip, shadow); c.restore()
    }

    companion object {
        /** Where the logo stands, as a share of the height; the layout splits at the same place. */
        const val FLOOR = .485f
        const val BASE = 0xFF0B0B0E.toInt()
    }
}

/** A small loading ring in the app colour. It turns only while it is on screen. */
internal class StageRing @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val box = RectF()
    private var turn = 0f
    private var spin: ValueAnimator? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!ValueAnimator.areAnimatorsEnabled()) return
        spin = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 900L; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { turn = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() { spin?.cancel(); spin = null; super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val s = resources.displayMetrics.density * 4.5f
        p.strokeWidth = s
        box.set(s / 2, s / 2, width - s / 2, height - s / 2)
        p.color = 0xFF2C2932.toInt(); c.drawOval(box, p)
        p.color = AccentColour.current.swatch; c.drawArc(box, turn - 170f, 150f, false, p)
    }
}
