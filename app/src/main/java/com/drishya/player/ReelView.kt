package com.drishya.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The song as a film reel (or its album art), turning inside a ring that fills as it plays. Drag the ring to seek. */
class ReelView @JvmOverloads constructor(c: Context, attrs: AttributeSet? = null) : View(c, attrs) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val pic = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val holes = intArrayOf(Neo.pink(c), Neo.yellow(c), Neo.green(c), Neo.cyan(c), Neo.orange(c))
    private var turn = 0f
    private var last = 0L

    var part = 0f
        set(v) { val n = v.coerceIn(0f, 1f); if (n != field) { field = n; invalidate() } }
    var spinning = false
        set(v) { if (v != field) { field = v; last = 0L; invalidate() } }
    var art: Bitmap? = null
        set(v) {
            field = v
            pic.shader = v?.let { b ->
                val k = 244f / minOf(b.width, b.height)
                BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(Matrix().apply { setScale(k, k); postTranslate(165 - b.width * k / 2, 165 - b.height * k / 2) })
                }
            }
            invalidate()
        }
    var dragging = false
        private set
    /** Second value is true when the finger lifts. */
    var onSeek: ((Float, Boolean) -> Unit)? = null
    /** Everything that is not on the ring. */
    var onOther: ((MotionEvent) -> Boolean)? = null

    private fun scale() = minOf(width, height) / 330f

    override fun onDraw(canvas: Canvas) {
        val k = scale()
        if (k <= 0f) return
        canvas.save()
        canvas.translate((width - 330 * k) / 2, (height - 330 * k) / 2)
        canvas.scale(k, k)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 4f
        p.color = UiColors.line(context)
        canvas.drawCircle(165f, 165f, 150f, p)
        val violet = Neo.violet(context)
        p.color = violet
        if (part > 0f) canvas.drawArc(15f, 15f, 315f, 315f, -90f, 360 * part, false, p)

        if (spinning) {
            val now = System.nanoTime() / 1_000_000
            if (last > 0) turn = (turn + (now - last).coerceAtMost(64L) * 360f / 16_000f) % 360f
            last = now
        }
        canvas.save()
        canvas.rotate(turn, 165f, 165f)
        if (art != null) {
            canvas.drawCircle(165f, 165f, 122f, pic)
            ring(canvas, 165f, 165f, 122f, violet, 0)
        } else {
            ring(canvas, 165f, 165f, 122f, violet, UiColors.surface(context))
            holes.forEachIndexed { i, color ->
                val a = (-90 + 72 * i) * PI / 180
                ring(canvas, 165 + 68 * cos(a).toFloat(), 165 + 68 * sin(a).toFloat(), 25f, color, UiColors.background(context))
            }
        }
        ring(canvas, 165f, 165f, 17f, violet, UiColors.background(context))
        canvas.restore()

        val a = (-90 + 360 * part) * PI / 180
        PopcornPiece.draw(canvas, 165 + 150 * cos(a).toFloat(), 165 + 150 * sin(a).toFloat(), if (dragging) 1.8f else 1.4f, Neo.yellow(context), UiColors.background(context), p)
        canvas.restore()
        if (spinning) postInvalidateOnAnimation()
    }

    private fun ring(c: Canvas, x: Float, y: Float, r: Float, line: Int, fill: Int) {
        if (fill != 0) { p.style = Paint.Style.FILL; p.color = fill; c.drawCircle(x, y, r, p) }
        p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f; p.color = line
        c.drawCircle(x, y, r, p)
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val dx = e.x - width / 2f
        val dy = e.y - height / 2f
        val seek = onSeek
        if (e.actionMasked == MotionEvent.ACTION_DOWN && seek != null) dragging = hypot(dx, dy) / scale() in 128f..176f
        if (!dragging || seek == null) return onOther?.invoke(e) ?: super.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                var at = ((atan2(dy, dx) * 180 / PI + 90 + 360) % 360 / 360).toFloat()
                // Passing the top must not jump from the end of the song to its start.
                if (e.actionMasked == MotionEvent.ACTION_MOVE) { if (part > .8f && at < .3f) at = 1f else if (part < .2f && at > .7f) at = 0f }
                part = at
                seek(at, false)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragging = false; seek(part, true); invalidate() }
        }
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(info); SeekAccess.describe(info, part) }
    override fun performAccessibilityAction(action: Int, args: Bundle?): Boolean =
        SeekAccess.act(action, part) { part = it; onSeek?.invoke(it, true) } || super.performAccessibilityAction(action, args)
}

/** Makes a drawn progress line work like a slider for screen readers. */
internal object SeekAccess {
    fun describe(info: AccessibilityNodeInfo, part: Float) {
        info.className = "android.widget.SeekBar"
        @Suppress("DEPRECATION")
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT, 0f, 100f, part * 100)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    fun act(action: Int, part: Float, seek: (Float) -> Unit): Boolean {
        val by = when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> .05f
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> -.05f
            else -> return false
        }
        seek((part + by).coerceIn(0f, 1f))
        return true
    }
}
