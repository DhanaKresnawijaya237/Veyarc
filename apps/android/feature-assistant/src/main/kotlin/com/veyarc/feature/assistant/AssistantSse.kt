package com.veyarc.feature.assistant

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

/** Bounded UTF-8 SSE framing. A provider parser decides which event completes an attempt. */
internal object AssistantSse {
    fun read(input: InputStream, cancellation: DeepSeekCancellation, maxEventBytes: Int, consume: (String?, String) -> ByteArray?): ByteArray {
        val initialCapacity = minOf(4096, maxOf(maxEventBytes, 1))
        var eventBuf = ByteArray(initialCapacity)
        var eventLen = 0
        val readBuffer = ByteArray(8192)
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        var charBuf = CharBuffer.allocate(initialCapacity)
        val multiData = StringBuilder()
        var lineLength = 0
        var skipLf = false
        var firstEvent = true

        fun appendEventByte(value: Byte) {
            if (eventLen == maxEventBytes) throw DeepSeekException(DeepSeekFailure.RESPONSE_TOO_LARGE)
            if (eventLen == eventBuf.size) {
                eventBuf = eventBuf.copyOf(minOf(eventBuf.size * 2, maxEventBytes))
            }
            eventBuf[eventLen++] = value
        }

        fun dispatch(): ByteArray? {
            val len = eventLen
            eventLen = 0
            decoder.reset()
            if (charBuf.capacity() < len) {
                charBuf = CharBuffer.allocate(minOf(maxOf(charBuf.capacity() * 2, len), maxEventBytes))
            }
            charBuf.clear()
            val inputBuf = ByteBuffer.wrap(eventBuf, 0, len)
            var result = decoder.decode(inputBuf, charBuf, true)
            if (result.isError) result.throwException()
            if (result.isOverflow) {
                decoder.reset()
                charBuf = decoder.decode(ByteBuffer.wrap(eventBuf, 0, len))
            } else {
                result = decoder.flush(charBuf)
                if (result.isError) result.throwException()
                charBuf.flip()
            }
            val chars = charBuf.array()
            val offset = charBuf.arrayOffset()
            val endPos = offset + charBuf.limit()
            var pos = offset
            if (firstEvent && pos < endPos && chars[pos] == '\uFEFF') pos++
            firstEvent = false

            var firstData: String? = null
            var hasMultiData = false
            var type: String? = null
            while (pos < endPos) {
                val lineStart = pos
                while (pos < endPos) {
                    val ch = chars[pos]
                    if (ch == '\n' || ch == '\r') break
                    pos++
                }
                val lineEnd = pos
                if (pos < endPos) {
                    if (chars[pos] == '\r' && pos + 1 < endPos && chars[pos + 1] == '\n') pos += 2 else pos++
                }
                var colon = -1
                var scan = lineStart
                while (scan < lineEnd) {
                    if (chars[scan] == ':') {
                        colon = scan
                        break
                    }
                    scan++
                }
                val fieldEnd = if (colon < 0) lineEnd else colon
                val fieldLen = fieldEnd - lineStart
                if (fieldLen == 4 && chars[lineStart] == 'd' && chars[lineStart + 1] == 'a' && chars[lineStart + 2] == 't' && chars[lineStart + 3] == 'a') {
                    var valStart = if (colon < 0) lineEnd else colon + 1
                    if (valStart < lineEnd && chars[valStart] == ' ') valStart++
                    val valLen = lineEnd - valStart
                    if (firstData == null) {
                        firstData = String(chars, valStart, valLen)
                    } else {
                        if (!hasMultiData) {
                            multiData.setLength(0)
                            multiData.append(firstData)
                            hasMultiData = true
                        }
                        multiData.append('\n')
                        multiData.append(chars, valStart, valLen)
                    }
                } else if (fieldLen == 5 && chars[lineStart] == 'e' && chars[lineStart + 1] == 'v' && chars[lineStart + 2] == 'e' && chars[lineStart + 3] == 'n' && chars[lineStart + 4] == 't') {
                    var valStart = if (colon < 0) lineEnd else colon + 1
                    if (valStart < lineEnd && chars[valStart] == ' ') valStart++
                    type = String(chars, valStart, lineEnd - valStart)
                }
                // Comments, IDs, reconnect hints and unknown SSE fields never trigger a retry.
            }
            if (firstData == null) return null
            val payload = if (hasMultiData) multiData.toString() else firstData
            return consume(type, payload)
        }

        while (true) {
            cancellation.checkActive()
            val count = input.read(readBuffer)
            if (count < 0) throw DeepSeekException(DeepSeekFailure.INVALID_RESPONSE)
            var i = 0
            while (i < count) {
                val b = readBuffer[i++].toInt() and 0xFF
                if (skipLf && b == 10) {
                    skipLf = false
                    if (eventLen > 0) appendEventByte(10)
                    continue
                }
                skipLf = b == 13
                appendEventByte(b.toByte())
                if (b == 10 || b == 13) {
                    if (lineLength == 0) {
                        cancellation.checkActive()
                        dispatch()?.let {
                            cancellation.checkActive()
                            return it
                        }
                    }
                    lineLength = 0
                } else {
                    lineLength++
                }
            }
        }
    }
}
