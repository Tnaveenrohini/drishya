package com.drishya.player

import android.app.Dialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** "Status clip or GIF": pick the start and the length, then share a short video or an animated GIF. */
@OptIn(UnstableApi::class)
internal object ClipMaker {
    private const val STATUS_SHORT_SIDE = 720
    private const val STATUS_BITRATE = 2_500_000
    private const val GIF_LONG_SIDE = 360
    private const val GIF_FPS = 8
    private val STATUS_SECONDS = listOf(15, 30, 60)
    private val GIF_SECONDS = listOf(2, 4, 6)

    fun open(a: AppCompatActivity, v: Video) {
        val dp = { n: Int -> Afterlight.dp(a, n) }
        val ink = UiColors.text(a)
        val muted = UiColors.muted(a)
        val io = Executors.newSingleThreadExecutor()
        val main = Handler(Looper.getMainLooper())
        val closed = AtomicBoolean(false)
        val total = v.durationMs.coerceAtLeast(1_000L)
        var gif = false
        var pick = 1
        var start = 0L
        val dialog = Dialog(a)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val pane = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = Afterlight.shape(a, UiColors.surface(a), 24, UiColors.line(a))
        }
        fun text(size: Float, color: Int, weight: Int = 400) = TextView(a).apply { textSize = size; setTextColor(color); typeface = Fonts.body(a, weight) }
        pane.addView(text(20f, ink).apply { typeface = Fonts.heading(a); setText(R.string.clip_title) })
        val frame = ImageView(a).apply { scaleType = ImageView.ScaleType.FIT_CENTER; contentDescription = a.getString(R.string.clip_preview) }
        pane.addView(FrameLayout(a).apply {
            background = Afterlight.shape(a, Color.BLACK, 14); clipToOutline = true; addView(frame, FrameLayout.LayoutParams(-1, -1))
        }, LinearLayout.LayoutParams(-1, dp(170)).apply { topMargin = dp(12) })
        val range = text(14f, ink, 600)
        pane.addView(range, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        val seek = SeekBar(a).apply { max = 1000; contentDescription = a.getString(R.string.clip_start) }
        pane.addView(seek, LinearLayout.LayoutParams(-1, dp(44)))
        val kinds = LinearLayout(a)
        val lengths = LinearLayout(a)
        pane.addView(kinds, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(6) })
        pane.addView(lengths, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
        val note = text(12.5f, muted)
        pane.addView(note, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        val make = text(16f, UiColors.onAccent(a), 700).apply {
            gravity = Gravity.CENTER; setText(R.string.clip_make); isFocusable = true; minHeight = dp(50)
            background = Afterlight.shape(a, UiColors.accent(a), 25)
        }
        pane.addView(make, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        fun seconds() = (if (gif) GIF_SECONDS else STATUS_SECONDS)[pick]
        fun length() = (seconds() * 1000L).coerceAtMost(total)
        fun showRange() {
            start = start.coerceIn(0L, (total - length()).coerceAtLeast(0L))
            range.text = a.getString(R.string.clip_range, formatTime(start), formatTime(start + length()))
        }
        var wanted = -1L
        fun showFrame() {
            wanted = start
            val at = start
            io.execute {
                if (closed.get() || wanted != at) return@execute
                val bmp = grab(a, v.uri, at)
                main.post { if (!closed.get() && wanted == at) frame.setImageBitmap(bmp) }
            }
        }
        fun chip(label: String, on: Boolean, act: () -> Unit) = text(14f, if (on) UiColors.onAccent(a) else ink, 600).apply {
            text = label; gravity = Gravity.CENTER; isFocusable = true; isSelected = on; maxLines = 1
            background = if (on) Afterlight.shape(a, UiColors.accent(a), 22) else Afterlight.shape(a, Color.TRANSPARENT, 22, UiColors.line(a))
            setOnClickListener { act() }
        }
        fun fill(row: LinearLayout, chips: List<View>) {
            row.removeAllViews()
            chips.forEachIndexed { i, c -> row.addView(c, LinearLayout.LayoutParams(0, -1, 1f).apply { if (i > 0) marginStart = dp(8) }) }
        }
        fun refresh() {
            fill(kinds, listOf(
                chip(a.getString(R.string.clip_status), !gif) { gif = false; refresh() },
                chip("GIF", gif) { gif = true; refresh() },
            ))
            fill(lengths, (if (gif) GIF_SECONDS else STATUS_SECONDS).mapIndexed { i, s ->
                chip(a.getString(R.string.clip_seconds, s), i == pick) { pick = i; refresh() }
            })
            note.setText(if (gif) R.string.clip_note_gif else R.string.clip_note_status)
            showRange()
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) {
                if (!user) return
                start = (total - length()).coerceAtLeast(0L) * p / 1000
                showRange(); showFrame()
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        make.setOnClickListener {
            val (from, len) = start to length()
            dialog.dismiss()
            if (gif) makeGif(a, v, from, len) else makeStatus(a, v, from, len)
        }
        dialog.setOnDismissListener { closed.set(true); io.shutdown() }
        dialog.setContentView(ScrollView(a).apply { addView(pane) })
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(minOf(a.resources.displayMetrics.widthPixels - dp(32), dp(440)), -2)
        }
        refresh()
        showFrame()
        dialog.show()
    }

    private inline fun <T> reading(a: AppCompatActivity, uri: Uri, use: (MediaMetadataRetriever) -> T): T? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(a.applicationContext, uri)
            use(r)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { r.release() }
        }
    }

