package com.drishya.player

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.text.TextUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.bumptech.glide.Glide

/** The Downloads page as drawn in the design ("Downloads · New look"). */
internal object DownloadsLook {

    data class Item(
        val name: String, val progress: Int, val down: Long, val left: Long, val paused: Boolean,
        val ready: Uri?, val toggle: (() -> Unit)?, val torrent: Boolean, val peers: Int, val size: Long, val hash: String,
    )

    /** Words and icons drawn on a picture stay light in every theme. */
    private const val ON_PIC = 0xFFF6F1E7.toInt()

    private var TEXT = ON_PIC
    private var MUTED = 0xFFABA5B5.toInt()
    private var SURF = 0xFF1A1820.toInt()
    private var SURF2 = 0xFF26232E.toInt()
    private var LINE = 0xFF34303D.toInt()
    private var TRACK = 0xFF2A2731.toInt()
    private var BG = 0xFF0E0D12.toInt()
    private var CARD_END = 0xFF15131B.toInt()
    private var INNER = 0x8C0E0D12.toInt()

    /** Every part of the page calls this first, so the page is light in the light theme. */
    private fun theme(c: Context) {
        val light = UiColors.isLight(c)
        TEXT = if (light) UiColors.text(c) else ON_PIC
        MUTED = if (light) UiColors.muted(c) else 0xFFABA5B5.toInt()
        SURF = if (light) UiColors.surface(c) else 0xFF1A1820.toInt()
        SURF2 = if (light) UiColors.surface2(c) else 0xFF26232E.toInt()
        LINE = if (light) UiColors.line(c) else 0xFF34303D.toInt()
        TRACK = if (light) UiColors.surface2(c) else 0xFF2A2731.toInt()
        BG = if (light) UiColors.background(c) else 0xFF0E0D12.toInt()
        CARD_END = if (light) UiColors.surface(c) else 0xFF15131B.toInt()
        INNER = if (light) UiColors.surface2(c) else 0x8C0E0D12.toInt()
    }

    /** Which kind of address the add box takes: 0 link, 1 magnet, 2 .torrent file. */
    private var kind = 0
    private var showAllReady = false

    /** Total download speed, sampled each time the live card refreshes, for the little graph. */
    private val history = ArrayDeque<Float>()

    private fun dp(c: Context, n: Int) = Afterlight.dp(c, n)
    private fun accent(c: Context) = UiColors.accent(c)
    private fun on(c: Context) = UiColors.onAccent(c)
    private fun onAccent(c: Context): Int {
        val a = accent(c)
        return if (ColorUtils.calculateContrast(0xFF1A1306.toInt(), a) >= ColorUtils.calculateContrast(Color.WHITE, a)) 0xFF1A1306.toInt() else Color.WHITE
    }
    private fun tint(c: Context, alpha: Int) = ColorUtils.setAlphaComponent(accent(c), alpha)
    private fun light(c: Context) = ColorUtils.blendARGB(accent(c), Color.WHITE, 0.35f)

    private fun text(c: Context, value: CharSequence, size: Float, color: Int, weight: Int = 400) = TextView(c).apply {
        text = value; textSize = size; setTextColor(color)
        typeface = if (weight >= 800) Fonts.heading(c) else Fonts.body(c, weight)
    }

    private fun size(c: Context, bytes: Long) = Formatter.formatShortFileSize(c, bytes)

    private fun speed(c: Context, bytesPerSec: Long) = c.getString(R.string.fp_dl_speed, size(c, bytesPerSec))

    private fun quality(name: String): String? {
        val n = name.lowercase()
        return when {
            "2160p" in n || "4k" in n || "uhd" in n -> "4K"
            "1080p" in n -> "1080p"
            "720p" in n -> "720p"
            "480p" in n -> "480p"
            else -> null
        }
    }

    private fun ext(name: String) = name.substringAfterLast('.', "").takeIf { it.length in 2..4 && name.contains('.') }?.uppercase()

    private fun leftTime(item: Item): String? =
        if (item.down > 0 && item.left > 0) formatTime(item.left / item.down * 1000L) else null

    // ---------------------------------------------------------------- live speed card

