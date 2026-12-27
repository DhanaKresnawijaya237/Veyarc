package com.veyarc.feature.assistant

import com.veyarc.model.WorkflowJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val DISPLAY_CACHE_MAX_ENTRIES = 16
private val technicalPromptRegex = Regex("\\b(ids?|hash(es)?|uuid|technical|json)\\b", RegexOption.IGNORE_CASE)
private val camelCaseBoundaryRegex = Regex("([a-z])([A-Z])")

private data class DisplayNamesKey(val workflowId: String, val snapshotId: String)

private data class ReplyReplacerKey(
    val workflowId: String?,
    val snapshotId: String?,
    val turnId: String,
    val requestId: String,
    val attachments: List<AssistantAttachment>,
    val imageAdditions: List<AssistantImageAddition>,
)

private val displayNamesCache = object : LinkedHashMap<DisplayNamesKey, Map<String, String>>(DISPLAY_CACHE_MAX_ENTRIES, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<DisplayNamesKey, Map<String, String>>?): Boolean = size > DISPLAY_CACHE_MAX_ENTRIES
}

private val replyReplacerCache = object : LinkedHashMap<ReplyReplacerKey, ReplyReplacer>(DISPLAY_CACHE_MAX_ENTRIES, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ReplyReplacerKey, ReplyReplacer>?): Boolean = size > DISPLAY_CACHE_MAX_ENTRIES
}

private class ReplyReplacer(
    private val wordLongIds: Map<String, String>,
    private val longLengthMask: Long,
    private val hasLongOver71: Boolean,
    private val exoticLongIds: List<Pair<Regex, String>>,
    private val shortIds: Map<String, String>,
    private val shortLengthMask: Int,
    private val minShortLen: Int,
    private val maxShortLen: Int,
) {
    fun replace(reply: String): String {
        if (reply.isEmpty()) return reply
        var text = reply
        if (exoticLongIds.isNotEmpty()) {
            for ((regex, label) in exoticLongIds) {
                text = text.replace(regex) { label }
            }
        }
        if (wordLongIds.isEmpty() && shortIds.isEmpty()) return text
        val length = text.length
        var out: StringBuilder? = null
        var copiedUntil = 0
        var i = 0
        while (i < length) {
            val c = text[i]
            if (shortIds.isNotEmpty() && (c == '`' || c == '"')) {
                var matchedLen = -1
                var matchedLabel: String? = null
                var tryLen = minOf(maxShortLen, length - i - 2)
                while (tryLen >= minShortLen) {
                    if ((shortLengthMask and (1 shl tryLen)) != 0) {
                        val close = text[i + 1 + tryLen]
                        if (close == '`' || close == '"') {
                            val label = shortIds[text.substring(i + 1, i + 1 + tryLen)]
                            if (label != null) {
                                matchedLen = tryLen
                                matchedLabel = label
                                break
                            }
                        }
                    }
                    tryLen--
                }
                if (matchedLabel != null) {
                    val sb = out ?: StringBuilder(length).also { out = it }
                    if (i > copiedUntil) sb.append(text, copiedUntil, i)
                    sb.append(matchedLabel)
                    i += matchedLen + 2
                    copiedUntil = i
                    continue
                }
                i++
            } else if (wordLongIds.isNotEmpty() && isIdChar(c)) {
                val start = i
                i++
                while (i < length && isIdChar(text[i])) i++
                val tokenLen = i - start
                if (tokenLen >= 8 && (if (tokenLen <= 71) (longLengthMask and (1L shl (tokenLen - 8))) != 0L else hasLongOver71)) {
                    val label = wordLongIds[text.substring(start, i)]
                    if (label != null) {
                        val sb = out ?: StringBuilder(length).also { out = it }
                        if (start > copiedUntil) sb.append(text, copiedUntil, start)
                        sb.append(label)
                        copiedUntil = i
                    }
                }
            } else {
                i++
            }
        }
        val sb = out ?: return text
        if (copiedUntil < length) sb.append(text, copiedUntil, length)
        return sb.toString()
    }

    companion object {
        fun build(names: Map<String, String>): ReplyReplacer {
            val prefixFirst = HashMap<String, String?>(names.size)
            for ((id, label) in names) {
                if (isUuidOrHash(id)) {
                    val prefix = id.substring(0, 8)
                    if (prefixFirst.containsKey(prefix)) {
                        prefixFirst[prefix] = null
                    } else {
                        prefixFirst[prefix] = label
                    }
                }
            }
            val combined = HashMap<String, String>(names.size + prefixFirst.size)
            combined.putAll(names)
            for ((prefix, label) in prefixFirst) {
                if (label != null) combined[prefix] = label
            }
            val wordLongIds = HashMap<String, String>(combined.size)
            var longLengthMask = 0L
            var hasLongOver71 = false
            var exoticLongEntries: MutableList<Pair<String, String>>? = null
            var shortIds: HashMap<String, String>? = null
            var shortLengthMask = 0
            var minShortLen = Int.MAX_VALUE
            var maxShortLen = -1
            for ((id, label) in combined) {
                val len = id.length
                if (len >= 8) {
                    if (isWordToken(id)) {
                        wordLongIds[id] = label
                        if (len <= 71) {
                            longLengthMask = longLengthMask or (1L shl (len - 8))
                        } else {
                            hasLongOver71 = true
                        }
                    } else {
                        (exoticLongEntries ?: mutableListOf<Pair<String, String>>().also { exoticLongEntries = it }).add(id to label)
                    }
                } else {
                    (shortIds ?: HashMap<String, String>().also { shortIds = it })[id] = label
                    shortLengthMask = shortLengthMask or (1 shl len)
                    if (len < minShortLen) minShortLen = len
                    if (len > maxShortLen) maxShortLen = len
                }
            }
            val exoticLongIds = exoticLongEntries
                ?.sortedByDescending { it.first.length }
                ?.map { (id, label) -> Regex("(?<![A-Za-z0-9_.-])${Regex.escape(id)}(?![A-Za-z0-9_.-])") to label }
                .orEmpty()
            return ReplyReplacer(
                wordLongIds = wordLongIds,
                longLengthMask = longLengthMask,
                hasLongOver71 = hasLongOver71,
                exoticLongIds = exoticLongIds,
                shortIds = shortIds.orEmpty(),
                shortLengthMask = shortLengthMask,
                minShortLen = if (minShortLen == Int.MAX_VALUE) 0 else minShortLen,
                maxShortLen = maxShortLen,
            )
        }
    }
}

