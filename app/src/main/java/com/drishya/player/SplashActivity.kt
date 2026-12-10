package com.drishya.player

import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.drawable.Animatable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageView
import androidx.appcompat.app.AppCompatActivity

/** A brief branded intro; never make a visitor wait for the old five-second sequence. */
class SplashActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val handoff = Runnable { openHome() }
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)
        findViewById<View>(R.id.splash_root).setOnClickListener { openHome() }

        // Skip the custom sequence if Android's animations are off.
        if (!ValueAnimator.areAnimatorsEnabled()) return

        (findViewById<ImageView>(R.id.splash_logo).drawable as? Animatable)?.start()
        findViewById<View>(R.id.splash_name).animate().alpha(1f)
            .setStartDelay(70L).setDuration(170L).start()
        findViewById<View>(R.id.splash_flag).animate().scaleX(1f)
            .setStartDelay(125L).setDuration(185L).start()
        findViewById<View>(R.id.splash_tagline).animate().alpha(1f)
            .setStartDelay(175L).setDuration(170L).start()
    }

    override fun onResume() {
        super.onResume()
        if (ValueAnimator.areAnimatorsEnabled()) {
            handler.postDelayed(handoff, 600L)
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
        startActivity(Intent(this, SignalGridActivity::class.java))
        finish()
    }
}
