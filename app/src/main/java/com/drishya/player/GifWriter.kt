package com.drishya.player

import java.io.OutputStream

/** Small animated GIF writer: one fixed 6 x 7 x 6 colour table with ordered dithering, loops for ever. */
internal class GifWriter(private val out: OutputStream, private val w: Int, private val h: Int, private val delayCs: Int) {
    private val pixels = ByteArray(w * h)

    init {
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        word(w); word(h)
        out.write(0xF7); out.write(0); out.write(0) // 256-colour global table
        for (i in 0 until 256) {
            val k = i.coerceAtMost(251)
            out.write(k / 42 * 255 / 5); out.write(k / 6 % 7 * 255 / 6); out.write(k % 6 * 255 / 5)
        }
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 11)); out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(3, 1, 0, 0, 0))
    }

    private fun word(v: Int) { out.write(v and 0xFF); out.write(v shr 8 and 0xFF) }

    private fun level(v: Int, steps: Int, bias: Int) = ((v * steps * 16 + bias * 255) / (255 * 16)).coerceIn(0, steps)

    /** [argb] holds w * h pixels, row by row. */
    fun frame(argb: IntArray) {
        for (y in 0 until h) for (x in 0 until w) {
            val c = argb[y * w + x]
            val b = BAYER[(y and 3) * 4 + (x and 3)]
            val r = level(c shr 16 and 0xFF, 5, b)
            val g = level(c shr 8 and 0xFF, 6, b)
            val bl = level(c and 0xFF, 5, b)
            pixels[y * w + x] = (r * 42 + g * 6 + bl).toByte()
        }
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 4)); word(delayCs); out.write(0); out.write(0)
        out.write(0x2C); word(0); word(0); word(w); word(h); out.write(0)
        lzw()
    }

    fun finish() { out.write(0x3B); out.flush() }

    private val block = ByteArray(255)
    private var used = 0
    private var bits = 0
    private var held = 0

    private fun flushBlock() {
        if (used == 0) return
        out.write(used); out.write(block, 0, used); used = 0
    }

    private fun byte(b: Int) {
        block[used++] = b.toByte()
        if (used == 255) flushBlock()
    }

    private fun code(c: Int, size: Int) {
        bits = bits or (c shl held)
        held += size
        while (held >= 8) { byte(bits and 0xFF); bits = bits ushr 8; held -= 8 }
    }

    private val keys = IntArray(HASH)
    private val codes = IntArray(HASH)

    private fun lzw() {
        out.write(8)
        used = 0; bits = 0; held = 0
        val clear = 256
        val end = 257
        var next = 258
        var size = 9
        keys.fill(-1)
        code(clear, size)
        var prefix = pixels[0].toInt() and 0xFF
        for (i in 1 until pixels.size) {
            val k = pixels[i].toInt() and 0xFF
            val key = prefix shl 8 or k
            var slot = (key * 31 + (key ushr 7)) % HASH
            while (keys[slot] != -1 && keys[slot] != key) slot = (slot + 1) % HASH
            if (keys[slot] == key) { prefix = codes[slot]; continue }
            code(prefix, size)
            if (next < 4096) {
                if (next == 1 shl size) size++
                keys[slot] = key
                codes[slot] = next++
            } else {
                code(clear, size)
                keys.fill(-1)
                next = 258
                size = 9
            }
            prefix = k
        }
        code(prefix, size)
        if (next == 1 shl size && size < 12) size++
        code(end, size)
        if (held > 0) byte(bits and 0xFF)
        flushBlock()
        out.write(0)
    }

    private companion object {
        const val HASH = 9973
        val BAYER = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)
    }
}
