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
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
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

    fun start(a: AppCompatActivity, v: Video) {
        val out = File(a.cacheDir, "wa_${System.currentTimeMillis()}.mp4")
        val handler = Handler(Looper.getMainLooper())
        val dp = { n: Int -> (n * a.resources.displayMetrics.density).toInt() }
        val bar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val note = TextView(a).apply {
            text = a.getString(R.string.shrink_note)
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
            .setTitle(R.string.shrink_title)
            .setView(col)
            .setCancelable(false)
            .setNegativeButton(R.string.cancel) { _, _ ->
                transformer?.cancel()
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
        // Small sources (480p or less) keep their size; only the bitrate drops.
        val sourceHeight = Regex("(\\d+)p").find(v.quality.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        val effects = if (sourceHeight != null && sourceHeight <= TARGET_HEIGHT) Effects.EMPTY
        else Effects(emptyList(), listOf(Presentation.createForHeight(TARGET_HEIGHT)))
        val encoder = DefaultEncoderFactory.Builder(a)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(VIDEO_BITRATE).build())
            .build()
        val t = Transformer.Builder(a)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoder)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    handler.removeCallbacks(poll)
                    transformer = null
                    val newSize = out.length()
                    val saved = Saver.save(a, v.title + "_whatsapp.mp4", "video/mp4", "Filmi Play") { out.inputStream() }
                    out.delete()
                    if (dialog.isShowing) dialog.dismiss()
                    if (a.isFinishing || a.isDestroyed) return
                    if (saved == null) {
                        Toast.makeText(a, a.getString(R.string.shrink_failed, ""), Toast.LENGTH_LONG).show()
                        return
                    }
                    Toast.makeText(a, a.getString(R.string.shrink_done, formatSize(v.sizeBytes), formatSize(newSize)),
                        Toast.LENGTH_LONG).show()
                    val send = Intent(Intent.ACTION_SEND).setType("video/mp4")
                        .putExtra(Intent.EXTRA_STREAM, saved)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    try {
                        a.startActivity(Intent(send).setPackage("com.whatsapp"))
                    } catch (_: ActivityNotFoundException) {
                        a.startActivity(Intent.createChooser(send, a.getString(R.string.share)))
                    }
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    handler.removeCallbacks(poll)
                    transformer = null
                    out.delete()
                    if (dialog.isShowing) dialog.dismiss()
                    if (!a.isFinishing) Toast.makeText(a, a.getString(R.string.shrink_failed, exportException.errorCodeName),
                        Toast.LENGTH_LONG).show()
                }
            })
            .build()
        transformer = t
        t.start(EditedMediaItem.Builder(MediaItem.fromUri(v.uri)).setEffects(effects).build(), out.absolutePath)
        handler.postDelayed(poll, 500)
    }
}