    /** Picture size as it is shown, after rotation. */
    private fun shownSize(r: MediaMetadataRetriever): Pair<Int, Int>? {
        val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return null
        val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return null
        if (w <= 0 || h <= 0) return null
        val turned = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        return if (turned % 180 == 0) w to h else h to w
    }

    private fun frameAt(r: MediaMetadataRetriever, ms: Long, option: Int, side: Int): Bitmap? =
        if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(ms * 1000, option, side, side) else r.getFrameAtTime(ms * 1000, option)

    private fun grab(a: AppCompatActivity, uri: Uri, ms: Long): Bitmap? =
        reading(a, uri) { frameAt(it, ms, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 640) }

    private fun makeStatus(a: AppCompatActivity, v: Video, from: Long, len: Long) {
        val size = reading(a, v.uri) { shownSize(it) }
        val short = size?.let { minOf(it.first, it.second) } ?: 0
        val effects = if (size == null || short <= STATUS_SHORT_SIDE) Effects.EMPTY else {
            val height = (size.second.toLong() * STATUS_SHORT_SIDE / short).toInt() / 2 * 2
            Effects(emptyList(), listOf(Presentation.createForHeight(height)))
        }
        val clip = MediaItem.Builder().setUri(v.uri).setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(from).setEndPositionMs(from + len).build()).build()
        WhatsAppShrink.export(a, EditedMediaItem.Builder(clip).setEffects(effects).build(), STATUS_BITRATE,
            "${v.title}_status_${from / 1000}.mp4", R.string.clip_making, R.string.clip_note_status) { a.getString(R.string.clip_saved) }
    }

    private fun makeGif(a: AppCompatActivity, v: Video, from: Long, len: Long) {
        val out = File(a.cacheDir, "gif_${System.currentTimeMillis()}.gif")
        val stop = AtomicBoolean(false)
        val main = Handler(Looper.getMainLooper())
        val progress = WhatsAppShrink.progressDialog(a, R.string.clip_making, R.string.clip_note_gif) { stop.set(true) }
        Thread {
            val saved = runCatching {
                val count = (len * GIF_FPS / 1000).toInt().coerceAtLeast(2)
                val ok = reading(a, v.uri) { r ->
                    out.outputStream().buffered().use { o ->
                        var writer: GifWriter? = null
                        var w = 0
                        var h = 0
                        var pixels = IntArray(0)
                        for (i in 0 until count) {
                            if (stop.get()) return@reading false
                            val raw = frameAt(r, from + i * 1000L / GIF_FPS, MediaMetadataRetriever.OPTION_CLOSEST, GIF_LONG_SIDE) ?: continue
                            if (writer == null) {
                                val k = minOf(1f, GIF_LONG_SIDE.toFloat() / maxOf(raw.width, raw.height))
                                w = (raw.width * k).toInt().coerceAtLeast(1)
                                h = (raw.height * k).toInt().coerceAtLeast(1)
                                pixels = IntArray(w * h)
                                writer = GifWriter(o, w, h, 100 / GIF_FPS)
                            }
                            val soft = if (raw.config == Bitmap.Config.HARDWARE) raw.copy(Bitmap.Config.ARGB_8888, false) else raw
                            Bitmap.createScaledBitmap(soft, w, h, true).getPixels(pixels, 0, w, 0, 0, w, h)
                            writer.frame(pixels)
                            main.post { progress.bar.progress = (i + 1) * 100 / count }
                        }
                        writer?.finish()
                        writer != null
                    }
                } == true
                if (ok && !stop.get()) Saver.save(a.applicationContext, "${v.title}_${from / 1000}.gif", "image/gif", "Filmi Play") { out.inputStream() } else null
            }.getOrNull()
            out.delete()
            main.post {
                if (a.isFinishing || a.isDestroyed) return@post
                progress.dialog.dismiss()
                if (stop.get()) return@post
                if (saved == null) { Toast.makeText(a, R.string.clip_failed, Toast.LENGTH_LONG).show(); return@post }
                Toast.makeText(a, R.string.clip_saved, Toast.LENGTH_LONG).show()
                share(a, saved, "image/gif")
            }
        }.start()
    }

    /** Share sheet, WhatsApp first when asked. The file is already saved, so a failure here loses nothing. */
    fun share(a: AppCompatActivity, uri: Uri, mime: String, whatsAppFirst: Boolean = false) {
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (whatsAppFirst && runCatching { a.startActivity(Intent(send).setPackage("com.whatsapp")) }.isSuccess) return
        runCatching { a.startActivity(Intent.createChooser(send, a.getString(R.string.share))) }
    }
}
