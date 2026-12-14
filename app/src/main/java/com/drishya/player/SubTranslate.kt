package com.drishya.player

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.tasks.Tasks
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Translate an English .srt / .vtt into Telugu, Hindi or Tamil on the phone (Google ML Kit).
 * The language pack downloads once (about 30 MB); after that it works offline. Nothing is uploaded.
 */
internal object SubTranslate {
    private data class Target(val code: String, val label: Int)

    private val targets = listOf(
        Target(TranslateLanguage.TELUGU, R.string.language_telugu),
        Target(TranslateLanguage.HINDI, R.string.language_hindi),
        Target(TranslateLanguage.TAMIL, R.string.language_tamil),
    )

    fun start(a: AppCompatActivity, src: Uri, srcName: String, onDone: (Uri, String) -> Unit) {
        val lower = srcName.lowercase()
        if (lower.endsWith(".ass") || lower.endsWith(".ssa")) {
            Toast.makeText(a, R.string.tr_ass, Toast.LENGTH_LONG).show()
            return
        }
        Afterlight.choose(a, a.getString(R.string.sub_tr_title), targets.map { Afterlight.Option(a.getString(it.label)) }, -1,
            subtitle = a.getString(R.string.sub_tr_note)) { i -> run(a, src, srcName, targets[i], onDone) }
    }

    private fun run(a: AppCompatActivity, src: Uri, srcName: String, target: Target, onDone: (Uri, String) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        val dp = { n: Int -> (n * a.resources.displayMetrics.density).toInt() }
        val lang = a.getString(target.label)
        val bar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true }
        val note = TextView(a).apply {
            text = a.getString(R.string.tr_download, lang)
            setTextColor(UiColors.muted(a))
            textSize = 13f
        }
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(bar, LinearLayout.LayoutParams(-1, dp(8)))
            addView(note, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        val cancelled = AtomicBoolean(false)
        val dialog = MaterialAlertDialogBuilder(a)
            .setTitle(R.string.sub_tr_title)
            .setView(col)
            .setCancelable(false)
            .setNegativeButton(R.string.cancel) { _, _ -> cancelled.set(true) }
            .show()
        val translator = Translation.getClient(TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH).setTargetLanguage(target.code).build())
        Thread {
            val result = runCatching {
                val text = a.contentResolver.openInputStream(src)!!.bufferedReader().use { it.readText() }
                Tasks.await(translator.downloadModelIfNeeded(DownloadConditions.Builder().build()))
                val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
                // Cue text = the lines after a "-->" timing line, up to the blank line. Everything else stays as it is.
                val cues = ArrayList<IntRange>()
                var i = 0
                while (i < lines.size) {
                    if (lines[i].contains("-->")) {
                        val from = i + 1
                        var to = from
                        while (to < lines.size && lines[to].isNotBlank()) to++
                        if (to > from) cues += from until to
                        i = to
                    } else i++
                }
                main.post {
                    bar.isIndeterminate = false
                    bar.max = cues.size.coerceAtLeast(1)
                }
                val out = StringBuilder()
                var next = 0
                cues.forEachIndexed { n, range ->
                    if (cancelled.get()) throw InterruptedException()
                    while (next < range.first) out.append(lines[next++]).append('\n')
                    val joined = range.joinToString(" ") { lines[it] }.replace(Regex("<[^>]+>|\\{[^}]+\\}"), "").trim()
                    val said = if (joined.isEmpty()) "" else Tasks.await(translator.translate(joined))
                    out.append(said).append('\n')
                    next = range.last + 1
                    if (n % 10 == 0) main.post {
                        bar.progress = n
                        note.text = a.getString(R.string.tr_progress, n, cues.size)
                    }
                }
                while (next < lines.size) out.append(lines[next++]).append('\n')
                val ext = if (lower(srcName).endsWith(".vtt")) "vtt" else "srt"
                val name = srcName.substringBeforeLast('.') + "." + target.code + "." + ext
                val file = File(a.cacheDir, "sub_" + System.currentTimeMillis() + "." + target.code + "." + ext)
                file.writeText(out.toString())
                Uri.fromFile(file) to name
            }
            translator.close()
            main.post {
                if (dialog.isShowing) dialog.dismiss()
                if (a.isFinishing || a.isDestroyed || cancelled.get()) return@post
                result.onSuccess { (uri, name) ->
                    onDone(uri, name)
                    Toast.makeText(a, a.getString(R.string.tr_done, lang), Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(a, a.getString(R.string.tr_failed, it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun lower(s: String) = s.lowercase()
}