    fun hero(c: Context, col: LinearLayout, items: List<Item>, open: () -> Unit) {
        theme(c)
        val running = items.filter { it.ready == null }
        if (running.isEmpty()) return
        val active = running.filter { !it.paused }
        val total = active.sumOf { it.down }
        history.addLast(total.toFloat()); while (history.size > 16) history.removeFirst()

        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(c, 16), dp(c, 16), dp(c, 16), dp(c, 16))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(if (UiColors.isLight(c)) ColorUtils.blendARGB(SURF, accent(c), .16f) else tint(c, 0x40), SURF, CARD_END)).apply {
                cornerRadius = dp(c, 24).toFloat(); setStroke(dp(c, 1), tint(c, 0x40))
            }
            isClickable = true; isFocusable = true
            setOnClickListener { open() }
        }
        val top = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        val words = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val live = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        live.addView(View(c).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(accent(c)); setStroke(dp(c, 4), tint(c, 0x40))
            }
        }, LinearLayout.LayoutParams(dp(c, 16), dp(c, 16)))
        live.addView(text(c, when {
            active.isNotEmpty() -> c.getString(R.string.fp_dl_live, active.size)
            else -> c.getString(R.string.fp_dl_all_paused)
        }, 12f, accent(c), 600), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(c, 4) })
        words.addView(live)
        words.addView(text(c, size(c, total) + "/s", 34f, TEXT, 800).apply {
            letterSpacing = -.02f; includeFontPadding = false
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(c, 6) })
        val wanted = running.sumOf { it.left }
        val eta = if (total > 0 && wanted > 0) formatTime(wanted / total * 1000L) else null
        words.addView(text(c, when {
            active.isEmpty() -> c.getString(R.string.fp_dl_paused_sub)
            eta != null -> c.getString(R.string.fp_dl_left_eta, size(c, wanted), eta)
            else -> c.getString(R.string.fp_dl_left, size(c, wanted))
        }, 13f, MUTED), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(c, 3) })
        top.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(Ring(c, running.map { it.progress }.average().toInt(), accent(c)), LinearLayout.LayoutParams(dp(c, 84), dp(c, 84)).apply { marginStart = dp(c, 14) })
        card.addView(top)
        if (active.isNotEmpty()) card.addView(Spark(c, history.toList(), accent(c)), LinearLayout.LayoutParams(-1, dp(c, 34)).apply { topMargin = dp(c, 10) })

        col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 8) })
    }

    /** Link, magnet, file: the colours of their little icons. */
    private val KIND_COLOURS = intArrayOf(R.color.neon_yellow, R.color.neon_pink, R.color.neon_cyan)

    /** The way into the Downloader (torrents, search, links). */
    fun openRow(c: Context, col: LinearLayout, open: () -> Unit) {
        theme(c)
        val row = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(c, 14), dp(c, 13), dp(c, 14), dp(c, 13)); background = Neo.card(c)
            isFocusable = true; setOnClickListener { open() }
        }
        Neo.ripple(row, 24)
        row.addView(Neo.tile(c, R.drawable.ic_popcorn, Neo.colour(c, R.color.neon_cyan), 11), LinearLayout.LayoutParams(dp(c, 46), dp(c, 46)))
        val words = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        words.addView(Neo.text(c, c.getString(R.string.fp_dl_open), 15f, TEXT, 600))
        words.addView(Neo.text(c, c.getString(R.string.fp_dl_open_sub), 13f, MUTED), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 3) })
        row.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 13) })
        row.addView(ImageView(c).apply { setImageResource(R.drawable.ic_chev_right); imageTintList = ColorStateList.valueOf(MUTED) }, LinearLayout.LayoutParams(dp(c, 18), dp(c, 18)))
        col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, if (col.childCount > 0) 20 else 6) })
    }

    // ---------------------------------------------------------------- add box

    fun addBox(c: Context, col: LinearLayout, submit: (String) -> Unit, openQueue: () -> Unit) {
        theme(c)
        col.setPadding(dp(c, 14), dp(c, 14), dp(c, 14), dp(c, 14))
        col.background = Neo.card(c)
        val field = EditText(c)
        val goIcon = ImageView(c)
        col.addView(text(c, c.getString(R.string.fp_dl_add), 17f, TEXT, 800), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(c, 12) })
        val chips = LinearLayout(c)
        fun paint() {
            for (i in 0 until chips.childCount) {
                val on = i == kind
                (chips.getChildAt(i) as TextView).apply {
                    setTextColor(if (on) accent(c) else TEXT)
                    compoundDrawableTintList = ColorStateList.valueOf(if (on) accent(c) else Neo.colour(c, KIND_COLOURS[i]))
                    background = Afterlight.shape(c, if (on) tint(c, 0x29) else Color.TRANSPARENT, 12, if (on) accent(c) else LINE)
                }
            }
            val hint = c.getString(listOf(R.string.fp_dl_hint_link, R.string.fp_dl_hint_magnet, R.string.fp_dl_hint_file)[kind])
            field.hint = hint
            // Large phone letters: the hint shrinks to fit the box instead of losing its last words.
            field.post {
                val room = field.width - field.paddingLeft - field.paddingRight
                val wide = field.paint.measureText(hint)
                if (room > 0 && wide > room) field.hint = android.text.SpannableString(hint).apply {
                    setSpan(android.text.style.RelativeSizeSpan((room / wide * .97f).coerceAtLeast(.6f)), 0, length, 0)
                }
            }
            field.isEnabled = kind != 2
            goIcon.setImageResource(if (kind == 2) R.drawable.ic_folder else R.drawable.ic_down_small)
            goIcon.contentDescription = c.getString(if (kind == 2) R.string.fp_dl_choose_file else R.string.fp_dl_go)
        }
        if (!RemoteSwitches.linkDownloader() && kind == 0) kind = 1
        if (!RemoteSwitches.torrent() && kind != 0) kind = 0
        listOf(R.string.fp_dl_link to R.drawable.ic_link, R.string.fp_dl_kind_magnet to R.drawable.ic_magnet,
            R.string.fp_dl_kind_file to R.drawable.ic_file_add).forEachIndexed { i, (label, icon) ->
            val allowed = if (i == 0) RemoteSwitches.linkDownloader() else RemoteSwitches.torrent()
            chips.addView(text(c, c.getString(label), 13f, TEXT, 600).apply {
                gravity = Gravity.CENTER_VERTICAL; maxLines = 1
                // Longer words (Tamil) get smaller instead of being cut.
                setAutoSizeTextTypeUniformWithConfiguration(8, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                setCompoundDrawablesRelative(c.getDrawable(icon)?.mutate()?.apply {
                    setBounds(0, 0, dp(c, 15), dp(c, 15))
                }, null, null, null)
                compoundDrawablePadding = dp(c, 5)
                setPadding(dp(c, 8), 0, dp(c, 8), 0)
                isFocusable = true
                visibility = if (allowed) View.VISIBLE else View.GONE
                setOnClickListener { kind = i; paint() }
            }, LinearLayout.LayoutParams(0, dp(c, 46), 1f).apply { if (i > 0) marginStart = dp(c, 8) })
        }
        chips.isBaselineAligned = false
        col.addView(chips)
        val box = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(c, 12), 0, dp(c, 6), 0)
            background = Afterlight.shape(c, BG, 14, LINE)
        }
        field.apply {
            textSize = 15f; typeface = Fonts.body(c); setTextColor(TEXT); setHintTextColor(MUTED)
            background = null; maxLines = 1; isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            // The keyboard's own button does what the round button does. Without an action of its own
            // Android looks for the next box to jump to, finds none that can take it, and the app closes.
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, _, e ->
                if (e == null || e.action == android.view.KeyEvent.ACTION_DOWN) goIcon.performClick()
                true
            }
        }
        box.addView(field, LinearLayout.LayoutParams(0, dp(c, 46), 1f))
        box.addView(text(c, c.getString(R.string.fp_dl_paste), 13f, TEXT, 600).apply {
            gravity = Gravity.CENTER
            setPadding(dp(c, 12), 0, dp(c, 12), 0)
            background = Afterlight.shape(c, SURF2, 10, LINE)
            isFocusable = true
            setOnClickListener {
                val clip = c.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip
                clip?.getItemAt(0)?.coerceToText(c)?.toString()?.trim()?.let { t ->
                    field.setText(t)
                    if (t.startsWith("magnet:")) { kind = 1; paint() } else if (kind == 2) { kind = 0; paint() }
                }
            }
        }, LinearLayout.LayoutParams(-2, dp(c, 36)))
        goIcon.apply {
            imageTintList = ColorStateList.valueOf(onAccent(c)); setPadding(dp(c, 14), dp(c, 14), dp(c, 14), dp(c, 14))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(accent(c)) }
            isFocusable = true
            setOnClickListener {
                if (kind == 2) { openQueue(); return@setOnClickListener }
                val t = field.text.toString().trim()
                if (t.isNotEmpty()) { submit(t); field.setText("") }
            }
        }
        val line = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        line.addView(box, LinearLayout.LayoutParams(0, dp(c, 50), 1f))
        line.addView(goIcon, LinearLayout.LayoutParams(dp(c, 50), dp(c, 50)).apply { marginStart = dp(c, 9) })
        col.addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 10) })
        paint()
    }

    // ---------------------------------------------------------------- sections

    private fun section(c: Context, col: LinearLayout, title: String, count: Int, more: String? = null, onMore: (() -> Unit)? = null) {
        val row = LinearLayout(c).apply {
            gravity = Gravity.BOTTOM
            setPadding(dp(c, 4), dp(c, 22), dp(c, 4), dp(c, 10))
        }
        row.addView(text(c, title, 19f, TEXT, 800), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(text(c, if (more != null) more else count.toString(), 13f, if (more != null) accent(c) else MUTED, 600).apply {
            if (more != null) { isFocusable = true; setOnClickListener { onMore?.invoke() } }
        })
        col.addView(row, LinearLayout.LayoutParams(-1, -2))
    }

    fun inProgress(c: Context, col: LinearLayout, items: List<Item>, openQueue: () -> Unit, openLinks: () -> Unit, watch: (String) -> Unit) {
        theme(c)
        section(c, col, c.getString(R.string.fp_dl_in_progress_title), items.size)
        if (items.isEmpty()) {
            col.addView(text(c, c.getString(R.string.fp_dl_none_running), 13f, MUTED).apply {
                setPadding(dp(c, 4), 0, dp(c, 4), dp(c, 4))
            })
            return
        }
        items.forEachIndexed { i, item ->
            val card = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(c, 12), dp(c, 12), dp(c, 12), dp(c, 12))
                background = Afterlight.shape(c, SURF, 20, LINE)
                isFocusable = true
                setOnClickListener { if (item.torrent) openQueue() else openLinks() }
            }
            val top = LinearLayout(c)
            val thumb = FrameLayout(c).apply {
                background = Afterlight.shape(c, listOf(0xFF3B2D4A, 0xFF1F3A3A, 0xFF40261C, 0xFF2A3040)[i % 4].toInt(), 12)
                clipToOutline = true
            }
            thumb.addView(Hills(c, listOf(0xFF231A2E, 0xFF122525, 0xFF2A1710, 0xFF171C28)[i % 4].toInt()), FrameLayout.LayoutParams(-1, -1))
            val tag = if (item.torrent) null else DownloadTags.get(c, item.name)
            (tag?.second ?: quality(item.name))?.let { q ->
                // Quality on the thumbnail, in the app colour (design: "1080p" chip, bottom left).
                thumb.addView(text(c, q, 11f, on(c), 800).apply {
                    setPadding(dp(c, 6), dp(c, 1), dp(c, 6), dp(c, 1))
                    background = Afterlight.shape(c, accent(c), 6)
                }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(c, 5), 0, 0, dp(c, 5)) })
            }
            thumb.addView(ImageView(c).apply {
                setImageResource(R.drawable.ic_down_small); imageTintList = ColorStateList.valueOf(ON_PIC)
                setPadding(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4))
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xC70E0D12.toInt()) }
            }, FrameLayout.LayoutParams(dp(c, 22), dp(c, 22), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(c, 5), dp(c, 5)) })
            top.addView(thumb, LinearLayout.LayoutParams(dp(c, 104), dp(c, 64)))
            val words = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            words.addView(text(c, item.name, 15f, TEXT, 600).apply {
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.1f)
            })
            val meta = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
            if (tag != null) {
                // Where it came from: "● Instagram"
                meta.addView(LinearLayout(c).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(c, 8), dp(c, 2), dp(c, 8), dp(c, 2))
                    background = Afterlight.shape(c, SURF2, 10, LINE)
                    addView(android.view.View(c).apply {
                        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(DownloadTags.colour(tag.first)) }
                    }, LinearLayout.LayoutParams(dp(c, 7), dp(c, 7)))
                    addView(text(c, tag.first, 11f, TEXT, 700).apply { setPadding(dp(c, 5), 0, 0, 0) })
                })
            } else meta.addView(text(c, c.getString(if (item.torrent) R.string.afterlight_torrent else R.string.fp_dl_link), 11f, accent(c), 700).apply {
                setPadding(dp(c, 6), dp(c, 1), dp(c, 6), dp(c, 1))
                background = Afterlight.shape(c, tint(c, 0x24), 6)
            })
            val parts = listOfNotNull(ext(item.name), item.size.takeIf { it > 0 }?.let { size(c, it) })
            if (parts.isNotEmpty()) meta.addView(text(c, parts.joinToString(" · "), 12f, MUTED).apply { maxLines = 1 },
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(c, 6) })
            words.addView(meta, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(c, 4) })
            top.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 12) })
            card.addView(top)

            card.addView(ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100; progress = item.progress
                progressDrawable = bar(c, item.paused)
            }, LinearLayout.LayoutParams(-1, dp(c, 8)).apply { topMargin = dp(c, 12) })

            val foot = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
            val status = listOfNotNull(
                if (item.paused) c.getString(R.string.fp_dl_paused) else item.down.takeIf { it > 0 }?.let { speed(c, it) },
                if (!item.paused && item.torrent && item.peers > 0) c.resources.getQuantityString(R.plurals.fp_dl_peer_count, item.peers, item.peers) else null,
                if (!item.paused) leftTime(item)?.let { c.getString(R.string.fp_dl_time_left, it) } else null,
            ).joinToString(" · ")
            foot.addView(TextView(c).apply {
                text = android.text.SpannableStringBuilder("${item.progress}%").apply {
                    setSpan(android.text.style.ForegroundColorSpan(TEXT), 0, length, 0)
                    setSpan(android.text.style.AbsoluteSizeSpan(13, true), 0, length, 0)
                    setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, length, 0)
                    if (status.isNotEmpty()) append(" · $status")
                }
                textSize = 12f; typeface = Fonts.body(c); setTextColor(MUTED)
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (item.torrent && item.hash.isNotEmpty() && !item.paused) {
                foot.addView(text(c, c.getString(R.string.fp_dl_watch_now), 12f, accent(c), 700).apply {
                    gravity = Gravity.CENTER
                    setCompoundDrawablesRelative(c.getDrawable(R.drawable.ic_play)?.mutate()?.apply {
                        setBounds(0, 0, dp(c, 12), dp(c, 12)); setTint(accent(c))
                    }, null, null, null)
                    compoundDrawablePadding = dp(c, 4)
                    setPadding(dp(c, 12), 0, dp(c, 12), 0)
                    background = Afterlight.shape(c, tint(c, 0x1A), 17, tint(c, 0x40))
                    isFocusable = true
                    setOnClickListener { watch(item.hash) }
                }, LinearLayout.LayoutParams(-2, dp(c, 34)).apply { marginStart = dp(c, 8) })
            }
            item.toggle?.let { toggle ->
                foot.addView(ImageView(c).apply {
                    setImageResource(if (item.paused) R.drawable.ic_play else R.drawable.ic_pause)
                    contentDescription = c.getString(if (item.paused) R.string.resume else R.string.afterlight_pause)
                    imageTintList = ColorStateList.valueOf(TEXT)
                    setPadding(dp(c, 9), dp(c, 9), dp(c, 9), dp(c, 9))
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(SURF2) }
                    isFocusable = true
                    setOnClickListener { toggle() }
                }, LinearLayout.LayoutParams(dp(c, 34), dp(c, 34)).apply { marginStart = dp(c, 8) })
            }
            card.addView(foot, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 10) })
            col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(c, 10) })
        }
    }

    private fun bar(c: Context, paused: Boolean): LayerDrawable {
        val r = dp(c, 4).toFloat()
        val track = GradientDrawable().apply { setColor(TRACK); cornerRadius = r }
        val fill = if (paused) GradientDrawable().apply { setColor(0xFF6E6879.toInt()); cornerRadius = r }
        else GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(light(c), accent(c))).apply { cornerRadius = r }
        return LayerDrawable(arrayOf(track, ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL))).apply {
            setId(0, android.R.id.background); setId(1, android.R.id.progress)
        }
    }

    fun ready(c: Context, col: LinearLayout, items: List<Item>, play: (Uri) -> Unit, redraw: () -> Unit) {
        theme(c)
        val more = if (items.size > 4) c.getString(if (showAllReady) R.string.fp_dl_show_less else R.string.fp_dl_see_all) else null
        section(c, col, c.getString(R.string.fp_dl_ready), items.size, more) {
            showAllReady = !showAllReady
            redraw()
        }
        if (items.isEmpty()) {
            col.addView(text(c, c.getString(R.string.fp_dl_none_done), 13f, MUTED).apply { setPadding(dp(c, 4), 0, dp(c, 4), 0) })
            return
        }
        val shown = if (showAllReady) items else items.take(4)
        shown.chunked(2).forEachIndexed { r, pair ->
            val row = LinearLayout(c)
            pair.forEachIndexed { i, item ->
                row.addView(tile(c, item, r * 2 + i, play), LinearLayout.LayoutParams(0, -2, 1f).apply { if (i == 1) marginStart = dp(c, 12) })
            }
            if (pair.size == 1) row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(c, 12) })
            col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { if (r > 0) topMargin = dp(c, 12) })
        }
    }

    private fun tile(c: Context, item: Item, i: Int, play: (Uri) -> Unit): View {
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            setOnClickListener { item.ready?.let(play) }
        }
        val pic = FrameLayout(c).apply {
            background = Afterlight.shape(c, listOf(0xFF40261C, 0xFF1E3326, 0xFF2E2540, 0xFF2B2B33)[i % 4].toInt(), 14)
            clipToOutline = true
        }
        pic.addView(Hills(c, listOf(0xFF2A1710, 0xFF132118, 0xFF1C1629, 0xFF1A1A20)[i % 4].toInt()), FrameLayout.LayoutParams(-1, -1))
        val img = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        pic.addView(img, FrameLayout.LayoutParams(-1, -1))
        item.ready?.let { runCatching { Glide.with(img).load(it).centerCrop().into(img) } }
        val fresh = item.ready?.path?.let { java.io.File(it) }?.takeIf { it.exists() }
            ?.let { System.currentTimeMillis() - it.lastModified() < 24 * 3600_000L } == true
        if (fresh) pic.addView(text(c, c.getString(R.string.fp_dl_new), 11f, onAccent(c), 800).apply {
            typeface = Fonts.body(c, 700)
            setPadding(dp(c, 6), dp(c, 1), dp(c, 6), dp(c, 1))
            background = Afterlight.shape(c, accent(c), 6)
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(c, 7), dp(c, 7), 0, 0) })
        pic.addView(ImageView(c).apply {
            setImageResource(R.drawable.ic_play); imageTintList = ColorStateList.valueOf(ON_PIC)
            setPadding(dp(c, 11), dp(c, 11), dp(c, 11), dp(c, 11))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x990E0D12.toInt()); setStroke(dp(c, 1), 0x40FFFFFF) }
        }, FrameLayout.LayoutParams(dp(c, 38), dp(c, 38), Gravity.CENTER))
        box.addView(pic, LinearLayout.LayoutParams(-1, dp(c, 100)))
        box.addView(text(c, item.name.substringBeforeLast('.').ifBlank { item.name }, 14f, TEXT, 600).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 6) })
        val meta = listOfNotNull(quality(item.name), ext(item.name), item.size.takeIf { it > 0 }?.let { size(c, it) }).joinToString(" · ")
        if (meta.isNotEmpty()) box.addView(text(c, meta, 12f, MUTED), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 3) })
        return box
    }

    /** Nothing here yet (design: Idea 4): a drawing and one line. */
    fun empty(c: Context, col: LinearLayout) {
        theme(c)
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, dp(c, 26), 0, dp(c, 8)) }
        box.addView(ImageView(c).apply { setImageResource(R.drawable.art_empty_downloads) }, LinearLayout.LayoutParams(dp(c, 200), dp(c, 155)))
        box.addView(TextView(c).apply {
            setText(R.string.fp_dl_empty_title); textSize = 20f; typeface = Fonts.heading(c); setTextColor(TEXT); gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(c, 14) })
        box.addView(text(c, c.getString(R.string.fp_dl_empty_sub), 13f, MUTED).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.3f) },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(c, 6) })
        col.addView(box, LinearLayout.LayoutParams(-1, -2))
    }

    // ---------------------------------------------------------------- storage

    fun storage(c: Context, col: LinearLayout, ours: Long) {
        theme(c)
        val st = runCatching { StatFs(Environment.getExternalStorageDirectory().path) }.getOrNull() ?: return
        val total = st.totalBytes.coerceAtLeast(1L)
        val free = st.availableBytes
        val other = (total - free - ours).coerceAtLeast(0L)
        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12))
            background = Neo.card(c)
        }
        val head = LinearLayout(c)
        head.addView(text(c, c.getString(R.string.fp_dl_storage), 13f, TEXT, 600), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(text(c, c.getString(R.string.fp_dl_free_of, size(c, free), size(c, total)), 13f, MUTED))
        card.addView(head)
        val bar = LinearLayout(c).apply { background = Afterlight.shape(c, TRACK, 4); clipToOutline = true }
        bar.addView(View(c).apply { setBackgroundColor(accent(c)) }, LinearLayout.LayoutParams(0, -1, (ours.toFloat() / total).coerceAtLeast(0.01f)))
        bar.addView(View(c).apply { setBackgroundColor(0xFF5A5566.toInt()) }, LinearLayout.LayoutParams(0, -1, other.toFloat() / total))
        bar.addView(View(c), LinearLayout.LayoutParams(0, -1, free.toFloat() / total))
        card.addView(bar, LinearLayout.LayoutParams(-1, dp(c, 8)).apply { topMargin = dp(c, 8) })
        val legend = LinearLayout(c)
        listOf(accent(c) to c.getString(R.string.fp_dl_ours, size(c, ours)), 0xFF5A5566.toInt() to c.getString(R.string.fp_dl_other, size(c, other)))
            .forEachIndexed { i, (color, label) ->
                legend.addView(View(c).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) } },
                    LinearLayout.LayoutParams(dp(c, 8), dp(c, 8)).apply { gravity = Gravity.CENTER_VERTICAL; if (i > 0) marginStart = dp(c, 14) })
                legend.addView(text(c, label, 12f, MUTED), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(c, 5) })
            }
        card.addView(legend, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 8) })
        col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 12); bottomMargin = dp(c, 16) })
    }

    // ---------------------------------------------------------------- small drawn pieces

    /** Progress ring with the percentage in the middle (design: 84dp, 8dp stroke). */
    private class Ring(c: Context, private val pct: Int, private val color: Int) : View(c) {
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; this.color = TRACK }
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; this.color = this@Ring.color }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = TEXT; textAlign = Paint.Align.CENTER; typeface = Fonts.heading(c)
        }
        override fun onDraw(canvas: Canvas) {
            val s = width.coerceAtMost(height).toFloat()
            val stroke = s * 8f / 84f
            track.strokeWidth = stroke; arc.strokeWidth = stroke
            val r = RectF(stroke / 2, stroke / 2, s - stroke / 2, s - stroke / 2)
            canvas.drawArc(r, 0f, 360f, false, track)
            if (pct > 0) canvas.drawArc(r, -90f, 360f * pct.coerceIn(0, 100) / 100f, false, arc)
            label.textSize = s * 17f / 84f
            canvas.drawText("$pct%", s / 2, s / 2 - (label.descent() + label.ascent()) / 2, label)
        }
    }

    /** Speed over the last few refreshes, as a filled line. */
    private class Spark(c: Context, private val points: List<Float>, private val color: Int) : View(c) {
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = Afterlight.dp(c, 2).toFloat(); strokeJoin = Paint.Join.ROUND; this.color = this@Spark.color
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val data = if (points.size < 2) List(2) { points.firstOrNull() ?: 0f } else points
            val max = (data.maxOrNull() ?: 0f).coerceAtLeast(1f)
            val path = Path()
            data.forEachIndexed { i, v ->
                val x = w * i / (data.size - 1)
                val y = h - 4f - (h - 8f) * (v / max)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            val area = Path(path).apply { lineTo(w, h); lineTo(0f, h); close() }
            fill.shader = LinearGradient(0f, 0f, 0f, h, ColorUtils.setAlphaComponent(color, 0x73), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            canvas.drawPath(area, fill)
            canvas.drawPath(path, line)
        }
    }

    /** The design's placeholder landscape behind thumbnails. */
    private class Hills(c: Context, private val color: Int) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@Hills.color }
        private val sun = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xB3F5B83D.toInt() }
        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            canvas.drawCircle(w * .73f, h * .28f, h * .14f, sun)
            canvas.drawPath(Path().apply {
                moveTo(0f, h * .78f); lineTo(w * .25f, h * .53f); lineTo(w * .46f, h * .69f)
                lineTo(w * .71f, h * .44f); lineTo(w, h * .66f); lineTo(w, h); lineTo(0f, h); close()
            }, p)
        }
    }
}
