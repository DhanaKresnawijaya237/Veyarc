package com.veyarc.feature.assistant

import okhttp3.Call

/** One attempt only. Stop, owner loss, disable, and key changes share cancel().
 * The request owner must invalidate its attempt token and cancel this handle; never reuse it. */
class DeepSeekCancellation {
    private var call: Call? = null

    @Volatile private var cancelled = false
    private var used = false
    private var finished = false

    fun cancel() {
        markCancelled()?.cancel()
    }

    internal fun markCancelled(): Call? = synchronized(this) {
        if (finished || cancelled) return null
        cancelled = true
        call
    }

    internal fun attach(value: Call, nextPage: Boolean = false) = synchronized(this) {
        checkActive()
        require(!finished && (!used || nextPage))
        used = true
        call = value
    }

    internal fun checkActive() {
        if (cancelled) throw DeepSeekException(DeepSeekFailure.CANCELLED)
    }

    internal fun finish() = synchronized(this) {
        call = null
        finished = true
        checkActive()
    }

    internal fun detach() = synchronized(this) {
        call = null
        finished = true
    }
}
