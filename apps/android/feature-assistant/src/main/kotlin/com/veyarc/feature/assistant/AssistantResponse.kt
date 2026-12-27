package com.veyarc.feature.assistant

import com.veyarc.model.WorkflowJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

@Serializable
enum class AssistantOutcome {
    @SerialName("explanation")
    EXPLANATION,

    @SerialName("clarification")
    CLARIFICATION,

    @SerialName("imageCheck")
    IMAGE_CHECK,

    @SerialName("proposal")
    PROPOSAL,
}

/** A proposal carries a complete candidate body, which still requires local validation. */
@Serializable
data class AssistantResponse(
    val contractVersion: Int,
    val requestId: String,
    val conversationId: String,
    val baseSnapshotId: String,
    val outcome: AssistantOutcome,
    val text: String,
    val candidate: JsonObject? = null,
    val imageAdditions: List<AssistantImageAddition> = emptyList(),
    val chatTitle: String? = null,
    val imageChecks: List<AssistantImageCheckCall> = emptyList(),
)

internal object AssistantResponseCodec {
    const val MAX_BYTES = 2 * 1024 * 1024
    const val MAX_TEXT_LENGTH = MAX_BYTES

    fun decode(bytes: ByteArray, requestId: String, conversationId: String, baseSnapshotId: String): AssistantResponse {
        require(bytes.size in 1..MAX_BYTES)
        val json = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        WorkflowJson.checkNesting(json, 64)
        rejectDuplicateKeys(json)
        val fields = WorkflowJson.format.parseToJsonElement(json) as? JsonObject ?: error("Expected response object")
        fields.forEach { (key, value) ->
            require(
                when (key) {
                    "candidate" -> value is JsonObject
                    "imageAdditions", "imageChecks" -> value is JsonArray
                    else -> value is JsonPrimitive && value.isString == (key != "contractVersion")
                },
            )
        }
        val response = WorkflowJson.decodeStrict(AssistantResponse.serializer(), json)
        validate(response, requestId, conversationId, baseSnapshotId)
        return response
    }

    internal fun validate(
        response: AssistantResponse,
        requestId: String,
        conversationId: String,
        baseSnapshotId: String,
        checkCandidateTree: Boolean = false,
    ) {
        require(response.contractVersion == 1)
        require(response.requestId == requestId && response.conversationId == conversationId && response.baseSnapshotId == baseSnapshotId)
        require((response.outcome == AssistantOutcome.PROPOSAL) == (response.candidate != null))
        require(response.imageAdditions.size <= 64 && (response.imageAdditions.isEmpty() || response.outcome == AssistantOutcome.PROPOSAL))
        response.imageAdditions.forEach(AssistantImageAddition::validate)
        require((response.outcome == AssistantOutcome.IMAGE_CHECK) == response.imageChecks.isNotEmpty())
        require(response.imageChecks.size <= 200)
        response.imageChecks.forEach(AssistantImageCheckCall::validate)
        require(response.chatTitle == null || (response.chatTitle.isNotBlank() && response.chatTitle.length <= 80 && response.chatTitle.none(Char::isISOControl)))
        require(response.text.isNotBlank() && response.text.length <= MAX_TEXT_LENGTH)
        if (checkCandidateTree && response.candidate != null) {
            var remaining = MAX_BYTES - AssistantClient.utf8ByteLength(response.text)
            require(remaining > 0)
            fun walk(element: JsonElement, depth: Int) {
                require(depth <= 64)
                when (element) {
                    JsonNull -> error("Null values are not allowed in candidate")

                    is JsonPrimitive -> {
                        remaining -= element.content.length
                        require(remaining >= 0)
                    }

                    is JsonObject -> {
                        for ((k, v) in element) {
                            remaining -= k.length + 4
                            require(remaining >= 0)
                            walk(v, depth + 1)
                        }
                    }

                    is JsonArray -> {
                        for (item in element) {
                            remaining -= 1
                            require(remaining >= 0)
                            walk(item, depth + 1)
                        }
                    }
                }
            }
            walk(response.candidate, 2)
        }
    }

    fun encode(response: AssistantResponse): ByteArray = WorkflowJson.encodeCanonical(AssistantResponse.serializer(), response).toByteArray(Charsets.UTF_8)

