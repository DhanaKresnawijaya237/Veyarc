@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.veyarc.model

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Strict JSON codec for the versioned workflow document. */
object WorkflowJson {
    val format: Json = Json {
        classDiscriminator = "type"
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = false
        isLenient = false
        prettyPrint = false
        allowTrailingComma = false
        allowComments = false
        allowSpecialFloatingPointValues = false
    }

    fun encode(document: WorkflowDocument): String {
        val canonicalDocument = document.copy(
            allowedPackages = document.allowedPackages.sortedBy(PackageName::value),
            assets = document.assets.sortedBy { it.assetId.value },
            variables = document.variables.toSortedMap(),
        )
        return encodeCanonical(WorkflowDocument.serializer(), canonicalDocument)
    }

    fun <T> encodeCanonical(serializer: SerializationStrategy<T>, value: T): String {
        val raw = format.encodeToString(serializer, value)
        return canonicalizeJsonString(raw)
    }

    fun checkNesting(json: String, maximumDepth: Int) {
        com.veyarc.model.bundle.BundleImportSafety.checkJsonNesting("Workflow context", json, maximumDepth)
    }

    fun decode(json: String): WorkflowDocument = decodeStrict(WorkflowDocument.serializer(), json)

    fun <T> decodeStrict(serializer: DeserializationStrategy<T>, json: String): T {
        if (mayContainJsonNull(json)) {
            val element = format.parseToJsonElement(json)
            rejectNulls(element)
            return format.decodeFromJsonElement(serializer, element)
        }
        return format.decodeFromString(serializer, json)
    }

    fun decodeAndValidate(json: String): WorkflowValidationResult {
        val document = decode(json)
        return WorkflowValidationResult(document, WorkflowValidator.validate(document))
    }

    private fun canonicalizeJsonString(raw: String): String {
        val out = StringBuilder(raw.length)
        val stack = ObjectEntryStack()
        canonicalizeValue(raw, 0, out, stack)
        return out.toString()
    }

    private fun canonicalizeValue(raw: String, start: Int, out: StringBuilder, stack: ObjectEntryStack): Int = when (raw[start]) {
        '{' -> canonicalizeObject(raw, start, out, stack)

        '[' -> canonicalizeArray(raw, start, out, stack)

        '"' -> {
            val end = skipString(raw, start)
            out.append(raw, start, end)
            end
        }

        else -> {
            val end = skipPrimitive(raw, start)
            out.append(raw, start, end)
            end
        }
    }

    private fun canonicalizeArray(raw: String, start: Int, out: StringBuilder, stack: ObjectEntryStack): Int {
        var pos = start + 1
        if (raw[pos] == ']') {
            out.append("[]")
            return pos + 1
        }
        out.append('[')
        while (true) {
            pos = canonicalizeValue(raw, pos, out, stack)
            if (raw[pos] == ',') {
                out.append(',')
                pos++
            } else {
                out.append(']')
                return pos + 1
            }
        }
    }

    private fun canonicalizeObject(raw: String, start: Int, out: StringBuilder, stack: ObjectEntryStack): Int {
        var pos = start + 1
        if (raw[pos] == '}') {
            out.append("{}")
            return pos + 1
        }
        val base = stack.size
        var alreadyCanonical = true
        var firstEntry = true
        var prevKeyStart = -1
        var prevKeyEnd = -1
        while (true) {
            val keyStart = pos
            val keyEnd = skipString(raw, keyStart)
            val valStart = keyEnd + 1
            val valEnd = skipValue(raw, valStart)
            stack.push(keyStart, keyEnd, valStart)
            if (alreadyCanonical) {
                if (firstEntry) {
                    firstEntry = false
                    if (!isTypeKey(raw, keyStart, keyEnd)) {
                        prevKeyStart = keyStart
                        prevKeyEnd = keyEnd
                    }
                } else if (isTypeKey(raw, keyStart, keyEnd)) {
                    alreadyCanonical = false
                } else if (prevKeyStart >= 0 && compareJsonKeys(raw, prevKeyStart, prevKeyEnd, keyStart, keyEnd) >= 0) {
                    alreadyCanonical = false
                } else {
                    prevKeyStart = keyStart
                    prevKeyEnd = keyEnd
                }
            }
            pos = valEnd
            if (raw[pos] == ',') {
                pos++
            } else {
                pos++
                break
            }
        }
        val top = stack.size
        if (!alreadyCanonical) {
            for (i in base + 1 until top) {
                val curKeyStart = stack.keyStarts[i]
                val curKeyEnd = stack.keyEnds[i]
                val curValStart = stack.valStarts[i]
                var j = i - 1
                while (j >= base && compareCanonicalKeys(raw, stack.keyStarts[j], stack.keyEnds[j], curKeyStart, curKeyEnd) > 0) {
                    stack.keyStarts[j + 1] = stack.keyStarts[j]
                    stack.keyEnds[j + 1] = stack.keyEnds[j]
                    stack.valStarts[j + 1] = stack.valStarts[j]
                    j--
                }
                stack.keyStarts[j + 1] = curKeyStart
                stack.keyEnds[j + 1] = curKeyEnd
                stack.valStarts[j + 1] = curValStart
            }
        }
        out.append('{')
        for (i in base until top) {
            if (i > base) out.append(',')
            out.append(raw, stack.keyStarts[i], stack.keyEnds[i])
            out.append(':')
            canonicalizeValue(raw, stack.valStarts[i], out, stack)
        }
        out.append('}')
        stack.size = base
        return pos
    }

