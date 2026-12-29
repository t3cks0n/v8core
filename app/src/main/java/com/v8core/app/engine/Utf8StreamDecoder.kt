package com.v8core.app.engine

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharsetDecoder
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

class Utf8StreamDecoder {
    private val decoder: CharsetDecoder = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)

    private var pending: ByteArray = ByteArray(0)

    fun feed(chunk: ByteArray): String {
        if (chunk.isEmpty()) return ""
        val combined = if (pending.isEmpty()) {
            chunk
        } else {
            ByteArray(pending.size + chunk.size).also {
                System.arraycopy(pending, 0, it, 0, pending.size)
                System.arraycopy(chunk, 0, it, pending.size, chunk.size)
            }
        }
        return decodeInternal(combined, endOfInput = false)
    }

    fun flush(): String {
        if (pending.isEmpty()) {
            decoder.reset()
            return ""
        }
        val toDecode = pending
        pending = ByteArray(0)
        val result = decodeInternal(toDecode, endOfInput = true)
        decoder.reset()
        return result
    }

    fun reset() {
        pending = ByteArray(0)
        decoder.reset()
    }

    private fun decodeInternal(bytes: ByteArray, endOfInput: Boolean): String {
        val inBuf = ByteBuffer.wrap(bytes)
        var outBuf = CharBuffer.allocate(maxOf(16, bytes.size + 4))
        val sb = StringBuilder(bytes.size)

        while (true) {
            val res = decoder.decode(inBuf, outBuf, endOfInput)
            outBuf.flip()
            sb.append(outBuf)
            outBuf.clear()
            if (res.isOverflow) {
                outBuf = CharBuffer.allocate(outBuf.capacity() * 2)
                continue
            }
            break
        }

        if (endOfInput) {
            while (true) {
                val res = decoder.flush(outBuf)
                outBuf.flip()
                sb.append(outBuf)
                outBuf.clear()
                if (res.isOverflow) {
                    outBuf = CharBuffer.allocate(outBuf.capacity() * 2)
                    continue
                }
                break
            }
            pending = ByteArray(0)
        } else if (inBuf.hasRemaining()) {
            pending = ByteArray(inBuf.remaining())
            inBuf.get(pending)
        } else {
            pending = ByteArray(0)
        }
        return sb.toString()
    }
}
