package com.drishya.player

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.common.Player
import com.bumptech.glide.Glide

/** Portrait player (design): video on top, then title, quick buttons and Up next below it. */
internal class PortraitPanel(private val c: Context) {
    class Action(val icon: Int, val label: Int, val run: () -> Unit)

    val view = ScrollView(c).apply { setBackgroundColor(0xFF0E0D12.toInt()); isFillViewport = true }
    private val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private val title = TextView(c).apply {
        textSize = 20f; typeface = Fonts.heading(c); setTextColor(0xFFF6F1E7.toInt()); letterSpacing = -.02f
        maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
    }
    private val meta = TextView(c).apply { textSize = 13f; typeface = Fonts.body(c); setTextColor(0xFFABA5B5.toInt()) }
    private val actions = LinearLayout(c)
    private val nextHead = LinearLayout(c).apply { gravity = Gravity.BOTTOM }
    private val nextFrom = TextView(c).apply { textSize = 12f; typeface = Fonts.body(c); setTextColor(0xFFABA5B5.toInt()) }
    private val list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }

    private fun dp(n: Int) = Afterlight.dp(c, n)

    init {
        col.setPadding(dp(20), dp(16), dp(20), dp(24))
        col.addView(title)
        col.addView(meta, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        col.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        nextHead.addView(TextView(c).apply {
            setText(R.string.pp_up_next); textSize = 17f; typeface = Fonts.heading(c); setTextColor(0xFFF6F1E7.toInt())
        }, LinearLayout.LayoutParams(0, -2, 1f))
        nextHead.addView(nextFrom)
        col.addView(nextHead, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24) })
        col.addView(list, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        view.addView(col)
    }

    fun setActions(items: List<Action>) {
        actions.removeAllViews()
        val accent = UiColors.accent(c)
        items.forEach { a ->
            val box = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                isFocusable = true; setOnClickListener { a.run() }
            }
            box.addView(ImageView(c).apply {
                setImageResource(a.icon); imageTintList = ColorStateList.valueOf(0xFFF6F1E7.toInt())
                setPadding(dp(13), dp(13), dp(13), dp(13))
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF1A1820.toInt()); setStroke(dp(1), 0xFF34303D.toInt()) }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            box.addView(TextView(c).apply {
                setText(a.label); textSize = 12f; typeface = Fonts.body(c, 600); setTextColor(0xFFABA5B5.toInt()); gravity = Gravity.CENTER
                maxLines = 1
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) })
            actions.addView(box, LinearLayout.LayoutParams(0, -2, 1f))
        }
        if (accent == 0) Unit
    }

    fun bind(titleText: CharSequence?, metaText: CharSequence?, p: Player?, folder: String?) {
        title.text = titleText
        meta.text = metaText
        meta.visibility = if (metaText.isNullOrBlank()) View.GONE else View.VISIBLE
        nextFrom.text = folder?.let { c.getString(R.string.pp_from, it) } ?: ""
        list.removeAllViews()
        val player = p ?: return
        val now = player.currentMediaItemIndex
        val upcoming = (now + 1 until player.mediaItemCount).take(8)
        nextHead.visibility = if (upcoming.isEmpty()) View.GONE else View.VISIBLE
        upcoming.forEach { i ->
            val item = player.getMediaItemAt(i)
            val row = LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, dp(8))
                isFocusable = true; setOnClickListener { player.seekTo(i, 0L); player.playAgain() }
            }
            val thumb = FrameLayout(c).apply { background = Afterlight.shape(c, 0xFF2A3040.toInt(), 10); clipToOutline = true }
            val img = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            thumb.addView(img, FrameLayout.LayoutParams(-1, -1))
            item.localConfiguration?.uri?.let { u -> runCatching { Glide.with(img).load(u).centerCrop().into(img) } }
            row.addView(thumb, LinearLayout.LayoutParams(dp(120), dp(68)))
            val words = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            val name = item.mediaMetadata.title?.toString().orEmpty()
            words.addView(TextView(c).apply {
                text = name.substringBeforeLast('.').ifBlank { name }; textSize = 14f; typeface = Fonts.body(c, 600)
                setTextColor(0xFFF6F1E7.toInt()); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            item.mediaMetadata.subtitle?.let { s ->
                words.addView(TextView(c).apply { text = s; textSize = 12f; typeface = Fonts.body(c); setTextColor(0xFFABA5B5.toInt()) },
                    LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
            }
            row.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
            list.addView(row)
        }
    }
}