    /** Scan only string tokens; the strict codec below checks JSON syntax and field types. */
    internal fun rejectDuplicateKeys(json: String) {
        var depth = 0
        var baseOffsets = IntArray(8)
        var keyStarts = IntArray(16)
        var keyEnds = IntArray(16)
        var keyTop = 0
        var sets: Array<HashSet<String>?>? = null
        var index = 0
        val length = json.length
        while (index < length) {
            when (json[index++]) {
                '{' -> {
                    if (depth == baseOffsets.size) baseOffsets = baseOffsets.copyOf(baseOffsets.size * 2)
                    baseOffsets[depth] = keyTop
                    val existingSets = sets
                    if (existingSets != null && depth < existingSets.size) existingSets[depth] = null
                    depth++
                    continue
                }

                '}' -> {
                    if (depth > 0) {
                        depth--
                        keyTop = baseOffsets[depth]
                        val existingSets = sets
                        if (existingSets != null && depth < existingSets.size) existingSets[depth] = null
                    }
                    continue
                }

                '"' -> Unit

                else -> continue
            }
            val start = index - 1
            var escaped = false
            var hasEscape = false
            while (index < length) {
                val char = json[index++]
                if (escaped) {
                    escaped = false
                } else if (char == '\\') {
                    escaped = true
                    hasEscape = true
                } else if (char == '"') {
                    break
                }
            }
            val end = index
            while (index < length && json[index].isWhitespace()) index++
            if (index < length && json[index] == ':') {
                require(depth > 0)
                val level = depth - 1
                var levelSet = sets?.let { if (level < it.size) it[level] else null }
                val base = baseOffsets[level]
                val count = keyTop - base
                if (levelSet == null && (hasEscape || count >= 16)) {
                    val created = HashSet<String>(maxOf(count * 2, 16))
                    var k = base
                    while (k < keyTop) {
                        created.add(json.substring(keyStarts[k], keyEnds[k]))
                        k++
                    }
                    keyTop = base
                    var table = sets
                    if (table == null) {
                        table = arrayOfNulls(maxOf(level + 4, 8))
                        sets = table
                    } else if (level >= table.size) {
                        table = table.copyOf(maxOf(table.size * 2, level + 1))
                        sets = table
                    }
                    table[level] = created
                    levelSet = created
                }
                if (levelSet != null) {
                    val key = if (!hasEscape) {
                        json.substring(start + 1, end - 1)
                    } else {
                        WorkflowJson.format.decodeFromString<String>(json.substring(start, end))
                    }
                    require(levelSet.add(key))
                } else {
                    val keyStart = start + 1
                    val keyEnd = end - 1
                    val keyLen = keyEnd - keyStart
                    var k = base
                    while (k < keyTop) {
                        val existingStart = keyStarts[k]
                        if (keyEnds[k] - existingStart == keyLen && json.regionMatches(existingStart, json, keyStart, keyLen)) {
                            throw IllegalArgumentException("Duplicate JSON key")
                        }
                        k++
                    }
                    if (keyTop == keyStarts.size) {
                        val newSize = keyStarts.size * 2
                        keyStarts = keyStarts.copyOf(newSize)
                        keyEnds = keyEnds.copyOf(newSize)
                    }
                    keyStarts[keyTop] = keyStart
                    keyEnds[keyTop] = keyEnd
                    keyTop++
                }
            }
        }
    }
}

internal fun PreviewTurn.responseBaseId(chat: PreviewConversation): String = baseSnapshot?.snapshotId ?: "draft:${chat.draftId}"

/** A read-only local tool. IDs are resolved only within the request's captured workflow/chat. */
@Serializable
data class AssistantImageCheckCall(val stepId: String, val conditionPath: List<Int> = emptyList(), val backgroundAssetId: String? = null, val sourceAttachmentId: String? = null) {
    fun validate() {
        require(stepId.isNotBlank() && stepId.length <= 128 && stepId.none(Char::isISOControl))
        require(conditionPath.size <= 12 && conditionPath.all { it in 0..7 })
        require(backgroundAssetId == null || sourceAttachmentId == null)
        listOfNotNull(backgroundAssetId, sourceAttachmentId).forEach { require(it.isNotBlank() && it.length <= 128 && it.none(Char::isISOControl)) }
    }
}

@Serializable
data class AssistantImageCheckResult(val block: String, val background: String? = null, val score: Double? = null, val threshold: Double? = null, val conditionMet: Boolean? = null, val error: String? = null)

fun imageCheckBlockLabel(base: AssistantContextSnapshot, stepId: String): String = assistantStepNames(
    (WorkflowJson.format.parseToJsonElement(base.json) as JsonObject)["steps"] as? JsonArray,
)[stepId] ?: "Image condition"
