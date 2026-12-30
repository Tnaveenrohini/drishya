package com.drishya.player

import android.animation.ValueAnimator
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView

/** Our own line icons (res/drawable/neon_*) and the small movement each one makes when touched. */
internal object NeonIcons {
    fun play(d: Drawable?) {
        if (d !is Animatable || !ValueAnimator.areAnimatorsEnabled()) return
        d.stop()
        d.start()
    }

    fun play(v: View?) = play(iconOf(v))

    private fun iconOf(v: View?): Drawable? = when (v) {
        is ImageView -> v.drawable
        is TextView -> v.compoundDrawablesRelative[0]
        is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { iconOf(v.getChildAt(it)) }
        else -> null
    }

    /** Starts the movement as the finger lands; the button's own click still does its job. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    fun onTouch(vararg buttons: View) = buttons.forEach { b ->
        b.setOnTouchListener { v, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) play(v); false }
    }

    /** For big buttons that open the player at once: also move one time when they first appear. */
    fun greet(b: View) {
        onTouch(b)
        b.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                v.removeOnAttachStateChangeListener(this)
                v.postDelayed({ if (v.isAttachedToWindow) play(v) }, 350)
            }
            override fun onViewDetachedFromWindow(v: View) {}
        })
    }
}
