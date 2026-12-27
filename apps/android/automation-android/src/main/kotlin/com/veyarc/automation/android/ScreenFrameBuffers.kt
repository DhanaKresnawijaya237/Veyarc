package com.veyarc.automation.android

import java.io.Closeable

/** Session-owned, cleared storage. Outstanding frames always keep exclusive ownership. */
internal class ScreenFrameBuffers : Closeable {
    private val idle = ArrayList<ByteArray>(MAX_IDLE_BUFFERS)
    private var retainedBytes = 0L
    private var closed = false

    @Synchronized
    fun take(size: Int): ByteArray {
        check(!closed) { "Screen capture buffers are closed" }
        val index = idle.indexOfFirst { it.size == size }
        if (index == -1) return ByteArray(size)
        val buffer = idle.removeAt(index)
        retainedBytes -= buffer.size
        return buffer
    }

    @Synchronized
    fun release(bytes: ByteArray) {
        bytes.fill(0)
        // Large captures still work; only idle storage is bounded.
        if (closed || bytes.size > MAX_RETAINED_BYTES) return
        val existingIndex = idle.indexOfFirst { it.size == bytes.size }
        if (existingIndex != -1) {
            retainedBytes -= idle.removeAt(existingIndex).size
        }
        while (idle.isNotEmpty() && (idle.size >= MAX_IDLE_BUFFERS || retainedBytes + bytes.size > MAX_RETAINED_BYTES)) {
            retainedBytes -= idle.removeAt(0).size
        }
        idle.add(bytes)
        retainedBytes += bytes.size
    }

    @Synchronized
    override fun close() {
        closed = true
        idle.clear()
        retainedBytes = 0L
    }

    private companion object {
        const val MAX_IDLE_BUFFERS = 8
        const val MAX_RETAINED_BYTES = 24 * 1024 * 1024
    }
}
