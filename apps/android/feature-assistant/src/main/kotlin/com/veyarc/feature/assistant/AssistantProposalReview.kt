package com.veyarc.feature.assistant

import com.veyarc.model.VariableDeclaration
import com.veyarc.model.WorkflowJson
import com.veyarc.model.WorkflowStep
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.lang.ref.SoftReference

enum class AssistantReviewStatus(val label: String) {
    READY("Ready for review"),
    INVALID("Invalid proposal"),
    STALE("Stale proposal"),
    DISMISSED("Dismissed proposal"),
}

data class AssistantValueChange(val label: String, val before: String?, val after: String?)

/** Derived locally, never persisted or supplied by the provider. No mutation or execution capability. */
object AssistantProposalReview {
    private const val BASE_CACHE_MAX_ENTRIES = 4
    private val variablesSerializer = MapSerializer(String.serializer(), VariableDeclaration.serializer())
    private val stepsSerializer = ListSerializer(WorkflowStep.serializer())

    private data class BaseReviewData(
        val snapshot: AssistantContextSnapshot,
        val beforeName: JsonPrimitive,
        val beforeVariables: JsonElement,
        val oldBlocks: Map<String, Block>,
    )

    private val baseReviewCache = object : LinkedHashMap<String, SoftReference<BaseReviewData>>(BASE_CACHE_MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SoftReference<BaseReviewData>>?): Boolean = size > BASE_CACHE_MAX_ENTRIES
    }

    private fun baseReviewData(base: AssistantContextSnapshot): BaseReviewData {
        synchronized(baseReviewCache) {
            val cached = baseReviewCache[base.snapshotId]?.get()
            if (cached != null && (cached.snapshot === base || cached.snapshot == base)) {
                return cached
            }
        }
        val draft = AssistantCandidateValidator.baseDraft(base)
        val beforeName = JsonPrimitive(draft.name.trim())
        val beforeVariables = WorkflowJson.format.encodeToJsonElement(variablesSerializer, draft.variables)
        val beforeSteps = WorkflowJson.format.encodeToJsonElement(stepsSerializer, draft.steps) as JsonArray
        val built = BaseReviewData(base, beforeName, beforeVariables, blocks(beforeSteps))
        if (base.snapshotId.isNotEmpty()) {
            synchronized(baseReviewCache) {
                baseReviewCache[base.snapshotId] = SoftReference(built)
            }
        }
        return built
    }

    fun status(base: AssistantContextSnapshot?, current: AssistantContextCapture, proposal: AssistantProposalCheck, dismissed: Boolean): AssistantReviewStatus = when {
        dismissed -> AssistantReviewStatus.DISMISSED
        !proposal.isValid || base == null -> AssistantReviewStatus.INVALID
        current.error != null || current.snapshot == null || base != current.snapshot -> AssistantReviewStatus.STALE
        else -> AssistantReviewStatus.READY
    }

    fun changes(base: AssistantContextSnapshot, proposal: AssistantProposalCheck): List<AssistantValueChange> {
        require(proposal.isValid)
        val after = WorkflowJson.format.parseToJsonElement(requireNotNull(proposal.candidateJson)).jsonObject
        return changes(base, proposal, after)
    }

    internal fun changes(base: AssistantContextSnapshot, proposal: AssistantProposalCheck, after: JsonObject): List<AssistantValueChange> {
        require(proposal.isValid)
        val baseData = baseReviewData(base)
        return buildList {
            values("Workflow name", baseData.beforeName, after["name"], this)
            values("Variables", baseData.beforeVariables, after["variables"], this)
            proposal.imageAdditions.forEach { addition ->
                val crop = addition.crop
                add(AssistantValueChange(if (addition.purpose == AssistantImagePurpose.BACKGROUND) "Background image" else "Cropped image", null, "${addition.name} · ${if (addition.purpose == AssistantImagePurpose.BACKGROUND) "Full image" else "Crop ${(crop.width * 100).toInt()}% × ${(crop.height * 100).toInt()}%"}"))
            }
            val old = baseData.oldBlocks
            val new = blocks(after.getValue("steps") as JsonArray)
            // Pre-compute sibling positions among common blocks staying under the same parent in O(N).
            val oldSiblingPos = HashMap<String, Int>(old.size)
            val oldCounts = HashMap<String, Int>()
            for ((id, a) in old) {
                val b = new[id]
                if (b != null && a.parent == b.parent) {
                    val pos = oldCounts[a.parent] ?: 0
                    oldSiblingPos[id] = pos
                    oldCounts[a.parent] = pos + 1
                }
            }
            val newSiblingPos = HashMap<String, Int>(new.size)
            val newCounts = HashMap<String, Int>()
            for ((id, b) in new) {
                val a = old[id]
                if (a != null && a.parent == b.parent) {
                    val pos = newCounts[b.parent] ?: 0
                    newSiblingPos[id] = pos
                    newCounts[b.parent] = pos + 1
                }
            }
            for ((id, a) in old) {
                val b = new[id]
                if (b == null) {
                    add(AssistantValueChange("Removed block $id at ${a.path}", canonicalize(a.fields).toString(), null))
                } else {
                    // Ignore index shifts caused only by added/removed siblings.
                    if (a.parent != b.parent || (a.index != b.index && oldSiblingPos[id] != newSiblingPos[id])) {
                        add(AssistantValueChange("Moved block $id", a.path, b.path))
                    }
                    values("Block $id at ${b.path}", a.fields, b.fields, this)
                }
            }
            for ((id, b) in new) {
                if (!old.containsKey(id)) {
                    add(AssistantValueChange("Added block $id at ${b.path}", null, b.fields.toString()))
                }
            }
        }
    }

    private data class Block(val parent: String, val path: String, val index: Int, val fields: JsonObject)
    private val children = setOf("bodySteps", "thenSteps", "elseSteps")

    private fun blocks(steps: JsonArray): Map<String, Block> = buildMap {
        fun visit(items: JsonArray, parent: String, path: String) {
            var blockNumber = 0
            var stageNumber = 0
            items.forEachIndexed { index, item ->
                val block = item.jsonObject
                val id = block.getValue("id").jsonPrimitive.content
                val position = if (block.getValue("type").jsonPrimitive.content == "stageBoundary") {
                    "Stage ${++stageNumber} ${if (blockNumber == 0) "at start" else "after step $blockNumber"}"
                } else {
                    (++blockNumber).toString()
                }
                val location = "$path / $position"
                put(id, Block(parent, location, index, JsonObject(block.filterKeys { it !in children && it != "id" })))
                children.forEach { field ->
                    (block[field] as? JsonArray)?.let { visit(it, "$id/$field", "$location / $field") }
                }
            }
        }
        visit(steps, "steps", "Steps")
    }

    private fun values(path: String, before: JsonElement?, after: JsonElement?, changes: MutableList<AssistantValueChange>) {
        if (before == after) return
        if (before is JsonObject && after is JsonObject) {
            (before.keys + after.keys).sorted().forEach { key -> values("$path / $key", before[key], after[key], changes) }
        } else {
            changes.add(AssistantValueChange(path, before?.let(::canonicalize)?.toString(), after?.toString()))
        }
    }

    private fun canonicalize(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> {
            val ordered = LinkedHashMap<String, JsonElement>(element.size)
            element["type"]?.let { ordered["type"] = canonicalize(it) }
            element.keys
                .filterNot { it == "type" }
                .sorted()
                .forEach { key -> ordered[key] = canonicalize(element.getValue(key)) }
            JsonObject(ordered)
        }

        is JsonArray -> JsonArray(element.map(::canonicalize))

        is JsonPrimitive -> element
    }
}
