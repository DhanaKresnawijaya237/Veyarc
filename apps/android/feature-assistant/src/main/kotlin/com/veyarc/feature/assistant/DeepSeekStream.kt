package com.veyarc.feature.assistant

import com.veyarc.feature.assistant.AssistantClient.Companion.string
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.InputStream

/** Stream display prose separately. Only a validated stop + DONE envelope leaves this reader. */
internal object DeepSeekStream {
    const val MAX_EVENT_BYTES = 512 * 1024
    private val INDEX_ZERO = JsonPrimitive(0)
    private val FINISH_STOP = JsonPrimitive("stop")

    fun read(input: InputStream, request: AssistantRequest, cancellation: DeepSeekCancellation, onProgress: () -> Unit = {}): ByteArray {
        val content = StringBuilder()
        var contentBytes = 0
        var reasoningBytes = 0
        val thinking = AssistantThinkingBuffer(request)
        val reply = AssistantReplyBuffer(request)
        var completionId: String? = null
        var wireModel: String? = null
        var assistant = false
        var stopped = false
        fun dispatch(name: String?, payload: String): ByteArray? {
            require(name == null || name == "message" || name.isEmpty())
            if (payload == "[DONE]") {
                require(stopped && assistant)
                onProgress()
                val bytes = content.toString().toByteArray(Charsets.UTF_8)
                AssistantResponseCodec.decode(bytes, request.requestId, request.conversationId, request.baseSnapshotId)
                return bytes
            }
            val chunk = DeepSeekClient.parseObject(payload)
            val model = chunk.string("model")
            require(chunk.string("object") == "chat.completion.chunk" && ChatCompletionClient.validWireModel(model, request))
            require(wireModel == null || wireModel == model)
            wireModel = model
            val id = chunk.string("id")
            require(id.isNotBlank() && id.length <= 256 && (completionId == null || completionId == id))
            completionId = id
            val usage = chunk["usage"] as? JsonObject
            if (usage != null) request.captureUsage(usage)
            var progressed = usage != null
            val choices = chunk["choices"] as JsonArray
            // Compatible servers may send a usage-only chunk after the terminal choice.
            if (!request.strictDeepSeek && choices.isEmpty()) {
                require(stopped && usage != null && chunk["error"] == null)
                onProgress()
                return null
            }
            require(!stopped)
            val choice = choices.single() as JsonObject
            require(choice["index"] == INDEX_ZERO)
            val delta = choice["delta"] as JsonObject
            DeepSeekClient.checkNoForbiddenFields(chunk)
            DeepSeekClient.checkNoForbiddenFields(choice)
            DeepSeekClient.checkNoForbiddenFields(delta)
            // Reasoning is separate provider output, never workflow JSON or conversation history.
            val reasoning = DeepSeekClient.reasoningText(delta, request)
            val reasoningSize = if (reasoning.isEmpty()) 0 else DeepSeekClient.utf8ByteLength(reasoning)
            require(!request.strictDeepSeek || request.thinkingEnabled || reasoningSize == 0)
            if (reasoningSize > DeepSeekClient.MAX_REASONING_BYTES) throw DeepSeekException(DeepSeekFailure.RESPONSE_TOO_LARGE)
            reasoningBytes += reasoningSize
            if (reasoningBytes > DeepSeekClient.MAX_REASONING_BYTES) throw DeepSeekException(DeepSeekFailure.RESPONSE_TOO_LARGE)
            val roleValue = delta["role"]
            if (roleValue != null && roleValue != JsonNull) {
                require(delta.string("role") == "assistant")
                if (!assistant) {
                    assistant = true
                    progressed = true
                }
            }
            if (reasoning.isNotEmpty()) {
                progressed = true
                if (request.thinkingEnabled) {
                    require(assistant)
                    thinking.append(reasoning)
                }
            }
            val contentValue = delta["content"]
            if (contentValue != null && contentValue != JsonNull) {
                val piece = DeepSeekClient.contentText(delta, request)
                if (piece.isNotEmpty()) {
                    progressed = true
                    contentBytes += DeepSeekClient.utf8ByteLength(piece)
                    if (contentBytes > AssistantResponseCodec.MAX_BYTES) throw DeepSeekException(DeepSeekFailure.RESPONSE_TOO_LARGE)
                    thinking.finish()
                    content.append(piece)
                    require(assistant)
                    reply.append(piece)
                }
            }
            when (choice.getValue("finish_reason")) {
                JsonNull -> Unit

                FINISH_STOP -> {
                    stopped = true
                    progressed = true
                }

                else -> error("Unsupported terminal reason")
            }
            if (progressed) onProgress()
            return null
        }

        try {
            return AssistantSse.read(input, cancellation, MAX_EVENT_BYTES, ::dispatch)
        } finally {
            thinking.publish(force = true)
            reply.publish(force = true)
        }
    }
}
