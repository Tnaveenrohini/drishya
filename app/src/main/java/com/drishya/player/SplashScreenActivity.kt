package com.drishya.player

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.appcompat.app.AppCompatActivity

/** A brief branded intro; never make a visitor wait for the old five-second sequence. */
class SplashScreenActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val handoff = Runnable { openHome() }
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentColour.apply(this, player = true)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)
        findViewById<View>(R.id.splash_root).setOnClickListener { openHome() }
        // "Filmi" in the bright app colour: this page is dark in every theme.
        findViewById<android.widget.TextView>(R.id.splash_name)?.let { name ->
            val app = getString(R.string.app_name)
            if (app.contains(' ')) name.text = android.text.SpannableString(app).apply {
                setSpan(android.text.style.ForegroundColorSpan(AccentColour.current.swatch), 0, app.indexOf(' '), 0)
            }
        }

        // Gold cross between the two makers.
        findViewById<android.widget.TextView>(R.id.splash_makers).apply {
            val at = text.indexOf('×')
            if (at >= 0) text = android.text.SpannableString(text).apply {
                setSpan(android.text.style.ForegroundColorSpan(AccentColour.current.swatch), at, at + 1, 0)
            }
        }
        val head = Fonts.heading(this)
        listOf(R.id.splash_name, R.id.splash_makers).forEach { findViewById<android.widget.TextView>(it).setTypeface(head, android.graphics.Typeface.NORMAL) }
        fit()
        val old = java.io.File(filesDir, "splash_last.jpg")
        Thread { runCatching { old.delete() } }.start() // earlier versions kept a frame of the last video for this page

        // Skip the opening animation if Android's animations are off.
        if (!ValueAnimator.areAnimatorsEnabled()) return
        animateIn()
    }

    /** Edge to edge, clear of the system bars; short screens and landscape keep only what fits. */
    private fun fit() {
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        val foot = findViewById<View>(R.id.splash_foot)
        val name = findViewById<View>(R.id.splash_name)
        val dip = resources.displayMetrics.density
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.splash_root)) { root, insets ->
            val bar = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()).bottom
            (foot.layoutParams as android.view.ViewGroup.MarginLayoutParams).bottomMargin = bar + (28 * dip).toInt()
            root.requestLayout()
            insets
        }
        val tall = resources.configuration.screenHeightDp
        val parts = findViewById<android.view.ViewGroup>(R.id.splash_parts)
        findViewById<View>(R.id.splash_ring).visibility = if (tall < 700) View.GONE else View.VISIBLE
        parts.visibility = if (tall < 560) View.GONE else View.VISIBLE
        (name.layoutParams as android.view.ViewGroup.MarginLayoutParams).topMargin = (dip * (tall * .119f).coerceIn(34f, 110f)).toInt()
        // Long words (Tamil) or a large font: shrink the line until it fits the screen.
        parts.measure(0, 0)
        val room = (resources.configuration.screenWidthDp - 32) * dip
        if (parts.measuredWidth > room) for (i in 0 until parts.childCount) parts.getChildAt(i).let { v ->
            val k = room / parts.measuredWidth
            if (v is android.widget.TextView) v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, v.textSize * k * .98f)
            else (v.layoutParams as android.view.ViewGroup.MarginLayoutParams).apply { marginStart = (marginStart * k * .9f).toInt(); marginEnd = (marginEnd * k * .9f).toInt() }
        }
    }

    /** The light comes up, the logo settles on the stage, then the name and the lines below. About a second in all. */
    private fun animateIn() {
        val ease = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
        val stage = findViewById<StageView>(R.id.splash_stage)
        stage.light = 0f
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520L; interpolator = ease
            addUpdateListener { stage.light = it.animatedValue as Float }
            start()
        }
        findViewById<View>(R.id.splash_icon).apply {
            alpha = 0f; translationY = -Afterlight.dp(this@SplashScreenActivity, 46).toFloat()
            animate().alpha(1f).setStartDelay(120L).setDuration(260L).start()
            android.animation.ObjectAnimator.ofFloat(this, View.TRANSLATION_Y, translationY, 0f).apply {
                startDelay = 120L; duration = 620L
                interpolator = android.view.animation.BounceInterpolator()
                start()
            }
        }
        val dy = Afterlight.dp(this, 14).toFloat()
        listOf(R.id.splash_name to 420L, R.id.splash_foot to 600L).forEach { (id, delay) ->
            findViewById<View>(id).apply {
                alpha = 0f; translationY = dy
                animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(380L).setInterpolator(ease).start()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (ValueAnimator.areAnimatorsEnabled()) {
            handler.postDelayed(handoff, 1500L)
        } else {
            handler.post(handoff)
        }
    }

    override fun onPause() {
        handler.removeCallbacks(handoff)
        super.onPause()
    }

    private fun openHome() {
        if (done || isFinishing || isDestroyed) return
        done = true
        handler.removeCallbacks(handoff)
        val home = Intent(this, MainActivity::class.java).putExtra("afterlight_intro", ValueAnimator.areAnimatorsEnabled())
        intent.getStringExtra("debug_screen")?.let { home.putExtra("debug_screen", it) } // CI screenshots (debug builds)
        startActivity(home)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }
}
