package com.drishya.player

import android.content.res.ColorStateList
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide

/** Playlist page top (design): 2×2 cover, big name, count · length · owner, Play all and Shuffle. */
internal class PlaylistHeaderAdapter(
    private val name: String,
    private val videos: List<Video>,
    private val playAll: () -> Unit,
    private val shuffle: () -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun getItemCount() = 1
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val c = parent.context
        fun dp(n: Int) = Afterlight.dp(c, n)
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), 0, dp(20), dp(12))
            layoutParams = RecyclerView.LayoutParams(-1, -2)
        }
        val tints = intArrayOf(0xFF2E2540.toInt(), 0xFF3A2A17.toInt(), 0xFF1E3326.toInt(), 0xFF40261C.toInt())
        val grid = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; background = Afterlight.shape(c, 0xFF08090D.toInt(), 22); clipToOutline = true }
        for (r in 0..1) {
            val row = LinearLayout(c)
            for (k in 0..1) {
                val i = r * 2 + k
                val cell = FrameLayout(c).apply { setBackgroundColor(tints[i]) }
                videos.getOrNull(i)?.let { v ->
                    val img = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                    cell.addView(img, FrameLayout.LayoutParams(-1, -1))
                    runCatching { Glide.with(img).load(v.uri).centerCrop().into(img) }
                }
                row.addView(cell, LinearLayout.LayoutParams(0, -1, 1f).apply { if (k == 1) marginStart = dp(3) })
            }
            grid.addView(row, LinearLayout.LayoutParams(-1, 0, 1f).apply { if (r == 1) topMargin = dp(3) })
        }
        col.addView(grid, LinearLayout.LayoutParams(-1, dp(190)))
        col.addView(TextView(c).apply {
            text = name; textSize = 28f; typeface = Fonts.heading(c); letterSpacing = -.02f; setTextColor(UiColors.text(c))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        val total = videos.sumOf { it.durationMs.coerceAtLeast(0L) }
        val h = total / 3_600_000L; val m = (total / 60_000L) % 60
        val len = if (h > 0) c.getString(R.string.pl_len_hm, h, m) else c.getString(R.string.pl_len_m, m)
        col.addView(TextView(c).apply {
            text = listOf(c.resources.getQuantityString(R.plurals.pl_videos, videos.size, videos.size), len, c.getString(R.string.pl_made_by_you)).joinToString(" · ")
            textSize = 14f; typeface = Fonts.body(c); setTextColor(UiColors.muted(c))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        val accent = UiColors.accent(c)
        val on = if (ColorUtils.calculateContrast(0xFF1A1306.toInt(), accent) >= ColorUtils.calculateContrast(android.graphics.Color.WHITE, accent)) 0xFF1A1306.toInt() else android.graphics.Color.WHITE
        val btns = LinearLayout(c)
        listOf(Triple(R.string.pl_play_all, R.drawable.neon_play, true), Triple(R.string.pl_shuffle, R.drawable.neon_shuffle, false)).forEachIndexed { i, (label, icon, main) ->
            val b = FrameLayout(c).apply {
                background = Afterlight.shape(c, if (main) accent else android.graphics.Color.TRANSPARENT, 24, if (main) null else UiColors.line(c))
                isFocusable = true; setOnClickListener { if (main) playAll() else shuffle() }
            }
            b.addView(TextView(c).apply {
                setText(label); textSize = 15f; typeface = Fonts.body(c, if (main) 700 else 600)
                val col2 = if (main) on else UiColors.text(c)
                setTextColor(col2)
                setCompoundDrawablesRelative(c.getDrawable(icon)?.mutate()?.apply { setBounds(0, 0, dp(20), dp(20)); setTint(if (main) col2 else androidx.core.content.ContextCompat.getColor(c, R.color.neon_orange)) }, null, null, null)
                compoundDrawablePadding = dp(8)
            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            NeonIcons.greet(b)
            btns.addView(b, LinearLayout.LayoutParams(0, dp(48), 1f).apply { if (i == 1) marginStart = dp(10) })
        }
        col.addView(btns, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        return object : RecyclerView.ViewHolder(col) {}
    }
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {}
}