private fun isIdChar(c: Char): Boolean = (c in 'A'..'Z') || (c in 'a'..'z') || (c in '0'..'9') || c == '_' || c == '.' || c == '-'

private fun isWordToken(value: String): Boolean {
    for (i in value.indices) {
        if (!isIdChar(value[i])) return false
    }
    return true
}

private fun isUuidOrHash(value: String): Boolean {
    val len = value.length
    if (len < 36 || len > 64) return false
    for (i in 0 until len) {
        val c = value[i]
        if (!((c in '0'..'9') || (c in 'a'..'f') || c == '-')) return false
    }
    return true
}

private fun replyReplacer(turn: PreviewTurn): ReplyReplacer {
    val additions = turn.proposal?.imageAdditions.orEmpty()
    val key = ReplyReplacerKey(
        workflowId = turn.baseSnapshot?.workflowId,
        snapshotId = turn.baseSnapshot?.snapshotId,
        turnId = turn.id,
        requestId = turn.requestId,
        attachments = turn.attachments,
        imageAdditions = additions,
    )
    synchronized(replyReplacerCache) {
        replyReplacerCache[key]?.let { return it }
    }
    val baseNames = displayNames(turn.baseSnapshot)
    val names = HashMap<String, String>(baseNames.size + additions.size + turn.attachments.size + 2)
    names.putAll(baseNames)
    for (addition in additions) names[addition.assetId] = addition.name
    for (attachment in turn.attachments) names[attachment.id] = attachment.name
    names[turn.id] = "this message"
    names[turn.requestId] = "this request"
    val built = ReplyReplacer.build(names)
    synchronized(replyReplacerCache) {
        replyReplacerCache[key] = built
    }
    return built
}

