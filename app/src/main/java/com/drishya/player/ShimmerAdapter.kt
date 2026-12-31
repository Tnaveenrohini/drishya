package com.drishya.player

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView

/** While videos load (design: Idea 3): grey cards with a light sweeping across them. */
internal class ShimmerAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun getItemCount() = 1
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        object : RecyclerView.ViewHolder(Skeleton(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(-1, (parent.context.resources.displayMetrics.density * 700).toInt())
        }) {}
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {}

    private class Skeleton(c: Context) : View(c) {
        private val d = c.resources.displayMetrics.density
        private val base = ColorUtils.blendARGB(UiColors.surface(c), UiColors.text(c), 0.04f)
        private val shine = ColorUtils.blendARGB(UiColors.surface(c), UiColors.text(c), 0.12f)
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val m = Matrix()
        private var phase = 0f
        private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1400L; repeatCount = ValueAnimator.INFINITE
            addUpdateListener { phase = it.animatedValue as Float; invalidate() }
        }

        override fun onAttachedToWindow() { super.onAttachedToWindow(); if (ValueAnimator.areAnimatorsEnabled()) anim.start() }
        override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

        private fun box(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float) =
            canvas.drawRoundRect(RectF(l * d, t * d, r, b * d), rad * d, rad * d, p)

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val g = LinearGradient(0f, 0f, w * .6f, 0f, intArrayOf(base, shine, base), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
            m.setTranslate(-w * .6f + phase * w * 1.6f, 0f); g.setLocalMatrix(m)
            p.shader = g
            val right = w - 16 * d
            box(canvas, 16f, 10f, right, 210f, 22f)                 // continue card
            box(canvas, 20f, 236f, 20 * d + 150 * d, 254f, 9f)      // heading
            var top = 272f
            repeat(5) { i ->
                box(canvas, 20f, top, 140 * d, top + 68, 12f)
                val wide = floatArrayOf(.86f, .7f, .92f, .64f, .8f)[i]
                canvas.drawRoundRect(RectF(152 * d, (top + 8) * d, 152 * d + (w - 172 * d) * wide, (top + 22) * d), 7 * d, 7 * d, p)
                canvas.drawRoundRect(RectF(152 * d, (top + 32) * d, 152 * d + (w - 172 * d) * (wide - .3f), (top + 43) * d), 6 * d, 6 * d, p)
                top += 84f
            }
        }
    }
}
