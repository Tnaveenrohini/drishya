package com.drishya.player

import android.graphics.Typeface
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/** Shared Home/search/All videos filter bar. */
internal class VideoFilterBarAdapter(
    private val filters: VideoSearchFilters,
    private val onToggle: (VideoFilterChip) -> Unit,
) : RecyclerView.Adapter<VideoFilterBarAdapter.Holder>() {
    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val row: LinearLayout = view.findViewById(R.id.chips_row)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_chips, parent, false))

    override fun getItemCount() = 1

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val context = holder.row.context
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density + .5f).toInt()
        holder.row.removeAllViews()
        VideoFilterChip.values().forEach { filter ->
            val active = filters.selected(filter)
            val chip = TextView(context).apply {
                text = when (filter) {
                    VideoFilterChip.ALL -> context.getString(R.string.tab_home)
                    VideoFilterChip.UNWATCHED -> context.getString(R.string.command_unwatched)
                    else -> filter.quality
                }
                textSize = 13f
                gravity = Gravity.CENTER
                maxLines = 1
                isSelected = active
                isFocusable = true
                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (active) UiColors.accent(context) else UiColors.text(context))
                background = Afterlight.shape(context, android.graphics.Color.TRANSPARENT, 30,
                    if (active) UiColors.accent(context) else UiColors.line(context))
                setPadding(dp(12), 0, dp(12), 0)
                minWidth = dp(48)
                setOnClickListener { onToggle(filter) }
            }
            holder.row.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)
            ).apply { marginEnd = dp(6) })
        }
    }
}