/** Display labels never participate in validation, request binding, or applying a candidate. */
internal fun readableReply(turn: PreviewTurn): String {
    if (turn.reply.isEmpty() || technicalPromptRegex.containsMatchIn(turn.prompt)) return turn.reply
    return replyReplacer(turn).replace(turn.reply)
}

internal fun readableChanges(base: AssistantContextSnapshot, proposal: AssistantProposalCheck): List<AssistantValueChange> {
    require(proposal.isValid)
    val after = WorkflowJson.format.parseToJsonElement(requireNotNull(proposal.candidateJson)).jsonObject
    val baseNames = displayNames(base)
    val candidateStepNames = runCatching { assistantStepNames(after["steps"] as? JsonArray) }.getOrDefault(emptyMap())
    val names = HashMap<String, String>(baseNames.size + candidateStepNames.size + proposal.imageAdditions.size)
    names.putAll(baseNames)
    names.putAll(candidateStepNames)
    for (addition in proposal.imageAdditions) names[addition.assetId] = addition.name
    return AssistantProposalReview.changes(base, proposal, after).map { change ->
        val label = replaceBlockIds(change.label, names)
            .split(" / ").joinToString(" · ") { friendlyField(it) }
        fun value(raw: String?): String? = raw?.let {
            val parsed = if (looksLikeJsonValue(it)) runCatching { WorkflowJson.format.parseToJsonElement(it) }.getOrNull() else null
            if (parsed == null) {
                it.replace("bodySteps", "repeat steps").replace("thenSteps", "if true").replace("elseSteps", "if false")
            } else {
                readableValue(parsed, names, change.label.substringAfterLast(" / "))
            }
        }
        AssistantValueChange(label, value(change.before), value(change.after))
    }
}

private fun looksLikeJsonValue(raw: String): Boolean {
    var i = 0
    while (i < raw.length && raw[i].isWhitespace()) i++
    if (i >= raw.length) return false
    val c = raw[i]
    return c == '{' || c == '[' || c == '"' || c == '-' || (c in '0'..'9') || c == 't' || c == 'f' || c == 'n'
}

private fun replaceBlockIds(text: String, names: Map<String, String>): String {
    if (names.isEmpty()) return text
    var searchFrom = 0
    var out: StringBuilder? = null
    var copiedUntil = 0
    val length = text.length
    while (searchFrom < length) {
        val lockIndex = text.indexOf("lock ", searchFrom)
        if (lockIndex < 0) break
        if (lockIndex == 0) {
            searchFrom = 5
            continue
        }
        val prefixStart = lockIndex - 1
        val prefixChar = text[prefixStart]
        if (prefixChar != 'b' && prefixChar != 'B') {
            searchFrom = lockIndex + 5
            continue
        }
        val idStart = lockIndex + 5
        val spaceEnd = text.indexOf(' ', idStart).let { if (it < 0) length else it }
        val direct = names[text.substring(idStart, spaceEnd)]
        if (direct != null) {
            val sb = out ?: StringBuilder(length).also { out = it }
            if (prefixStart > copiedUntil) sb.append(text, copiedUntil, prefixStart)
            sb.append(direct)
            copiedUntil = spaceEnd
            searchFrom = spaceEnd
        } else {
            var matchedKeyLen = -1
            var matchedName: String? = null
            for ((id, name) in names) {
                if (id.isNotEmpty() && text.startsWith(id, idStart)) {
                    matchedKeyLen = id.length
                    matchedName = name
                    break
                }
            }
            if (matchedName != null) {
                val sb = out ?: StringBuilder(length).also { out = it }
                if (prefixStart > copiedUntil) sb.append(text, copiedUntil, prefixStart)
                sb.append(matchedName)
                copiedUntil = idStart + matchedKeyLen
                searchFrom = copiedUntil
            } else {
                searchFrom = idStart
            }
        }
    }
    val sb = out ?: return text
    if (copiedUntil < length) sb.append(text, copiedUntil, length)
    return sb.toString()
}

