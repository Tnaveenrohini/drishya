package com.drishya.player

import android.content.Context
import android.net.Uri
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.bumptech.glide.Glide

/** App style lo Info card: thumbnail (optional), title, label · value rows. */
object UiKit {
    /**
     * Android 15+ (target 35/36) lo app status bar / nav bar venaka draw avuthundi.
     * Root ki aa bars + keyboard antha padding ivvu, content dachukokunda.
     */
    fun fitSystemBars(root: View) {
        val l = root.paddingLeft
        val t = root.paddingTop
        val r = root.paddingRight
        val b = root.paddingBottom
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())
            v.setPadding(l + bars.left, t + bars.top, r + bars.right, b + maxOf(bars.bottom, ime.bottom))
            insets
        }
        androidx.core.view.ViewCompat.requestApplyInsets(root)
    }

    fun infoView(
        c: Context,
        title: String,
        rows: List<Pair<String, String>>,
        thumb: Uri? = null,
        badge: String? = null,
    ): View {
        val view = LayoutInflater.from(c).inflate(R.layout.dialog_info, null)
        val box = view.findViewById<View>(R.id.info_box)
        if (thumb != null) {
            box.clipToOutline = true
            Glide.with(c).load(thumb).centerCrop().into(view.findViewById<ImageView>(R.id.info_thumb))
            val b = view.findViewById<TextView>(R.id.info_badge)
            if (badge.isNullOrBlank()) b.visibility = View.GONE else b.text = badge
        } else {
            box.visibility = View.GONE
            (view.findViewById<View>(R.id.info_title).layoutParams as LinearLayout.LayoutParams).topMargin = 0
        }
        view.findViewById<TextView>(R.id.info_title).text = title
        val list = view.findViewById<LinearLayout>(R.id.info_rows)
        val d = c.resources.displayMetrics.density
        // Theme batti colours: light screens lo dark text, player lo white
        fun attr(id: Int, fallback: Int): Int {
            val tv = android.util.TypedValue()
            if (!c.theme.resolveAttribute(id, tv, true)) return fallback
            return if (tv.resourceId != 0) androidx.core.content.ContextCompat.getColor(c, tv.resourceId) else tv.data
        }
        val lineColor = attr(R.attr.lotusLine, 0xFF1E1E1E.toInt())
        val keyColor = attr(android.R.attr.textColorSecondary, 0xFF8A8A8A.toInt())
        val valueColor = attr(android.R.attr.textColorPrimary, 0xFFFFFFFF.toInt())
        rows.filter { it.second.isNotBlank() }.forEachIndexed { i, (k, value) ->
            if (i > 0) list.addView(
                View(c).apply { setBackgroundColor(lineColor) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, d.toInt().coerceAtLeast(1)),
            )
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (11 * d).toInt(), 0, (11 * d).toInt())
            }
            row.addView(TextView(c).apply {
                text = k
                textSize = 13f
                setTextColor(keyColor)
            }, LinearLayout.LayoutParams((92 * d).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT))
            row.addView(TextView(c).apply {
                text = value
                textSize = 14f
                setTextColor(valueColor)
                gravity = Gravity.END
                setTextIsSelectable(true)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            list.addView(row)
        }
        return view
    }
}
