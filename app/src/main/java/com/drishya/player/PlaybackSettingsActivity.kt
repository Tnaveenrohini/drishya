package com.drishya.player

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils

/** Settings > Playback (design "Playback settings"): how every video plays. */
class PlaybackSettingsActivity : AppCompatActivity() {
    private val settings by lazy { getSharedPreferences(Prefs.SETTINGS, MODE_PRIVATE) }
    private lateinit var list: LinearLayout

    private fun dp(n: Int) = Afterlight.dp(this, n)
    private val ink get() = UiColors.text(this)
    private val muted get() = UiColors.muted(this)
    private val line get() = UiColors.line(this)
    private val accent get() = UiColors.accent(this)
    private val onAccent get() =
        if (ColorUtils.calculateContrast(0xFF1A1306.toInt(), accent) >= ColorUtils.calculateContrast(Color.WHITE, accent)) 0xFF1A1306.toInt() else Color.WHITE

    private val langs = listOf("" to R.string.audio_lang_original, "te" to R.string.language_telugu, "hi" to R.string.language_hindi,
        "ta" to R.string.language_tamil, "en" to R.string.language_english)

    override fun onCreate(savedInstanceState: Bundle?) {
        AppAppearance.applyPalette(this)
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(UiColors.background(this@PlaybackSettingsActivity)) }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(14), dp(8), dp(6)) }
        head.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_back); imageTintList = ColorStateList.valueOf(ink)
            background = null; contentDescription = getString(R.string.back); setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        t.addView(TextView(this).apply { setText(R.string.pb_title); textSize = 24f; typeface = Fonts.heading(context); letterSpacing = -.02f; setTextColor(ink) })
        t.addView(TextView(this).apply { setText(R.string.pb_sub); textSize = 13f; typeface = Fonts.body(context); setTextColor(muted) })
        head.addView(t, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
        root.addView(head)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(32)) }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        UiKit.fitSystemBars(root)
        build()
    }

    private fun build() {
        val y = (list.parent as? ScrollView)?.scrollY ?: 0
        list.removeAllViews()
        shade = 0
        group(R.string.pb_g_open, listOf(
            seg(R.drawable.ic_resume_arrow, R.string.pb_resume, R.string.pb_resume_sub, PlaybackPrefs.RESUME, 0,
                listOf(R.string.pb_always, R.string.pb_ask, R.string.pb_never)),
            speedRow(),
            toggle(R.drawable.ic_skip_next, R.string.pb_next, R.string.pb_next_sub, PlaybackPrefs.AUTO_NEXT, true),
        ))
        group(R.string.pb_g_sound, listOf(
            pick(R.drawable.ic_audio_speaker, R.string.audio_language, R.string.audio_language_detail, Prefs.AUDIO_LANG),
            pick(R.drawable.ic_cc_box, R.string.pb_sub_lang, R.string.pb_sub_lang_sub, PlaybackPrefs.SUB_LANG),
            subtitleLook(),
            surroundRow(),
        ))
        group(R.string.pb_g_gestures, listOf(
            toggle(R.drawable.ic_swipe, R.string.pb_swipe, R.string.pb_swipe_sub, PlaybackPrefs.SWIPE, true),
            seg(R.drawable.ic_tap, R.string.pb_skip, R.string.pb_skip_sub, PlaybackPrefs.SKIP, 1,
                listOf(R.string.pb_5s, R.string.pb_10s, R.string.pb_30s)),
        ))
        group(R.string.pb_g_screen, listOf(
            seg(R.drawable.ic_rotate, R.string.pb_rotate, R.string.pb_rotate_sub, PlaybackPrefs.ROTATE, 0,
                listOf(R.string.pb_auto, R.string.pb_landscape, R.string.pb_phone)),
            toggle(R.drawable.ic_sun, R.string.pb_awake, R.string.pb_awake_sub, PlaybackPrefs.AWAKE, true),
            toggle(R.drawable.ic_headphones_line, R.string.pb_bg, R.string.pb_bg_sub, Prefs.BG_PLAY, false),
            toggle(R.drawable.ic_pip, R.string.pb_pip, R.string.pb_pip_sub, PlaybackPrefs.PIP, true),
        ))
        group(R.string.pb_g_advanced, listOf(
            seg(R.drawable.ic_chip, R.string.pb_decoder, R.string.pb_decoder_sub, PlaybackPrefs.DECODER, 0,
                listOf(R.string.pb_hardware, R.string.pb_software)),
        ))
        list.addView(TextView(this).apply {
            setText(R.string.pb_reset); textSize = 15f; typeface = Fonts.body(context, 600); setTextColor(ink); gravity = Gravity.CENTER
            background = Afterlight.shape(context, Color.TRANSPARENT, 24, line)
            isFocusable = true
            setOnClickListener {
                PlaybackPrefs.reset(context); settings.edit().remove("surround").apply()
                Toast.makeText(context, R.string.pb_reset_done, Toast.LENGTH_SHORT).show(); build()
            }
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { setMargins(dp(20), dp(22), dp(20), 0) })
        list.post { (list.parent as? ScrollView)?.scrollTo(0, y) }
    }

    // ---------------------------------------------------------------- pieces

    private fun group(title: Int, rows: List<View>) {
        list.addView(Neo.text(this, getString(title), 19f, ink, 800, 2).apply { setPadding(dp(20), dp(24), dp(20), dp(10)) })
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Afterlight.shape(context, UiColors.surface(context), 22, line); clipToOutline = true
        }
        rows.forEachIndexed { i, r ->
            if (i > 0) card.addView(View(this).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(-1, dp(1)))
            card.addView(r)
        }
        list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { marginStart = dp(16); marginEnd = dp(16) })
    }

    /** Each row's icon has its own colour, in the design's order. */
    private var shade = 0
    private val shades = intArrayOf(R.color.neon_yellow, R.color.neon_cyan, R.color.neon_violet, R.color.neon_green, R.color.neon_pink, R.color.neon_orange)
    private fun tile(icon: Int) = Neo.tile(this, icon, Neo.colour(this, shades[shade++ % shades.size]), 9, 12)

    private fun head(icon: Int, title: Int, sub: Int, right: View? = null): LinearLayout {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(tile(icon), LinearLayout.LayoutParams(dp(40), dp(40)))
        val w = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        w.addView(TextView(this).apply { setText(title); textSize = 15f; typeface = Fonts.body(context, 600); setTextColor(ink) })
        w.addView(TextView(this).apply { setText(sub); textSize = 13f; typeface = Fonts.body(context); setTextColor(muted) },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(3) })
        row.addView(w, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14); marginEnd = dp(8) })
        right?.let { row.addView(it) }
        return row
    }

    private fun box(inner: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12)); addView(inner)
    }

    private fun toggle(icon: Int, title: Int, sub: Int, key: String, def: Boolean): View {
        val on = settings.getBoolean(key, def)
        val track = FrameLayout(this).apply {
            background = Afterlight.shape(context, if (on) accent else 0xFF3A3644.toInt(), 14)
            addView(View(context).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (on) onAccent else 0xFFF6F1E7.toInt()) } },
                FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER_VERTICAL or if (on) Gravity.END else Gravity.START).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        val b = box(head(icon, title, sub, track.also { it.layoutParams = LinearLayout.LayoutParams(dp(48), dp(28)) }))
        b.isFocusable = true
        b.contentDescription = getString(title)
        b.setOnClickListener { settings.edit().putBoolean(key, !on).apply(); build() }
        return b
    }

    private fun segBar(labels: List<String>, selected: Int, onPick: (Int) -> Unit): View {
        val bar = LinearLayout(this).apply { setPadding(dp(4), dp(4), dp(4), dp(4)); background = Afterlight.shape(context, UiColors.background(context), 14) }
        labels.forEachIndexed { i, l ->
            val sel = i == selected
            bar.addView(TextView(this).apply {
                text = l; textSize = 13f; typeface = Fonts.body(context, 600); gravity = Gravity.CENTER; Neo.fit(this, 13f)
                setTextColor(if (sel) onAccent else ink)
                background = if (sel) Afterlight.shape(context, accent, 10) else null
                isFocusable = true; setOnClickListener { onPick(i) }
            }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { if (i > 0) marginStart = dp(4) })
        }
        return bar
    }

    private fun seg(icon: Int, title: Int, sub: Int, key: String, def: Int, labels: List<Int>): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(head(icon, title, sub))
        col.addView(segBar(labels.map { getString(it) }, settings.getInt(key, def)) { i -> settings.edit().putInt(key, i).apply(); build() },
            LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(12), 0, 0) })
        return box(col)
    }

    private fun speedRow(): View {
        val idx = settings.getInt(PlaybackPrefs.SPEED, 2).coerceIn(0, 5)
        val labels = listOf("0.5×", "0.75×", "1×", "1.25×", "1.5×", "2×")
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(head(R.drawable.ic_speed_gauge, R.string.pb_speed, R.string.pb_speed_sub,
            TextView(this).apply { text = labels[idx]; textSize = 20f; typeface = Fonts.body(context, 700); setTextColor(accent) }))
        val chips = LinearLayout(this)
        labels.forEachIndexed { i, l ->
            val sel = i == idx
            chips.addView(TextView(this).apply {
                text = l; textSize = 13f; typeface = Fonts.body(context, 600); gravity = Gravity.CENTER; Neo.fit(this, 13f)
                setTextColor(if (sel) accent else ink)
                background = Afterlight.shape(context, if (sel) ColorUtils.setAlphaComponent(accent, 0x29) else Color.TRANSPARENT, 14, if (sel) accent else line)
                isFocusable = true; setOnClickListener { settings.edit().putInt(PlaybackPrefs.SPEED, i).apply(); build() }
            }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { if (i > 0) marginStart = dp(4) })
        }
        col.addView(chips, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(12), 0, 0) })
        return box(col)
    }

    private fun pick(icon: Int, title: Int, sub: Int, key: String): View {
        val code = settings.getString(key, "").orEmpty()
        val cur = langs.firstOrNull { it.first == code } ?: langs[0]
        val right = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        right.addView(TextView(this).apply { setText(cur.second); textSize = 13f; typeface = Fonts.body(context, 600); setTextColor(accent); gravity = Gravity.END; maxWidth = dp(112); maxLines = 2 })
        right.addView(ImageView(this).apply { setImageResource(R.drawable.ic_chev_right); imageTintList = ColorStateList.valueOf(muted) },
            LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(4) })
        val b = box(head(icon, title, sub, right))
        b.isFocusable = true
        b.setOnClickListener {
            Afterlight.choose(this, getString(title), langs.map { Afterlight.Option(getString(it.second)) },
                langs.indexOf(cur).coerceAtLeast(0)) { i -> settings.edit().putString(key, langs[i].first).apply(); build() }
        }
        return b
    }

    private fun subtitleLook(): View {
        val size = settings.getInt(PlayerActivity.PREF_SUB_SIZE, 1).coerceIn(0, 3)
        val boxed = settings.getInt(PlayerActivity.PREF_SUB_BG, 0) == 1
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(head(R.drawable.ic_cc_box, R.string.pb_look, R.string.pb_look_sub))
        val preview = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF3A4A5A.toInt(), 0xFF1A2430.toInt())).apply { cornerRadius = dp(14).toFloat() }
        }
        preview.addView(TextView(this).apply {
            setText(R.string.pb_look_sample); setTextColor(Color.WHITE); typeface = Fonts.body(context, 600)
            textSize = floatArrayOf(13f, 16f, 20f, 24f)[size]
            setPadding(dp(10), dp(3), dp(10), dp(3))
            if (boxed) background = Afterlight.shape(context, 0x99000000.toInt(), 6) else setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), Color.BLACK)
        }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(10) })
        col.addView(preview, LinearLayout.LayoutParams(-1, dp(120)).apply { setMargins(0, dp(12), 0, 0) })
        val chips = LinearLayout(this)
        val labels = listOf(R.string.pb_small, R.string.pb_medium, R.string.pb_large)
        labels.forEachIndexed { i, l ->
            val sel = size == i
            chips.addView(chip(getString(l), sel) { settings.edit().putInt(PlayerActivity.PREF_SUB_SIZE, i).apply(); build() },
                LinearLayout.LayoutParams(0, dp(42), 1f).apply { if (i > 0) marginStart = dp(8) })
        }
        chips.addView(chip(getString(R.string.pb_box), boxed) {
            settings.edit().putInt(PlayerActivity.PREF_SUB_BG, if (boxed) 0 else 1).apply(); build()
        }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginStart = dp(8) })
        col.addView(chips, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(10), 0, 0) })
        return box(col)
    }

    private fun chip(label: String, sel: Boolean, act: () -> Unit) = TextView(this).apply {
        text = label; textSize = 13f; typeface = Fonts.body(context, 600); gravity = Gravity.CENTER; Neo.fit(this, 13f)
        setTextColor(if (sel) accent else ink)
        background = Afterlight.shape(context, if (sel) ColorUtils.setAlphaComponent(accent, 0x29) else Color.TRANSPARENT, 14, if (sel) accent else line)
        isFocusable = true; setOnClickListener { act() }
    }

    private fun surroundRow(): View {
        val on = settings.getInt("surround", 0) > 0
        val track = FrameLayout(this).apply {
            background = Afterlight.shape(context, if (on) accent else 0xFF3A3644.toInt(), 14)
            addView(View(context).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (on) onAccent else 0xFFF6F1E7.toInt()) } },
                FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER_VERTICAL or if (on) Gravity.END else Gravity.START).apply { setMargins(dp(3), 0, dp(3), 0) })
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(28))
        }
        val b = box(head(R.drawable.ic_surround, R.string.pb_surround, R.string.pb_surround_sub, track))
        b.isFocusable = true
        b.setOnClickListener {
            val v = if (on) PlayerHolder.SURROUND_OFF else PlayerHolder.SURROUND_MOVIE
            settings.edit().putInt("surround", v).apply()
            runCatching { PlayerHolder.setSurround(v) }
            build()
        }
        return b
    }

    companion object {
        fun open(c: Context) = c.startActivity(android.content.Intent(c, PlaybackSettingsActivity::class.java))
    }
}
