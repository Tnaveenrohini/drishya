// Run as a small JVM executable together with SceneCueIndex.kt.
package com.drishya.player

fun main() {
    val srt = "\uFEFF1\r\n00:00:10,250 --> 00:00:11,500\r\n<i>నమస్కారం</i> Maya!\r\nOn the next line.\r\n\r\n2\r\n00:00:14,000 --> 00:00:13,000\r\nBad duration\r\n"
    val s = SceneCueIndex.parse(srt)
    check(s.size == 1 && s.single().timeMs == 10_250L)
    check(SceneCueIndex.search(s, "నమస్కారం maya").single() == s.single())
    check(SceneCueIndex.search(s, "ON THE NEXT").size == 1)
    check(SceneCueIndex.search(s, " ").isEmpty())
    val v = SceneCueIndex.parse(
        """WEBVTT

NOTE
00:01.000 --> 00:02.000
Ignore this note.

third
00:51.100 --> 00:52.300 position:10% align:start
<c.green>Go &amp; find</c> the book.

first
00:08.125 --> 00:10.900
<v Speaker>Ｔｅｓｔ</v>

STYLE
::cue {color: #fff}
""",
    )
    check(v.map { it.timeMs } == listOf(8_125L, 51_100L))
    check(SceneCueIndex.search(v, "test").single().timeMs == 8_125L)
    check(SceneCueIndex.search(v, "go & find").single().timeMs == 51_100L)
    check(SceneCueIndex.search(v, "ignore").isEmpty())
    check(SceneCueIndex.parse("[Script Info]\nDialogue: 00:00:25.25,hello").isEmpty())
    check(runCatching { SceneCueIndex.decodeUtf8(byteArrayOf(0xC0.toByte()), 1) }.isFailure)
    val valid = "తెలుగు".toByteArray() + byteArrayOf(0xC0.toByte())
    check(SceneCueIndex.decodeUtf8(valid, valid.size - 1) == "తెలుగు")
    check(SceneCueIndex.sampleTimes(0L).isEmpty())
    check(SceneCueIndex.sampleTimes(430L) == listOf(0L))
    val long = SceneCueIndex.sampleTimes(4_800_990L)
    check(long.first() == 0L && long.size == 20 && long.last() < 4_800_990L)
    check(long.zipWithNext().all { (a, b) -> a < b })
    check(SceneCueIndex.sampleTimes(Long.MAX_VALUE).last() > 0L)
    println("SCENE_CUE_CHECKS_PASS")
}
