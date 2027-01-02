package com.drishya.player

import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File

/**
 * "Make smaller for WhatsApp": re-encode a video to 480p H.264 / AAC at a modest bitrate,
 * save the copy to Movies/Filmi Play and open the share sheet (WhatsApp first if installed).
 * Everything happens on the phone; nothing is uploaded.
 */
@OptIn(UnstableApi::class)
internal object WhatsAppShrink {
    private const val TARGET_HEIGHT = 480
    private const val VIDEO_BITRATE = 1_200_000

    /** The phone may have been turned or the page closed while a file was being made: its box is gone by then. */
    fun close(a: android.app.Activity, dialog: android.app.Dialog) {
        if (dialog.isShowing && !a.isDestroyed) runCatching { dialog.dismiss() }
    }

    class Progress(val dialog: androidx.appcompat.app.AlertDialog, val bar: ProgressBar)

    fun progressDialog(a: AppCompatActivity, title: Int, noteText: Int, onCancel: () -> Unit): Progress {
        val dp = { n: Int -> (n * a.resources.displayMetrics.density).toInt() }
        val bar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; keepScreenOn = true }
        val note = TextView(a).apply {
            text = a.getString(noteText)
            setTextColor(UiColors.muted(a))
            textSize = 13f
        }
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(bar, LinearLayout.LayoutParams(-1, dp(8)))
            addView(note, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        return Progress(MaterialAlertDialogBuilder(a)
            .setTitle(title)
            .setView(col)
            .setCancelable(false)
            .setNegativeButton(R.string.cancel) { _, _ -> onCancel() }
            .show(), bar)
    }

    fun start(a: AppCompatActivity, v: Video) {
        // Small sources (480p or less) keep their size; only the bitrate drops.
        val sourceHeight = Regex("(\\d+)p").find(v.quality.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        val effects = if (sourceHeight != null && sourceHeight <= TARGET_HEIGHT) MediaExport.effects()
        else MediaExport.effects(listOf(Presentation.createForHeight(TARGET_HEIGHT)))
        export(a, EditedMediaItem.Builder(MediaItem.fromUri(v.uri)).setEffects(effects).build(), bitrateFor(v),
            v.title + "_whatsapp.mp4", R.string.shrink_title, R.string.shrink_note, R.string.shrink_failed, original = v) { newSize ->
            a.getString(R.string.shrink_done, formatSize(v.sizeBytes), formatSize(newSize))
        }
    }

    /** Well below what the video has now, so the copy really is smaller; never above the usual WhatsApp quality. */
    private fun bitrateFor(v: Video): Int {
        if (v.durationMs <= 0L || v.sizeBytes <= 0L) return VIDEO_BITRATE
        val picture = v.sizeBytes * 8_000L / v.durationMs - 128_000L // about 128 kbps of it is sound
        return (picture * 6 / 10).coerceIn(150_000L, VIDEO_BITRATE.toLong()).toInt()
    }

    /**
     * Re-encode [item], save it to Movies/Filmi Play as [name], then open the share sheet.
     * With [original] set, a copy that did not get smaller is thrown away and the original is shared instead.
     */
    fun export(a: AppCompatActivity, item: EditedMediaItem, bitrate: Int, name: String, title: Int, note: Int, failed: Int,
               original: Video? = null, done: (Long) -> String) {
        val app = a.applicationContext
        val out = File(a.cacheDir, "wa_${System.currentTimeMillis()}.mp4")
        val handler = Handler(Looper.getMainLooper())
        var transformer: Transformer? = null
        val (dialog, bar) = progressDialog(a, title, note) {
            transformer?.cancel()
            transformer = null
            out.delete()
        }.let { it.dialog to it.bar }
        val holder = ProgressHolder()
        val poll = object : Runnable {
            override fun run() {
                val t = transformer ?: return
                if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) bar.progress = holder.progress
                handler.postDelayed(this, 500)
            }
        }
        val encoder = DefaultEncoderFactory.Builder(a)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
            .build()
        val t = MediaExport.transformer(a)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoder)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    handler.removeCallbacks(poll)
                    transformer = null
                    val newSize = out.length()
                    val useless = original != null && newSize >= original.sizeBytes
                    bar.isIndeterminate = true
                    // Copying a long video takes a while; the page must not stand still for it.
                    Thread {
                        val saved = if (useless) original!!.uri else Saver.save(app, name, "video/mp4", "Filmi Play") { out.inputStream() }
                        out.delete()
                        handler.post {
                            close(a, dialog)
                            val message = when {
                                saved == null -> app.getString(failed, "").trim()
                                useless -> a.getString(R.string.shrink_already)
                                else -> done(newSize)
                            }
                            Toast.makeText(app, message, Toast.LENGTH_LONG).show()
                            if (saved != null && !a.isFinishing && !a.isDestroyed) ClipMaker.share(a, saved, "video/mp4", whatsAppFirst = true)
                        }
                    }.start()
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    handler.removeCallbacks(poll)
                    transformer = null
                    out.delete()
                    close(a, dialog)
                    if (!a.isFinishing) Toast.makeText(app, a.getString(failed, exportException.errorCodeName),
                        Toast.LENGTH_LONG).show()
                }
            })
            .build()
        transformer = t
        t.start(item, out.absolutePath)
        handler.postDelayed(poll, 500)
    }
}
