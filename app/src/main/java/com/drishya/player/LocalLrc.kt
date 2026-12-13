package com.drishya.player

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

internal object LocalLrc {
    const val MAX_BYTES = 256 * 1024
    private const val MAX_ROWS = 8_000
    private const val MAX_TEXT = 800
    private val stamp = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val offset = Regex("""^\[offset:\s*([+-]?\d+)]$""", RegexOption.IGNORE_CASE)

    data class Line(val atMs: Long, val text: String)

    fun read(input: InputStream): ByteArray {
        val bytes = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        while (true) {
            val count = input.read(buf)
            if (count <= 0) break
            require(bytes.size() + count <= MAX_BYTES)
            bytes.write(buf, 0, count)
        }
        return bytes.toByteArray()
    }

    fun parse(bytes: ByteArray): List<Line> {
        require(bytes.size <= MAX_BYTES)
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        val correction = text.lineSequence().mapNotNull { row ->
            offset.matchEntire(row.trim())?.groupValues?.get(1)?.toLongOrNull()
        }.lastOrNull()?.coerceIn(-60_000L, 60_000L) ?: 0L
        val lines = ArrayList<Line>()
        for (row in text.lineSequence()) {
            val source = row.trim()
            var end = 0
            val starts = ArrayList<Long>()
            while (end < source.length && starts.size < 64) {
                val match = stamp.matchAt(source, end) ?: break
                end = match.range.last + 1
                val seconds = match.groupValues[2].toInt()
                if (seconds >= 60) continue
                val milliseconds = match.groupValues[3].padEnd(3, '0').toInt()
                starts += (match.groupValues[1].toLong() * 60_000L +
                    seconds * 1_000L + milliseconds + correction).coerceAtLeast(0)
            }
            val label = source.substring(end).trim().take(MAX_TEXT)
            if (label.isNotEmpty()) for (start in starts) {
                require(lines.size < MAX_ROWS)
                lines += Line(start, label)
            }
        }
        return lines.sortedBy { it.atMs }
    }

    fun currentIndex(lines: List<Line>, atMs: Long): Int {
        var low = 0
        var high = lines.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (lines[mid].atMs <= atMs) low = mid + 1 else high = mid
        }
        return low - 1
    }
}
