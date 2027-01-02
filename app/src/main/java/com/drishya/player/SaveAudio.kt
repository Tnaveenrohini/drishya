package com.drishya.player

import android.content.ActivityNotFoundException
import android.content.Intent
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
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File

/**
 * "Save audio only": keep the sound of a video (song, speech) as an M4A (AAC) file in Music/Filmi Play.
 * Android phones have no MP3 encoder; M4A plays everywhere MP3 does and is smaller at the same quality.
 */
@OptIn(UnstableApi::class)
internal object SaveAudio {
    fun start(a: AppCompatActivity, v: Video) {
        val out = File(a.cacheDir, "audio_${System.currentTimeMillis()}.m4a")
        val handler = Handler(Looper.getMainLooper())
        val dp = { n: Int -> (n * a.resources.displayMetrics.density).toInt() }
        val bar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val note = TextView(a).apply {
            text = a.getString(R.string.audio_note)
            setTextColor(UiColors.muted(a))
            textSize = 13f
        }
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(bar, LinearLayout.LayoutParams(-1, dp(8)))
            addView(note, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        var transformer: Transformer? = null
        val dialog = MaterialAlertDialogBuilder(a)
            .setTitle(R.string.audio_title)
            .setView(col)
            .setCancelable(false)
            .setNegativeButton(R.string.cancel) { _, _ ->
                transformer?.cancel()
                transformer = null
                out.delete()
            }
            .show()
        val holder = ProgressHolder()
        val poll = object : Runnable {
            override fun run() {
                val t = transformer ?: return
                if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) bar.progress = holder.progress
                handler.postDelayed(this, 500)
            }
        }
        val t = MediaExport.transformer(a)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    handler.removeCallbacks(poll)
                    transformer = null
                    bar.isIndeterminate = true
                    val app = a.applicationContext
                    Thread {
                        val saved = Saver.save(app, v.title + ".m4a", "audio/mp4", "Filmi Play") { out.inputStream() }
                        out.delete()
                        handler.post { finished(saved) }
                    }.start()
                }

                private fun finished(saved: android.net.Uri?) {
                    WhatsAppShrink.close(a, dialog)
                    if (a.isFinishing || a.isDestroyed) return
                    if (saved == null) {
                        Toast.makeText(a, a.getString(R.string.audio_failed, ""), Toast.LENGTH_LONG).show()
                        return
                    }
                    MaterialAlertDialogBuilder(a)
                        .setTitle(R.string.audio_done_title)
                        .setMessage(a.getString(R.string.audio_done, v.title + ".m4a"))
                        .setPositiveButton(R.string.share) { _, _ ->
                            val send = Intent(Intent.ACTION_SEND).setType("audio/mp4")
                                .putExtra(Intent.EXTRA_STREAM, saved)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            try { a.startActivity(Intent.createChooser(send, a.getString(R.string.share))) } catch (_: ActivityNotFoundException) {}
                        }
                        .setNegativeButton(R.string.close, null)
                        .show()
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    handler.removeCallbacks(poll)
                    transformer = null
                    out.delete()
                    WhatsAppShrink.close(a, dialog)
                    if (!a.isFinishing) Toast.makeText(a, a.getString(R.string.audio_failed, exportException.errorCodeName),
                        Toast.LENGTH_LONG).show()
                }
            })
            .build()
        transformer = t
        t.start(EditedMediaItem.Builder(MediaItem.fromUri(v.uri)).setRemoveVideo(true).setEffects(MediaExport.effects()).build(), out.absolutePath)
        handler.postDelayed(poll, 500)
    }
}