private fun displayNames(snapshot: AssistantContextSnapshot?): Map<String, String> {
    if (snapshot == null) return emptyMap()
    val key = DisplayNamesKey(snapshot.workflowId, snapshot.snapshotId)
    synchronized(displayNamesCache) {
        displayNamesCache[key]?.let { return it }
    }
    val parsed = runCatching {
        val root = WorkflowJson.format.parseToJsonElement(snapshot.json).jsonObject
        buildMap {
            put(snapshot.workflowId, "this workflow")
            put(snapshot.snapshotId, "the captured draft")
            putAll(assistantStepNames(root["steps"] as? JsonArray))
            (root["assets"] as? JsonArray)?.forEachIndexed { index, item ->
                val asset = item.jsonObject
                put(asset.getValue("assetId").jsonPrimitive.content, asset["displayName"]?.takeUnless { it == JsonNull }?.jsonPrimitive?.content ?: "Image ${index + 1}")
            }
        }
    }.getOrNull() ?: return emptyMap()
    if (snapshot.snapshotId.isNotEmpty()) {
        synchronized(displayNamesCache) {
            displayNamesCache[key] = parsed
        }
    }
    return parsed
}

internal fun assistantStepNames(steps: JsonArray?): Map<String, String> = buildMap {
    fun visit(items: JsonArray?, prefix: String) {
        var blockNumber = 0
        var stageNumber = 0
        items?.forEach { item ->
            val block = item.jsonObject
            val type = block.getValue("type").jsonPrimitive.content
            if (type == "section") {
                val name = block["name"]?.jsonPrimitive?.content ?: "Saved blocks"
                put(block.getValue("id").jsonPrimitive.content, "Saved blocks: $name")
                visit(block["bodySteps"] as? JsonArray, "$name / ")
                return@forEach
            }
            val label = if (type == "stageBoundary") "Stage ${++stageNumber}" else "Step ${++blockNumber}: ${friendlyField(type)}"
            put(block.getValue("id").jsonPrimitive.content, prefix + label)
            listOf(
                "bodySteps" to when (type) {
                    "while" -> "while"
                    "section" -> "section"
                    else -> "repeat"
                },
                "thenSteps" to "true",
                "elseSteps" to "false",
            ).forEach { (field, branch) ->
                visit(block[field] as? JsonArray, "${prefix}Step $blockNumber $branch / ")
            }
        }
    }
    visit(steps, "")
}

private fun readableValue(value: JsonElement, names: Map<String, String>, field: String): String = when (value) {
    JsonNull -> "None"
    is JsonPrimitive -> names[value.content] ?: if (field.endsWith("Ms") && !value.isString) "${value.content} ms" else value.content
    is JsonArray -> value.joinToString("\n") { readableValue(it, names, field) }.ifEmpty { "None" }
    is JsonObject -> value.entries.joinToString("\n") { (key, item) -> "${friendlyField(key)}: ${readableValue(item, names, key)}" }.ifEmpty { "None" }
}

private fun friendlyField(value: String): String = when (value) {
    "durationMs" -> "Duration"
    "timeoutMs" -> "Timeout"
    "pollIntervalMs" -> "Check interval"
    "foregroundTimeoutMs" -> "App wait limit"
    "bodySteps" -> "Actions"
    "thenSteps" -> "If true"
    "elseSteps" -> "If false"
    "tapPoint" -> "Tap"
    "tapRegion" -> "Tap area"
    "longPress" -> "Hold"
    "swipePath" -> "Swipe"
    "wait" -> "Wait"
    "launchApp" -> "Open app"
    "if" -> "If / else"
    "repeat" -> "Repeat"
    "while" -> "While"
    "waitUntil" -> "Wait until"
    "jump" -> "Go to"
    "breakLoop" -> "Leave loop"
    "continueLoop" -> "Next repeat"
    "returnSection" -> "Finish sequence"
    "stop" -> "Stop"
    "stageBoundary" -> "Stage boundary"
    "section" -> "Saved blocks"
    "runSection" -> "Run saved blocks"
    "sectionId" -> "Saved blocks"
    "startStepId" -> "From"
    "endStepId" -> "To"
    else -> value.replace(camelCaseBoundaryRegex, "$1 $2").replaceFirstChar(Char::uppercaseChar)
}
