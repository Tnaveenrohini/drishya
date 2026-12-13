package com.drishya.player

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.appcompat.app.AppCompatActivity

/** A brief branded intro; never make a visitor wait for the old five-second sequence. */
class SplashActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val handoff = Runnable { openHome() }
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentColour.apply(this, player = true)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)
        findViewById<View>(R.id.splash_root).setOnClickListener { openHome() }
        // "Filmi" in the app colour, like the header (design)
        findViewById<android.widget.TextView>(R.id.splash_name)?.let { name ->
            val app = getString(R.string.app_name)
            if (app.contains(' ')) name.text = android.text.SpannableString(app).apply {
                setSpan(android.text.style.ForegroundColorSpan(UiColors.accent(this@SplashActivity)), 0, app.indexOf(' '), 0)
            }
        }

        // MADE IN INDIA in the light tint of the app colour (design: accentLight = 35% toward white)
        val accent = UiColors.accent(this)
        findViewById<android.widget.TextView>(R.id.splash_tagline)
            .setTextColor(androidx.core.graphics.ColorUtils.blendARGB(accent, android.graphics.Color.WHITE, 0.35f))
        findViewById<android.widget.TextView>(R.id.splash_version).text =
            getString(R.string.splash_version, runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty())

        // Skip the opening animation if Android's animations are off.
        if (!ValueAnimator.areAnimatorsEnabled()) return
        animateIn()
    }

    /** Opening: icon pops in, wordmark rises, tagline fades, the tricolour draws left to right. */
    private fun animateIn() {
        val ease = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
        val icon = findViewById<View>(R.id.splash_icon)
        icon.alpha = 0f; icon.scaleX = .72f; icon.scaleY = .72f; icon.rotation = -8f
        icon.animate().alpha(1f).scaleX(1f).scaleY(1f).rotation(0f)
            .setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).setDuration(520L).start()
        val dy = Afterlight.dp(this, 16).toFloat()
        listOf(R.id.splash_name to 220L, R.id.splash_tagline to 360L, R.id.splash_version to 480L).forEach { (id, delay) ->
            findViewById<View>(id).apply {
                alpha = 0f; translationY = dy
                animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(420L).setInterpolator(ease).start()
            }
        }
        listOf(R.id.splash_bar1, R.id.splash_bar2, R.id.splash_bar3).forEachIndexed { i, id ->
            findViewById<View>(id).apply {
                pivotX = 0f; scaleX = 0f
                animate().scaleX(1f).setStartDelay(520L + i * 110L).setDuration(300L).setInterpolator(ease).start()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (ValueAnimator.areAnimatorsEnabled()) {
            handler.postDelayed(handoff, 1450L)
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
