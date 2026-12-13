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

        // Skip the custom sequence if Android's animations are off.
        if (!ValueAnimator.areAnimatorsEnabled()) return

        val content = findViewById<View>(R.id.splash_content)
        content.alpha = .35f
        content.translationY = Afterlight.dp(this, 14).toFloat()
        content.animate().alpha(1f).translationY(0f).setDuration(360L).start()
        findViewById<View>(R.id.splash_tagline).animate().alpha(1f)
            .setStartDelay(120L).setDuration(240L).start()
    }

    override fun onResume() {
        super.onResume()
        if (ValueAnimator.areAnimatorsEnabled()) {
            handler.postDelayed(handoff, 970L)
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
