package com.v8core.app.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class Utf8StreamDecoderTest {
    @Test
    fun decodesSplit2Byte3ByteAnd4ByteEmojiSequences() {
        val sample = "café € 🚀 done"
        val raw = sample.toByteArray(Charsets.UTF_8)
        val decoder = Utf8StreamDecoder()
        val out = StringBuilder()

        // Feed 1 byte at a time so every 2-, 3-, and 4-byte character is split across chunks.
        for (b in raw) {
            out.append(decoder.feed(byteArrayOf(b)))
        }
        out.append(decoder.flush())

        assertEquals(sample, out.toString())
    }

    @Test
    fun flushReplacesTruncatedTail() {
        val decoder = Utf8StreamDecoder()
        val rocket = "🚀".toByteArray(Charsets.UTF_8)
        val first = decoder.feed(rocket.copyOfRange(0, 2))
        val tail = decoder.flush()
        assertEquals("", first)
        assertEquals("\uFFFD", tail)
    }
}
