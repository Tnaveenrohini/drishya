package com.drishya.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide

/** Kids mode (design): a short note, then big rounded tiles two to a row with a white play button. */
internal class KidsGridAdapter(
    private val note: String,
    private val videos: List<Video>,
    private val open: (Int) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val skies = intArrayOf(0xFF2D4A7A.toInt(), 0xFF7A3D5C.toInt(), 0xFF2E6B5E.toInt(), 0xFF3B2D6B.toInt(), 0xFF6B4A2D.toInt(), 0xFF2D5E7A.toInt())
    private val suns = intArrayOf(0xFFFFD27A.toInt(), 0xFFFFE08A.toInt(), 0xFFFFC173.toInt(), 0xFFF6F1E7.toInt(), 0xFFFFD27A.toInt(), 0xFFFFE08A.toInt())
    private val hills = intArrayOf(0xFF3FB950.toInt(), 0xFFF7913D.toInt(), 0xFF8EAAF7.toInt(), 0xFF5D86F2.toInt(), 0xFFF5B83D.toInt(), 0xFF3FB950.toInt())
    private val sunX = floatArrayOf(.75f, .25f, .56f, .81f, .3f, .7f)

    override fun getItemCount() = 1 + (videos.size + 1) / 2
    override fun getItemViewType(position: Int) = if (position == 0) 0 else 1

    private fun dp(c: Context, n: Int) = Afterlight.dp(c, n)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val c = parent.context
        val v: View = if (viewType == 0) TextView(c).apply {
            textSize = 14f; typeface = Fonts.body(c); setTextColor(UiColors.muted(c))
            setPadding(dp(c, 20), 0, dp(c, 20), dp(c, 4))
        } else LinearLayout(c).apply { setPadding(dp(c, 16), dp(c, 14), dp(c, 16), 0) }
        v.layoutParams = RecyclerView.LayoutParams(-1, -2)
        return object : RecyclerView.ViewHolder(v) {}
    }

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        if (position == 0) { (h.itemView as TextView).text = note; return }
        val row = h.itemView as LinearLayout
        row.removeAllViews()
        val c = row.context
        for (k in 0..1) {
            val i = (position - 1) * 2 + k
            if (i >= videos.size) { row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f).apply { if (k == 1) marginStart = dp(c, 12) }); continue }
            row.addView(tile(c, i), LinearLayout.LayoutParams(0, -2, 1f).apply { if (k == 1) marginStart = dp(c, 12) })
        }
        if (position == itemCount - 1) row.setPadding(row.paddingLeft, row.paddingTop, row.paddingRight, dp(c, 24))
    }

    private fun tile(c: Context, i: Int): View {
        val v = videos[i]
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            setOnClickListener { open(i) }
        }
        val pic = Ratio(c).apply {
            background = Afterlight.shape(c, skies[i % skies.size], 20)
            clipToOutline = true
        }
        pic.addView(Scene(c, suns[i % 6], hills[i % 6], sunX[i % 6]), FrameLayout.LayoutParams(-1, -1))
        val img = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        pic.addView(img, FrameLayout.LayoutParams(-1, -1))
        runCatching { Glide.with(img).load(v.uri).centerCrop().into(img) }
        pic.addView(ImageView(c).apply {
            setImageResource(R.drawable.ic_play)
            imageTintList = android.content.res.ColorStateList.valueOf(0xFF1A1306.toInt())
            setPadding(dp(c, 11), dp(c, 11), dp(c, 11), dp(c, 11))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xEBFFFFFF.toInt()) }
        }, FrameLayout.LayoutParams(dp(c, 40), dp(c, 40), Gravity.CENTER))
        if (v.durationMs > 0) pic.addView(TextView(c).apply {
            text = formatTime(v.durationMs); textSize = 11f; typeface = Fonts.body(c, 600); setTextColor(0xFFF6F1E7.toInt())
            setPadding(dp(c, 6), dp(c, 1), dp(c, 6), dp(c, 1))
            background = Afterlight.shape(c, 0xBF0E0D12.toInt(), 6)
        }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(c, 8), dp(c, 8)) })
        box.addView(pic, LinearLayout.LayoutParams(-1, -2))
        box.addView(TextView(c).apply {
            text = v.title; textSize = 15f; typeface = Fonts.body(c, 700); setTextColor(UiColors.text(c))
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 8) })
        return box
    }

    /** A 16:10 frame. */
    private class Ratio(c: Context) : FrameLayout(c) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(w * 10 / 16, MeasureSpec.EXACTLY))
        }
    }

    /** Sun and a rolling hill, the design's picture behind each tile. */
    private class Scene(c: Context, sun: Int, hill: Int, private val sx: Float) : View(c) {
        private val s = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = sun }
        private val h = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hill }
        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat(); val ht = height.toFloat()
            canvas.drawCircle(w * sx, ht * .34f, ht * .16f, s)
            canvas.drawPath(Path().apply {
                moveTo(0f, ht * .78f)
                quadTo(w * .25f, ht * .52f, w * .5f, ht * .7f)
                quadTo(w * .75f, ht * .88f, w, ht * .62f)
                lineTo(w, ht); lineTo(0f, ht); close()
            }, h)
        }
    }
}
