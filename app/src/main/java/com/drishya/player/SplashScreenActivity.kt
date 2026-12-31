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
        // "Filmi" in the bright app colour: this page is black in every theme.
        findViewById<android.widget.TextView>(R.id.splash_name)?.let { name ->
            val app = getString(R.string.app_name)
            if (app.contains(' ')) name.text = android.text.SpannableString(app).apply {
                setSpan(android.text.style.ForegroundColorSpan(AccentColour.current.swatch), 0, app.indexOf(' '), 0)
            }
        }

        showLast()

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
        listOf(R.id.splash_name to 220L, R.id.splash_version to 480L).forEach { (id, delay) ->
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

    private var hasLast = false

    /** Welcome back: the last video's frame, blurred, behind everything, and a card to go straight back to it. */
    private fun showLast() {
        val last = runCatching { Widgets.last(this) }.getOrNull() ?: return
        hasLast = true
        val root = findViewById<android.widget.FrameLayout>(R.id.splash_root)
        fun dp(n: Int) = Afterlight.dp(this, n)
        last.frame?.let { f ->
            val bmp = runCatching { android.graphics.BitmapFactory.decodeFile(f.path) }.getOrNull() ?: return@let
            val back = android.widget.ImageView(this).apply {
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                alpha = 0.55f
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    setImageBitmap(bmp)
                    setRenderEffect(android.graphics.RenderEffect.createBlurEffect(dp(30).toFloat(), dp(30).toFloat(), android.graphics.Shader.TileMode.CLAMP))
                } else {
                    // Older phones: a tiny copy stretched up is soft enough.
                    setImageBitmap(android.graphics.Bitmap.createScaledBitmap(bmp, 18, 32, true))
                }
            }
            root.addView(back, 0, android.widget.FrameLayout.LayoutParams(-1, -1))
            root.addView(View(this).apply {
                background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(0x59000000, 0xEB000000.toInt()))
            }, 1, android.widget.FrameLayout.LayoutParams(-1, -1))
            if (ValueAnimator.areAnimatorsEnabled()) {
                back.scaleX = 1.15f; back.scaleY = 1.15f
                back.animate().scaleX(1f).scaleY(1f).setDuration(2200L).start()
            }
        }
        val card = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = Afterlight.shape(this@SplashScreenActivity, 0x14FFFFFF, 20, 0x1FFFFFFF)
            isClickable = true
            setOnClickListener { resume(last.uri) }
        }
        val words = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL }
        words.addView(android.widget.TextView(this).apply {
            setText(R.string.splash_welcome); textSize = 11f; setTextColor(0xFFABA5B5.toInt())
        })
        words.addView(android.widget.TextView(this).apply {
            text = last.title; textSize = 14f; setTextColor(0xFFF6F1E7.toInt()); maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END; typeface = Fonts.body(this@SplashScreenActivity, 700)
        })
        card.addView(words, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        val accent = UiColors.accent(this)
        card.addView(android.widget.TextView(this).apply {
            setText(R.string.wg_resume); textSize = 13f; typeface = Fonts.body(this@SplashScreenActivity, 700)
            setTextColor(AccentColour.onBright); gravity = android.view.Gravity.CENTER
            background = Afterlight.shape(this@SplashScreenActivity, accent, 18)
            setPadding(dp(16), 0, dp(16), 0)
            setOnClickListener { resume(last.uri) }
        }, android.widget.LinearLayout.LayoutParams(-2, dp(36)))
        root.addView(card, android.widget.FrameLayout.LayoutParams(-1, -2, android.view.Gravity.BOTTOM).apply {
            setMargins(dp(20), 0, dp(20), dp(84))
        })
        if (ValueAnimator.areAnimatorsEnabled()) {
            card.alpha = 0f; card.translationY = dp(16).toFloat()
            card.animate().alpha(1f).translationY(0f).setStartDelay(350L).setDuration(420L).start()
        }
    }

    /** Straight into the player; Home opens underneath so Back lands there. */
    private fun resume(uri: android.net.Uri) {
        if (done || isFinishing) return
        done = true
        handler.removeCallbacks(handoff)
        startActivities(arrayOf(Intent(this, MainActivity::class.java), Widgets.resumeIntent(this, uri)))
        finish()
    }

    override fun onResume() {
        super.onResume()
        if (ValueAnimator.areAnimatorsEnabled()) {
            handler.postDelayed(handoff, if (hasLast) 2300L else 1450L)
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
