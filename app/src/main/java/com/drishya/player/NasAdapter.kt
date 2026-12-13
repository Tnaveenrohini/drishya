package com.drishya.player

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView

/** PC / NAS page (design: "PC / NAS" artboard): saved servers, where you are, the folder, Add. */
internal class NasAdapter(
    private val servers: List<SmbServer>,
    private val current: SmbServer?,
    private val path: String,
    private val entries: List<NasEntry>?,
    private val openServer: (SmbServer) -> Unit,
    private val removeServer: (SmbServer) -> Unit,
    private val openCrumb: (String) -> Unit,
    private val add: () -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    class NasEntry(val name: String, val meta: String, val dir: Boolean, val audio: Boolean, val open: () -> Unit)

    override fun getItemCount() = 1
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val col = LinearLayout(parent.context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = RecyclerView.LayoutParams(-1, -2)
        }
        return object : RecyclerView.ViewHolder(col) {}
    }

    private fun dp(c: Context, n: Int) = Afterlight.dp(c, n)
    private fun text(c: Context, s: CharSequence, size: Float, color: Int, weight: Int = 400) = TextView(c).apply {
        text = s; textSize = size; setTextColor(color); typeface = Fonts.body(c, weight)
    }

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        val col = h.itemView as LinearLayout
        col.removeAllViews()
        val c = col.context
        val accent = UiColors.accent(c)
        val light = ColorUtils.blendARGB(accent, android.graphics.Color.WHITE, 0.35f)
        val textC = UiColors.text(c); val muted = UiColors.muted(c); val line = UiColors.line(c)
        val surf = UiColors.surface(c); val surf2 = UiColors.surface2(c)

        // saved servers
        if (servers.isNotEmpty()) {
            val card = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                background = Afterlight.shape(c, surf, 20, line); clipToOutline = true
            }
            servers.forEachIndexed { i, s ->
                val on = current?.id == s.id
                val row = LinearLayout(c).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(c, 14), 0, dp(c, 14), 0); minimumHeight = dp(c, 68)
                    isFocusable = true
                    setOnClickListener { openServer(s) }
                    setOnLongClickListener { removeServer(s); true }
                }
                row.addView(ImageView(c).apply {
                    setImageResource(R.drawable.ic_computer)
                    imageTintList = ColorStateList.valueOf(if (on) accent else textC)
                    setPadding(dp(c, 11), dp(c, 11), dp(c, 11), dp(c, 11))
                    background = Afterlight.shape(c, if (on) ColorUtils.setAlphaComponent(accent, 0x29) else surf2, 14)
                }, LinearLayout.LayoutParams(dp(c, 44), dp(c, 44)))
                val words = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
                words.addView(text(c, s.share.ifBlank { s.host }, 15f, textC, 600).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                words.addView(text(c, "\\\\${s.host}\\${s.share}", 12f, muted).apply {
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(c, 2) })
                row.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 14) })
                val state = if (on && entries != null) 0xFF6FD17E.toInt() else 0xFF8C8696.toInt()
                row.addView(View(c).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(state) } },
                    LinearLayout.LayoutParams(dp(c, 8), dp(c, 8)))
                row.addView(text(c, c.getString(if (on && entries != null) R.string.nas_online else if (on) R.string.connecting else R.string.nas_saved), 12f, state),
                    LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(c, 6) })
                card.addView(row)
                if (i < servers.size - 1) card.addView(View(c).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(-1, dp(c, 1)))
            }
            col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(c, 16), dp(c, 8), dp(c, 16), 0) })
        } else {
            col.addView(text(c, c.getString(R.string.nas_none), 14f, muted).apply { setPadding(dp(c, 20), dp(c, 8), dp(c, 20), 0) })
        }

        // breadcrumb + folder
        if (current != null) {
            val crumbs = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(c, 20), dp(c, 20), dp(c, 20), dp(c, 4)) }
            val parts = listOf(current.share.ifBlank { current.host }) + path.split('/').filter { it.isNotBlank() }
            parts.forEachIndexed { i, p ->
                if (i > 0) crumbs.addView(ImageView(c).apply {
                    setImageResource(R.drawable.ic_chev_right); imageTintList = ColorStateList.valueOf(muted)
                }, LinearLayout.LayoutParams(dp(c, 14), dp(c, 14)).apply { marginStart = dp(c, 6); marginEnd = dp(c, 6) })
                val last = i == parts.size - 1
                crumbs.addView(text(c, p, 13f, if (last) textC else muted, if (last) 600 else 400).apply {
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                    if (!last) {
                        isFocusable = true
                        val target = parts.drop(1).take(i).joinToString("/")
                        setOnClickListener { openCrumb(target) }
                    }
                })
            }
            col.addView(android.widget.HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(crumbs) })
            when {
                entries == null -> col.addView(text(c, c.getString(R.string.connecting), 14f, muted).apply { setPadding(dp(c, 20), dp(c, 12), dp(c, 20), 0) })
                entries.isEmpty() -> col.addView(text(c, c.getString(R.string.folder_empty), 14f, muted).apply { setPadding(dp(c, 20), dp(c, 12), dp(c, 20), 0) })
                else -> entries.forEach { e ->
                    val row = LinearLayout(c).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(c, 20), dp(c, 8), dp(c, 10), dp(c, 8))
                        isFocusable = true; setOnClickListener { e.open() }
                        background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, null)
                    }
                    row.addView(ImageView(c).apply {
                        setImageResource(if (e.dir) R.drawable.ic_folder else if (e.audio) R.drawable.ic_music else R.drawable.ic_play)
                        imageTintList = ColorStateList.valueOf(if (e.dir) light else textC)
                        setPadding(dp(c, 11), dp(c, 11), dp(c, 11), dp(c, 11))
                        background = Afterlight.shape(c, surf2, 12)
                    }, LinearLayout.LayoutParams(dp(c, 44), dp(c, 44)))
                    val words = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
                    words.addView(text(c, e.name, 15f, textC, 600).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
                    words.addView(text(c, e.meta, 12f, muted), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(c, 2) })
                    row.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 14) })
                    row.addView(ImageView(c).apply {
                        setImageResource(if (e.dir) R.drawable.ic_chev_right else R.drawable.ic_play)
                        imageTintList = ColorStateList.valueOf(if (e.dir) muted else accent)
                        setPadding(dp(c, 12), dp(c, 12), dp(c, 12), dp(c, 12))
                    }, LinearLayout.LayoutParams(dp(c, 44), dp(c, 44)))
                    col.addView(row, LinearLayout.LayoutParams(-1, -2))
                }
            }
        }

        // Add a shared folder
        val onAccent = if (ColorUtils.calculateContrast(0xFF1A1306.toInt(), accent) >= ColorUtils.calculateContrast(android.graphics.Color.WHITE, accent)) 0xFF1A1306.toInt() else android.graphics.Color.WHITE
        val addBtn = android.widget.FrameLayout(c).apply {
            background = Afterlight.shape(c, accent, 26)
            isFocusable = true; setOnClickListener { add() }
        }
        addBtn.addView(text(c, c.getString(R.string.nas_add), 15f, onAccent, 700).apply {
            setCompoundDrawablesRelative(c.getDrawable(R.drawable.ic_add)?.mutate()?.apply { setBounds(0, 0, dp(c, 18), dp(c, 18)); setTint(onAccent) }, null, null, null)
            compoundDrawablePadding = dp(c, 8); gravity = Gravity.CENTER
        }, android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        col.addView(addBtn, LinearLayout.LayoutParams(-1, dp(c, 52)).apply { setMargins(dp(c, 16), dp(c, 24), dp(c, 16), dp(c, 28)) })
    }
}
