package com.drishya.player

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.text.Normalizer
import java.util.Locale

/** Small offline index for standalone UTF-8 SRT/VTT captions. No HTML is rendered. */
internal object SceneCueIndex {
    const val MAX_BYTES = 1_048_576
    private const val MAX_CUES = 12_000
    private const val MAX_TEXT = 1_000
    private val timestamp = Regex("""(?:(\d{1,4}):)?([0-5]\d):([0-5]\d)[.,](\d{3})""")
    private val markup = Regex("""<[^<>]{1,200}>""")

    data class Cue(val timeMs: Long, val text: String) {
        val searchable: String = normalize(text)
    }

    fun decodeUtf8(bytes: ByteArray, length: Int): String =
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, 0, length)).toString()

    fun parse(input: String): List<Cue> {
        val cues = ArrayList<Cue>()
        var block = ArrayList<String>(4)

        fun flush() {
            val first = block.firstOrNull()?.trimStart().orEmpty()
            if (first == "STYLE" || first == "REGION" || first == "NOTE" ||
                first.startsWith("NOTE ") || first.startsWith("NOTE\t") ||
                first.startsWith("WEBVTT")
            ) {
                block.clear()
                return
            }
            val timing = block.indexOfFirst { "-->" in it }
            // SRT sequence number and WebVTT optional identifier are the only prefix lines.
            if (timing in 0..1 && timing < block.lastIndex) {
                val left = block[timing].substringBefore("-->").trim()
                val start = readTimestamp(left)
                val right = block[timing].substringAfter("-->").trimStart()
                    .takeWhile { !it.isWhitespace() }
                val end = readTimestamp(right)
                if (start != null && end != null && start < end) {
                    val text = block.drop(timing + 1).joinToString(" ").take(MAX_TEXT)
                        .replace(markup, "")
                        .replace("&lrm;", "").replace("&rlm;", "").replace("&nbsp;", " ")
                        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
                        .trim()
                    if (text.isNotEmpty()) cues += Cue(start, text)
                }
            }
            block.clear()
        }

        for (line in input.removePrefix("\uFEFF").lineSequence()) {
            if (line.isBlank()) flush()
            // Avoid holding large blocks of malformed input.
            else if (block.size < 12) block.add(line.take(MAX_TEXT + 100))
            if (cues.size == MAX_CUES) break
        }
        if (cues.size < MAX_CUES) flush()
        return cues.sortedBy { it.timeMs }
    }

    fun search(cues: List<Cue>, query: String, limit: Int = 100): List<Cue> {
        val key = normalize(query).trim()
        if (key.isEmpty()) return emptyList()
        return cues.asSequence().filter { key in it.searchable }.take(limit).toList()
    }

    /** Evenly spaced timestamps, including the first frame and not the exclusive end. */
    fun sampleTimes(durationMs: Long, max: Int = 20): List<Long> {
        if (durationMs <= 0 || max < 1) return emptyList()
        val count = (durationMs / 1_000 + 1).coerceAtMost(max.toLong()).toInt()
        return List(count) { index ->
            // Quotient and remainder keep multiplication well within the Long range.
            (durationMs / count) * index + (durationMs % count) * index / count
        }
    }

    private fun readTimestamp(token: String): Long? {
        val m = timestamp.matchEntire(token) ?: return null
        val (h, min, sec, ms) = m.destructured
        return (((h.toLongOrNull() ?: 0L) * 60L + min.toLong()) * 60L + sec.toLong()) *
            1_000L + ms.toLong()
    }

    private fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
}
