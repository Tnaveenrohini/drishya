package com.drishya.player

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.bumptech.glide.Glide

/** New playlist (design): cover from the videos being added, a rounded name box with a count, quick names, Create. */
object NewPlaylistDialog {
    private const val MAX = 40

    fun show(a: Activity, uris: List<String>, onDone: (String) -> Unit) {
        if (a.isFinishing || a.isDestroyed) return
        val dp = { n: Int -> Afterlight.dp(a, n) }
        val accent = UiColors.accent(a)
        val on = if (ColorUtils.calculateContrast(0xFF1A1306.toInt(), accent) >= ColorUtils.calculateContrast(Color.WHITE, accent)) 0xFF1A1306.toInt() else Color.WHITE
        val ink = 0xFFF6F1E7.toInt(); val muted = 0xFFABA5B5.toInt(); val line = 0xFF34303D.toInt()
        val dialog = Dialog(a)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = FrameLayout(a).apply { setBackgroundColor(0xA8060509.toInt()); setOnClickListener { dialog.dismiss() } }
        val card = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(16))
            background = Afterlight.shape(a, 0xFF1A1820.toInt(), 28, line)
            isClickable = true
        }
        // head: 2×2 cover and the title
        val head = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        val cover = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; background = Afterlight.shape(a, 0xFF0E0D12.toInt(), 16); clipToOutline = true }
        val tints = intArrayOf(0xFF40261C.toInt(), 0xFF2E2540.toInt(), 0xFF1E3326.toInt(), 0xFF3A2A17.toInt())
        for (r in 0..1) {
            val row = LinearLayout(a)
            for (k in 0..1) {
                val i = r * 2 + k
                val cell = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(tints[i]) }
                uris.getOrNull(i)?.let { u -> runCatching { Glide.with(cell).load(Uri.parse(u)).centerCrop().into(cell) } }
                row.addView(cell, LinearLayout.LayoutParams(0, -1, 1f).apply { if (k == 1) marginStart = dp(2) })
            }
            cover.addView(row, LinearLayout.LayoutParams(-1, 0, 1f).apply { if (r == 1) topMargin = dp(2) })
        }
        head.addView(cover, LinearLayout.LayoutParams(dp(64), dp(64)))
        val titles = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(a).apply { setText(R.string.new_playlist); textSize = 22f; typeface = Fonts.heading(a); setTextColor(ink) })
        titles.addView(TextView(a).apply {
            text = if (uris.isEmpty()) a.getString(R.string.np_empty) else a.resources.getQuantityString(R.plurals.np_will_add, uris.size, uris.size)
            textSize = 13f; typeface = Fonts.body(a); setTextColor(muted)
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) })
        card.addView(head)

        // name box
        val box = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0) }
        val input = EditText(a).apply {
            hint = a.getString(R.string.playlist_name); setHintTextColor(0xFF8C8696.toInt())
            textSize = 16f; typeface = Fonts.body(a, 600); setTextColor(ink); background = null
            isSingleLine = true; filters = arrayOf(InputFilter.LengthFilter(MAX))
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        val count = TextView(a).apply { textSize = 12f; typeface = Fonts.body(a); setTextColor(muted) }
        box.addView(input, LinearLayout.LayoutParams(0, dp(48), 1f))
        box.addView(count)
        card.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })

        // quick names
        card.addView(TextView(a).apply {
            setText(R.string.np_quick); textSize = 11f; typeface = Fonts.body(a, 700); letterSpacing = .08f; setTextColor(muted)
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12) })
        val quick = listOf(R.string.np_family, R.string.np_trip, R.string.np_songs, R.string.np_movies, R.string.np_later).map { a.getString(it) }
        val chipViews = ArrayList<TextView>()
        val flow = com.google.android.material.chip.ChipGroup(a).apply { chipSpacingHorizontal = dp(8); chipSpacingVertical = dp(8) }
        quick.forEach { q ->
            val chip = TextView(a).apply {
                text = q; textSize = 13f; typeface = Fonts.body(a, 600); gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(12), 0); minHeight = dp(32)
                isFocusable = true
                setOnClickListener { input.setText(q); input.setSelection(q.length) }
            }
            chipViews += chip
            flow.addView(chip, android.view.ViewGroup.LayoutParams(-2, dp(32)))
        }
        card.addView(flow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        // buttons
        val buttons = LinearLayout(a)
        buttons.addView(TextView(a).apply {
            setText(R.string.cancel); textSize = 15f; typeface = Fonts.body(a, 600); setTextColor(ink); gravity = Gravity.CENTER
            background = Afterlight.shape(a, Color.TRANSPARENT, 24, line)
            isFocusable = true; setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        val create = FrameLayout(a).apply { isFocusable = true }
        val createText = TextView(a).apply {
            setText(R.string.create); textSize = 15f; typeface = Fonts.body(a, 700); gravity = Gravity.CENTER
            compoundDrawablePadding = dp(6)
        }
        create.addView(createText, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        buttons.addView(create, LinearLayout.LayoutParams(0, dp(48), 1.3f).apply { marginStart = dp(10) })
        card.addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })

        fun paint() {
            val name = input.text.toString()
            val ok = name.isNotBlank()
            count.text = "${name.length}/$MAX"
            box.background = Afterlight.shape(a, 0xFF0E0D12.toInt(), 16).apply { setStroke(dp(2), if (name.isNotEmpty()) accent else line) }
            chipViews.forEach { ch ->
                val sel = ch.text.toString() == name.trim()
                ch.setTextColor(if (sel) accent else ink)
                ch.background = Afterlight.shape(a, if (sel) ColorUtils.setAlphaComponent(accent, 0x29) else Color.TRANSPARENT, 16, if (sel) accent else line)
            }
            create.background = Afterlight.shape(a, if (ok) accent else 0xFF3A3644.toInt(), 24)
            val tint = if (ok) on else 0xFF8C8696.toInt()
            createText.setTextColor(tint)
            createText.setCompoundDrawablesRelative(a.getDrawable(R.drawable.ic_add)?.mutate()?.apply { setBounds(0, 0, dp(18), dp(18)); setTint(tint) }, null, null, null)
            create.isEnabled = ok
        }
        fun done() {
            val name = input.text.toString().trim()
            if (name.isEmpty()) return
            dialog.dismiss()
            onDone(name)
        }
        create.setOnClickListener { done() }
        input.setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_DONE) { done(); true } else false }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = paint()
        })
        paint()

        val width = (a.resources.configuration.screenWidthDp - 44).coerceIn(260, 448)
        root.addView(card, FrameLayout.LayoutParams(dp(width), -2, Gravity.CENTER))
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.show()
        dialog.window?.setLayout(-1, -1)
        input.requestFocus()
    }
}