    private fun skipString(raw: String, start: Int): Int {
        var i = start + 1
        val length = raw.length
        while (i < length) {
            val ch = raw[i]
            if (ch == '\\') {
                i += 2
            } else if (ch == '"') {
                return i + 1
            } else {
                i++
            }
        }
        return i
    }

    private fun skipPrimitive(raw: String, start: Int): Int {
        var i = start
        val length = raw.length
        while (i < length) {
            val ch = raw[i]
            if (ch == ',' || ch == '}' || ch == ']') return i
            i++
        }
        return i
    }

    private fun skipValue(raw: String, start: Int): Int {
        var i = start
        val length = raw.length
        return when (raw[i]) {
            '"' -> skipString(raw, i)

            '{', '[' -> {
                var depth = 1
                i++
                while (i < length && depth > 0) {
                    when (raw[i]) {
                        '"' -> i = skipString(raw, i)

                        '{', '[' -> {
                            depth++
                            i++
                        }

                        '}', ']' -> {
                            depth--
                            i++
                        }

                        else -> i++
                    }
                }
                i
            }

            else -> skipPrimitive(raw, i)
        }
    }

    private fun hasEscape(raw: String, start: Int, end: Int): Boolean {
        for (i in start + 1 until end - 1) {
            if (raw[i] == '\\') return true
        }
        return false
    }

    private fun isTypeKey(raw: String, start: Int, end: Int): Boolean {
        if (!hasEscape(raw, start, end)) {
            return end - start == 6 &&
                raw[start + 1] == 't' &&
                raw[start + 2] == 'y' &&
                raw[start + 3] == 'p' &&
                raw[start + 4] == 'e'
        }
        return format.decodeFromString(String.serializer(), raw.substring(start, end)) == "type"
    }

    private fun compareCanonicalKeys(raw: String, aStart: Int, aEnd: Int, bStart: Int, bEnd: Int): Int {
        val aType = isTypeKey(raw, aStart, aEnd)
        val bType = isTypeKey(raw, bStart, bEnd)
        if (aType != bType) return if (aType) -1 else 1
        return compareJsonKeys(raw, aStart, aEnd, bStart, bEnd)
    }

    private fun compareJsonKeys(raw: String, aStart: Int, aEnd: Int, bStart: Int, bEnd: Int): Int {
        if (!hasEscape(raw, aStart, aEnd) && !hasEscape(raw, bStart, bEnd)) {
            val aLen = aEnd - aStart - 2
            val bLen = bEnd - bStart - 2
            val minLen = minOf(aLen, bLen)
            val aBase = aStart + 1
            val bBase = bStart + 1
            for (i in 0 until minLen) {
                val diff = raw[aBase + i].code - raw[bBase + i].code
                if (diff != 0) return diff
            }
            return aLen - bLen
        }
        val aStr = format.decodeFromString(String.serializer(), raw.substring(aStart, aEnd))
        val bStr = format.decodeFromString(String.serializer(), raw.substring(bStart, bEnd))
        return aStr.compareTo(bStr)
    }

    private class ObjectEntryStack {
        var keyStarts = IntArray(64)
        var keyEnds = IntArray(64)
        var valStarts = IntArray(64)
        var size = 0

        fun push(keyStart: Int, keyEnd: Int, valStart: Int) {
            if (size == keyStarts.size) {
                val nextSize = keyStarts.size * 2
                keyStarts = keyStarts.copyOf(nextSize)
                keyEnds = keyEnds.copyOf(nextSize)
                valStarts = valStarts.copyOf(nextSize)
            }
            keyStarts[size] = keyStart
            keyEnds[size] = keyEnd
            valStarts[size] = valStart
            size++
        }
    }

    private fun mayContainJsonNull(json: String): Boolean {
        var i = 0
        val length = json.length
        while (i < length) {
            when (json[i]) {
                '"' -> {
                    i++
                    while (i < length) {
                        val ch = json[i]
                        if (ch == '\\') {
                            i += 2
                        } else if (ch == '"') {
                            i++
                            break
                        } else {
                            i++
                        }
                    }
                }

                'n' -> return true

                else -> i++
            }
        }
        return false
    }

    private fun rejectNulls(element: JsonElement) {
        val reversedPath = findNullPathReversed(element) ?: return
        val pointer = if (reversedPath.isEmpty()) {
            "/"
        } else {
            buildString {
                for (i in reversedPath.lastIndex downTo 0) {
                    append('/')
                    append(reversedPath[i])
                }
            }
        }
        throw SerializationException("Null values are not allowed at $pointer")
    }

    private fun findNullPathReversed(element: JsonElement): MutableList<String>? = when (element) {
        JsonNull -> ArrayList()

        is JsonObject -> {
            for ((key, value) in element) {
                val found = findNullPathReversed(value)
                if (found != null) {
                    found.add(escape(key))
                    return found
                }
            }
            null
        }

        is JsonArray -> {
            for (i in 0 until element.size) {
                val found = findNullPathReversed(element[i])
                if (found != null) {
                    found.add(i.toString())
                    return found
                }
            }
            null
        }

        is JsonPrimitive -> null
    }

    private fun escape(segment: String): String = segment.replace("~", "~0").replace("/", "~1")
}

data class WorkflowValidationResult(
    val document: WorkflowDocument,
    val errors: List<ValidationError>,
) {
    val isValid: Boolean
        get() = errors.isEmpty()
}
