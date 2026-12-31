package com.drishya.player

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.bumptech.glide.Glide
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/** Video options (design "Video options (menu)"): picture and name, three round quick actions, then the list. */
object VideoSheet {
    class Quick(val icon: Int, val label: String, val on: Boolean = false, val run: () -> Unit)
    class Row(val icon: Int, val label: String, val detail: String = "", val danger: Boolean = false, val run: () -> Unit)

    fun show(a: Activity, v: Video, meta: String, quick: List<Quick>, rows: List<Row>) {
        if (a.isFinishing || a.isDestroyed) return
        val dp = { n: Int -> Afterlight.dp(a, n) }
        val accent = UiColors.accent(a)
        val on = if (ColorUtils.calculateContrast(0xFF1A1306.toInt(), accent) >= ColorUtils.calculateContrast(Color.WHITE, accent)) 0xFF1A1306.toInt() else Color.WHITE
        val ink = UiColors.text(a); val muted = UiColors.muted(a); val line = UiColors.line(a)
        val danger = 0xFFFF8A80.toInt()
        val sheet = BottomSheetDialog(a)
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(22))
            background = GradientDrawable().apply {
                setColor(UiColors.surface(a))
                cornerRadii = floatArrayOf(dp(28).toFloat(), dp(28).toFloat(), dp(28).toFloat(), dp(28).toFloat(), 0f, 0f, 0f, 0f)
                setStroke(dp(1), line)
            }
        }
        col.addView(View(a).apply { background = Afterlight.shape(a, line, 2) },
            LinearLayout.LayoutParams(dp(40), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(14) })

        // head: picture, name, file facts
        val head = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), 0, dp(6), 0) }
        val pic = FrameLayout(a).apply { background = Afterlight.shape(a, 0xFF2A2731.toInt(), 10); clipToOutline = true }
        val img = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        pic.addView(img, FrameLayout.LayoutParams(-1, -1))
        runCatching { Glide.with(img).load(v.uri).centerCrop().into(img) }
        if (v.durationMs > 0) pic.addView(TextView(a).apply {
            text = formatTime(v.durationMs); textSize = 10f; typeface = Fonts.body(a, 600); setTextColor(0xFFF6F1E7.toInt())
            setPadding(dp(4), dp(1), dp(4), dp(1)); background = Afterlight.shape(a, 0xC70E0D12.toInt(), 5)
        }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(4), dp(4)) })
        head.addView(pic, LinearLayout.LayoutParams(dp(96), dp(54)))
        val words = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        words.addView(TextView(a).apply {
            text = v.title; textSize = 17f; typeface = Fonts.heading(a); setTextColor(ink)
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        if (meta.isNotBlank()) words.addView(TextView(a).apply { text = meta; textSize = 12f; typeface = Fonts.body(a); setTextColor(muted) },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(3) })
        head.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
        col.addView(head)

        // three round quick actions
        val qrow = LinearLayout(a)
        quick.forEachIndexed { i, q ->
            val box = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(10), 0, dp(10))
                background = if (q.on) Afterlight.shape(a, ColorUtils.setAlphaComponent(accent, 0x24), 16) else null
                isFocusable = true
                setOnClickListener { sheet.dismiss(); q.run() }
            }
            box.addView(ImageView(a).apply {
                setImageResource(q.icon); imageTintList = ColorStateList.valueOf(if (q.on) on else ink)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (q.on) accent else UiColors.surface2(a)) }
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
            box.addView(TextView(a).apply {
                text = q.label; textSize = 12f; typeface = Fonts.body(a, 600); setTextColor(ink); gravity = Gravity.CENTER; maxLines = 1
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) })
            qrow.addView(box, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(8) })
        }
        col.addView(qrow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        col.addView(View(a).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(-1, dp(1)).apply { setMargins(dp(6), dp(14), dp(6), dp(8)) })

        // the list
        rows.forEach { r ->
            val ink2 = if (r.danger) danger else ink
            val row = LinearLayout(a).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(8)); minimumHeight = dp(60)
                background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, Afterlight.shape(a, Color.WHITE, 16))
                isFocusable = true
                setOnClickListener { sheet.dismiss(); r.run() }
            }
            row.addView(ImageView(a).apply {
                setImageResource(r.icon); imageTintList = ColorStateList.valueOf(ink2)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background = Afterlight.shape(a, if (r.danger) 0x24FF8A80 else UiColors.surface2(a), 12)
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
            val w = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            w.addView(TextView(a).apply { text = r.label; textSize = 15f; typeface = Fonts.body(a, 600); setTextColor(ink2) })
            if (r.detail.isNotBlank()) w.addView(TextView(a).apply { text = r.detail; textSize = 12f; typeface = Fonts.body(a); setTextColor(muted) },
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
            row.addView(w, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) })
            row.addView(ImageView(a).apply { setImageResource(R.drawable.ic_chev_right); imageTintList = ColorStateList.valueOf(0xFF6E6879.toInt()) },
                LinearLayout.LayoutParams(dp(18), dp(18)))
            col.addView(row, LinearLayout.LayoutParams(-1, -2))
        }

        sheet.setContentView(ScrollView(a).apply { addView(col) })
        sheet.window?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT)
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.behavior.skipCollapsed = true
        sheet.show()
    }
}
