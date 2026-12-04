package com.drishya.player

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.roundToInt

internal data class CommandFolder(val name: String, val subtitle: String, val open: () -> Unit)

/** Real folder shortcuts. Horizontal scrolling keeps full tap targets on small screens. */
internal class CommandFolderAdapter(private val folders: List<CommandFolder>) :
    RecyclerView.Adapter<CommandFolderAdapter.Holder>() {

    class Holder(val scroll: HorizontalScrollView, val row: LinearLayout) : RecyclerView.ViewHolder(scroll)

    override fun getItemCount() = if (folders.isEmpty()) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val c = parent.context
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(c.dp(16), c.dp(2), c.dp(16), c.dp(12))
        }
        val scroll = HorizontalScrollView(c).apply {
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            isHorizontalScrollBarEnabled = false
            addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return Holder(scroll, row)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val c = holder.row.context
        holder.row.removeAllViews()
        for ((index, folder) in folders.withIndex()) {
            val tile = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = c.dp(84)
                setPadding(c.dp(11), c.dp(9), c.dp(11), c.dp(9))
                setBackgroundResource(R.drawable.bg_command_tile)
                val a = c.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
                foreground = a.getDrawable(0)
                a.recycle()
                isFocusable = true
                contentDescription = "${folder.name}, ${folder.subtitle}"
                setOnClickListener { folder.open() }
            }
            val icon = ImageView(c).apply {
                setImageResource(R.drawable.ic_folder)
                imageTintList = ColorStateList.valueOf(UiColors.accent(c))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            tile.addView(icon, LinearLayout.LayoutParams(c.dp(23), c.dp(23)))
            tile.addView(label(c, folder.name, true).apply { setPadding(0, c.dp(4), 0, 0) })
            tile.addView(label(c, folder.subtitle, false))
            holder.row.addView(tile, LinearLayout.LayoutParams(c.dp(112), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (index > 0) marginStart = c.dp(8)
            })
        }
    }

    private fun label(c: Context, value: String, bold: Boolean) = TextView(c).apply {
        text = value
        textSize = if (bold) 13f else 12f
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        if (bold) setTypeface(null, Typeface.BOLD)
        setTextColor(if (bold) UiColors.text(c) else UiColors.muted(c))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun Context.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
}

/** Network shortcuts are distinct from the saved-server list and launch the existing screens. */
internal class CommandActionAdapter(private val actions: List<Row>) :
    RecyclerView.Adapter<CommandActionAdapter.Holder>() {
    class Holder(val row: LinearLayout) : RecyclerView.ViewHolder(row)
    override fun getItemCount() = (actions.size + 1) / 2

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val c = parent.context
        return Holder(LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setPadding(c.dp(16), c.dp(4), c.dp(16), c.dp(4))
        })
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val c = holder.row.context
        holder.row.removeAllViews()
        repeat(2) { col ->
            val p = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (col > 0) marginStart = c.dp(8)
            }
            val action = actions.getOrNull(position * 2 + col)
            if (action == null) holder.row.addView(View(c), p)
            else {
                val tile = LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.bg_command_tile)
                    setPadding(c.dp(13), c.dp(10), c.dp(13), c.dp(10))
                    minimumHeight = c.dp(96)
                    val a = c.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
                    foreground = a.getDrawable(0)
                    a.recycle()
                    isFocusable = true
                    setOnClickListener { action.onClick() }
                    contentDescription = listOf(action.name, action.sub).filter { it.isNotBlank() }.joinToString(", ")
                }
                tile.addView(ImageView(c).apply {
                    setImageResource(action.icon)
                    imageTintList = ColorStateList.valueOf(UiColors.accent(c))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(c.dp(23), c.dp(23)))
                tile.addView(TextView(c).apply {
                    text = action.name
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(UiColors.text(c))
                    setPadding(0, c.dp(5), 0, 0)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
                if (action.sub.isNotBlank()) tile.addView(TextView(c).apply {
                    text = action.sub
                    textSize = 12f
                    setTextColor(UiColors.muted(c))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
                holder.row.addView(tile, p)
            }
        }
    }

    private fun Context.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
}
