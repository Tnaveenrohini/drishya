package com.drishya.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

/** Settings > Playback: how every video plays. The rarely changed settings sit one step in, under More. */
class PlaybackSettingsActivity : AppCompatActivity() {
    private val settings by lazy { getSharedPreferences(Prefs.SETTINGS, MODE_PRIVATE) }
    private lateinit var root: LinearLayout
    private var more = false
    private val toFirst = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { more = false; build(0) }
    }

    private fun dp(n: Int) = Neo.dp(this, n)

    private val langs = listOf("" to R.string.audio_lang_original, "te" to R.string.language_telugu, "hi" to R.string.language_hindi,
        "ta" to R.string.language_tamil, "en" to R.string.language_english)

    override fun onCreate(savedInstanceState: Bundle?) {
        AppAppearance.applyPalette(this)
        super.onCreate(savedInstanceState)
        more = savedInstanceState?.getBoolean("more") ?: intent.getBooleanExtra("more", false)
        root = Neo.column(this).apply { setBackgroundColor(UiColors.background(context)) }
        setContentView(root)
        UiKit.fitSystemBars(root)
        onBackPressedDispatcher.addCallback(this, toFirst)
        build(0)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("more", more)
    }

    private fun rebuild() = build((root.getChildAt(1) as? ScrollView)?.scrollY ?: 0)

    private fun build(y: Int) {
        toFirst.isEnabled = more
        root.removeAllViews()
        root.addView(Neo.back(this, getString(if (more) R.string.pg_more else R.string.pb_title)) { onBackPressedDispatcher.onBackPressed() })
        val list = Neo.column(this).apply { setPadding(dp(20), dp(6), dp(20), dp(32)) }
        if (more) second(list) else first(list)
        val scroll = ScrollView(this).apply { addView(list) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        if (y > 0) scroll.post { scroll.scrollTo(0, y) }
    }

    private fun first(list: LinearLayout) {
        choice(list, R.drawable.pi_b10, Neo.pink(this), R.string.pb_resume, PlaybackPrefs.RESUME, 0, listOf(R.string.pb_always, R.string.pb_ask, R.string.pb_never))
        choice(list, R.drawable.pi_f10, Neo.cyan(this), R.string.pb_skip, PlaybackPrefs.SKIP, 1, listOf(R.string.pb_5s, R.string.pb_10s, R.string.pb_30s))
        subtitles(list)
        toggle(list, R.drawable.pi_skip, Neo.green(this), R.string.pb_next, null, PlaybackPrefs.AUTO_NEXT, true)
        toggle(list, R.drawable.pi_swipe, Neo.violet(this), R.string.pg_swipe, null, PlaybackPrefs.SWIPE, true)
        toggle(list, R.drawable.pi_head, Neo.orange(this), R.string.pb_bg, null, Prefs.BG_PLAY, false)
        toggle(list, R.drawable.pi_pip, Neo.cyan(this), R.string.pb_pip, null, PlaybackPrefs.PIP, true)
        list.addView(Neo.line(this, R.drawable.pi_tune, UiColors.muted(this), getString(R.string.pg_more), getString(R.string.pg_more_sub)) { more = true; build(0) })
    }

    private fun second(list: LinearLayout) {
        choice(list, R.drawable.pi_speed, Neo.yellow(this), R.string.pb_speed, PlaybackPrefs.SPEED, 2, emptyList(), listOf("0.5×", "0.75×", "1×", "1.25×", "1.5×", "2×"))
        choice(list, R.drawable.pi_turn, Neo.green(this), R.string.pb_rotate, PlaybackPrefs.ROTATE, 0, listOf(R.string.pb_auto, R.string.pb_landscape, R.string.pb_phone))
        choice(list, R.drawable.ic_chip, Neo.orange(this), R.string.pb_decoder, PlaybackPrefs.DECODER, 0, listOf(R.string.pb_hardware, R.string.pb_software), sub = R.string.pb_decoder_sub)
        language(list, R.drawable.pi_globe, Neo.violet(this), R.string.audio_language, Prefs.AUDIO_LANG)
        language(list, R.drawable.pi_cc, Neo.cyan(this), R.string.pb_sub_lang, PlaybackPrefs.SUB_LANG)
        val on = settings.getInt("surround", 0) > 0
        list.addView(Neo.toggle(this, R.drawable.pi_sur, Neo.pink(this), getString(R.string.pb_surround), on, getString(R.string.pb_surround_sub)) {
            val v = if (on) PlayerHolder.SURROUND_OFF else PlayerHolder.SURROUND_MOVIE
            settings.edit().putInt("surround", v).apply()
            runCatching { PlayerHolder.setSurround(v) }
            rebuild()
        })
        toggle(list, R.drawable.pi_sun, Neo.yellow(this), R.string.pb_awake, R.string.pb_awake_sub, PlaybackPrefs.AWAKE, true)
        list.addView(Neo.pill(this, getString(R.string.pb_reset), UiColors.text(this), UiColors.line(this)) {
            PlaybackPrefs.reset(this); settings.edit().remove("surround").apply()
            runCatching { PlayerHolder.setSurround(PlayerHolder.SURROUND_OFF) }
            Toast.makeText(this, R.string.pb_reset_done, Toast.LENGTH_SHORT).show()
            rebuild()
        }, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(22) })
    }

    private fun title(list: LinearLayout, icon: Int, color: Int, label: Int, sub: Int? = null) = list.addView(Neo.row(this).apply {
        addView(Neo.icon(context, icon, color), LinearLayout.LayoutParams(dp(24), dp(24)))
        addView(Neo.column(context).apply {
            addView(Neo.text(context, getString(label), 16f, weight = 600))
            sub?.let { addView(Neo.text(context, getString(it), 14f, UiColors.muted(context), lines = 3)) }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) })
    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (list.childCount > 0) 18 else 4); bottomMargin = dp(10) })

    private fun choice(list: LinearLayout, icon: Int, color: Int, label: Int, key: String, def: Int, options: List<Int>, words: List<String> = options.map { getString(it) }, sub: Int? = null) {
        title(list, icon, color, label, sub)
        list.addView(Neo.segments(this, words, settings.getInt(key, def)) { i -> settings.edit().putInt(key, i).apply(); rebuild() })
    }

    private fun toggle(list: LinearLayout, icon: Int, color: Int, label: Int, sub: Int?, key: String, def: Boolean) {
        val on = settings.getBoolean(key, def)
        list.addView(Neo.toggle(this, icon, color, getString(label), on, sub?.let { getString(it) }) { settings.edit().putBoolean(key, !on).apply(); rebuild() })
    }

    private fun language(list: LinearLayout, icon: Int, color: Int, label: Int, key: String) {
        val code = settings.getString(key, "").orEmpty()
        val now = langs.indexOfFirst { it.first == code }.coerceAtLeast(0)
        list.addView(Neo.line(this, icon, color, getString(label), getString(langs[now].second)) {
            Afterlight.choose(this, getString(label), langs.map { Afterlight.Option(getString(it.second)) }, now) { i ->
                settings.edit().putString(key, langs[i].first).apply(); rebuild()
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (key == Prefs.AUDIO_LANG) 14 else 0) })
    }

    /** A still picture with the chosen subtitle size on it, then the sizes and the box behind the words. */
    private fun subtitles(list: LinearLayout) {
        val size = settings.getInt(PlayerActivity.PREF_SUB_SIZE, 1).coerceIn(0, 3)
        val boxed = settings.getInt(PlayerActivity.PREF_SUB_BG, 0) == 1
        list.addView(FrameLayout(this).apply {
            background = Neo.box(context, null, 20, 0xFF123A5E.toInt()); clipToOutline = true
            addView(Beach(context), FrameLayout.LayoutParams(-1, -1))
            addView(Neo.text(context, getString(R.string.pb_look_sample), floatArrayOf(13f, 16f, 20f, 24f)[size], Color.WHITE, 600).apply {
                setPadding(dp(12), dp(4), dp(12), dp(4))
                if (boxed) background = Neo.box(context, null, 8, 0xB3000000.toInt()) else setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), Color.BLACK)
            }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(8) })
        }, LinearLayout.LayoutParams(-1, dp(118)).apply { topMargin = dp(18) })
        val accent = UiColors.accent(this)
        list.addView(Neo.row(this).apply {
            addView(Neo.segments(context, listOf(R.string.pb_small, R.string.pb_medium, R.string.pb_large).map { getString(it) }, size.coerceAtMost(2)) { i ->
                settings.edit().putInt(PlayerActivity.PREF_SUB_SIZE, i).apply(); rebuild()
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(Neo.text(context, getString(R.string.pb_box), 15f, if (boxed) accent else UiColors.text(context), 600).apply {
                gravity = Gravity.CENTER; setPadding(dp(18), 0, dp(18), 0)
                background = Neo.press(context, if (boxed) accent else UiColors.line(context), 26)
                isFocusable = true; isSelected = boxed; Neo.asButton(this)
                setOnClickListener { settings.edit().putInt(PlayerActivity.PREF_SUB_BG, if (boxed) 0 else 1).apply(); rebuild() }
            }, LinearLayout.LayoutParams(-2, dp(52)).apply { marginStart = dp(10) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18); bottomMargin = dp(12) })
    }

    private class Beach(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(canvas: Canvas) {
            val h = height.toFloat(); val w = width.toFloat()
            p.color = 0xFFFF9A50.toInt(); canvas.drawCircle(w * .69f, h * .46f, h * .37f, p)
            p.color = 0xFF0C2A46.toInt(); canvas.drawRect(0f, h * .72f, w, h, p)
            p.color = 0xFFFF9A50.toInt()
            canvas.drawRect(w * .62f, h * .80f, w * .77f, h * .84f, p); canvas.drawRect(w * .64f, h * .92f, w * .75f, h * .96f, p)
            p.color = 0xFF08131F.toInt(); p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = h * .09f
            val x = w * .16f; val y = h * .28f
            canvas.drawLine(x, y, x + h * .16f, h * 1.05f, p)
            p.strokeWidth = h * .075f
            for ((dx, dy) in listOf(-.42f to .2f, -.22f to -.2f, .24f to -.12f, .44f to .06f)) {
                val path = android.graphics.Path().apply { moveTo(x, y); quadTo(x + h * dx * .5f, y - h * .12f, x + h * dx, y + h * dy) }
                canvas.drawPath(path, p)
            }
            p.style = Paint.Style.FILL
        }
    }

    companion object {
        fun open(c: Context) = c.startActivity(android.content.Intent(c, PlaybackSettingsActivity::class.java))
    }
}
