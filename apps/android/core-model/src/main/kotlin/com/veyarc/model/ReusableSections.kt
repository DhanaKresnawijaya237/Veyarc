package com.veyarc.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("section")
data class ReusableSection(
    override val id: String,
    val name: String,
    val bodySteps: List<WorkflowStep>,
    val startStepId: String? = null,
    val endStepId: String? = null,
    val inputs: Set<String> = emptySet(),
    val outputs: Set<String> = emptySet(),
) : WorkflowStep {
    init {
        ContractChecks.requireStableId(id, "Section id")
        (inputs + outputs).forEach(::VariableName)
        require(name.isNotBlank() && name.length <= 80) { "Section name must be 1 to 80 characters" }
        require((startStepId == null) == (endStepId == null)) { "Choose both ends of the linked range" }
        startStepId?.let { ContractChecks.requireStableId(it, "Start block id") }
        endStepId?.let { ContractChecks.requireStableId(it, "End block id") }
        require(startStepId == null || bodySteps.isEmpty()) { "A linked range cannot also contain a saved copy" }
    }

    val isLinked: Boolean get() = startStepId != null
}

@Serializable
@SerialName("runSection")
data class RunSection(
    override val id: String,
    val sectionId: String,
    val inputs: Map<String, Operand> = emptyMap(),
    val outputs: Map<String, String> = emptyMap(),
) : WorkflowStep {
    init {
        ContractChecks.requireStableId(id, "Step id")
        ContractChecks.requireStableId(sectionId, "Section id")
        (inputs.keys + outputs.keys + outputs.values).forEach(::VariableName)
    }
}

fun WorkflowStep.childSteps(): List<WorkflowStep> = when (this) {
    is IfElse -> thenSteps + elseSteps
    is Repeat -> bodySteps
    is WhileStep -> bodySteps
    is ReusableSection -> bodySteps
    else -> emptyList()
}

fun List<WorkflowStep>.walkSteps(): Sequence<WorkflowStep> = sequence {
    suspend fun SequenceScope<WorkflowStep>.visit(steps: List<WorkflowStep>) {
        for (step in steps) {
            yield(step)
            when (step) {
                is IfElse -> {
                    visit(step.thenSteps)
                    visit(step.elseSteps)
                }

                is Repeat -> visit(step.bodySteps)

                is WhileStep -> visit(step.bodySteps)

                is ReusableSection -> visit(step.bodySteps)

                else -> Unit
            }
        }
    }
    visit(this@walkSteps)
}

fun List<WorkflowStep>.reusableSections(): Map<String, ReusableSection> {
    var result: LinkedHashMap<String, ReusableSection>? = null
    for (step in this) {
        if (step is ReusableSection) {
            val map = result ?: LinkedHashMap<String, ReusableSection>().also { result = it }
            map[step.id] = step
        }
    }
    return result ?: emptyMap()
}

fun List<WorkflowStep>.stepLists(): Sequence<List<WorkflowStep>> = sequence {
    suspend fun SequenceScope<List<WorkflowStep>>.visit(steps: List<WorkflowStep>) {
        yield(steps)
        for (step in steps) {
            when (step) {
                is IfElse -> {
                    visit(step.thenSteps)
                    visit(step.elseSteps)
                }

                is Repeat -> visit(step.bodySteps)

                is WhileStep -> visit(step.bodySteps)

                is ReusableSection -> visit(step.bodySteps)

                else -> Unit
            }
        }
    }
    visit(this@stepLists)
}

/** Endpoints are identities; inserting earlier blocks never retargets a range. */
fun ReusableSection.resolveBody(steps: List<WorkflowStep>): List<WorkflowStep>? {
    if (!isLinked) return bodySteps
    return steps.resolveRange(requireNotNull(startStepId), requireNotNull(endStepId))
}

fun List<WorkflowStep>.resolveRange(startStepId: String, endStepId: String): List<WorkflowStep>? {
    val source = findListContainingStart(this, startStepId) ?: return null
    var start = -1
    var end = -1
    for (i in source.indices) {
        val step = source[i]
        if (start < 0 && step.id == startStepId) start = i
        if (end < 0 && step.id == endStepId && step !is ReusableSection) end = i
        if (start >= 0 && end >= 0) break
    }
    if (end < start) return null
    val result = ArrayList<WorkflowStep>(end - start + 1)
    for (i in start..end) {
        val step = source[i]
        if (step !is ReusableSection) result.add(step)
    }
    return result
}

private fun findListContainingStart(steps: List<WorkflowStep>, startStepId: String): List<WorkflowStep>? {
    for (step in steps) {
        if (step.id == startStepId && step !is ReusableSection) return steps
    }
    for (step in steps) {
        val found = when (step) {
            is IfElse -> findListContainingStart(step.thenSteps, startStepId)
                ?: findListContainingStart(step.elseSteps, startStepId)

            is Repeat -> findListContainingStart(step.bodySteps, startStepId)

            is WhileStep -> findListContainingStart(step.bodySteps, startStepId)

            is ReusableSection -> findListContainingStart(step.bodySteps, startStepId)

            else -> null
        }
        if (found != null) return found
    }
    return null
}

internal class StepRangeResolver(rootSteps: List<WorkflowStep>) {
    private val listByNonSectionStepId = HashMap<String, List<WorkflowStep>>()
    private val indexCache = java.util.IdentityHashMap<List<WorkflowStep>, ListStepIndices>()

    init {
        indexLists(rootSteps)
    }

    private fun indexLists(steps: List<WorkflowStep>) {
        for (step in steps) {
            if (step !is ReusableSection) {
                listByNonSectionStepId.putIfAbsent(step.id, steps)
            }
        }
        for (step in steps) {
            when (step) {
                is IfElse -> {
                    indexLists(step.thenSteps)
                    indexLists(step.elseSteps)
                }

                is Repeat -> indexLists(step.bodySteps)

                is WhileStep -> indexLists(step.bodySteps)

                is ReusableSection -> indexLists(step.bodySteps)

                else -> Unit
            }
        }
    }

    fun resolveBody(section: ReusableSection): List<WorkflowStep>? {
        if (!section.isLinked) return section.bodySteps
        val startStepId = requireNotNull(section.startStepId)
        val endStepId = requireNotNull(section.endStepId)
        val source = listByNonSectionStepId[startStepId] ?: return null
        val indices = indexCache.getOrPut(source) { buildIndices(source) }
        val start = indices.firstIndexById[startStepId] ?: return null
        val end = indices.firstNonSectionIndexById[endStepId] ?: return null
        if (end < start) return null
        val result = ArrayList<WorkflowStep>(end - start + 1)
        for (i in start..end) {
            val step = source[i]
            if (step !is ReusableSection) result.add(step)
        }
        return result
    }

    private fun buildIndices(source: List<WorkflowStep>): ListStepIndices {
        val firstIndex = HashMap<String, Int>(source.size * 2)
        val firstNonSection = HashMap<String, Int>(source.size * 2)
        for (i in source.indices) {
            val step = source[i]
            firstIndex.putIfAbsent(step.id, i)
            if (step !is ReusableSection) {
                firstNonSection.putIfAbsent(step.id, i)
            }
        }
        return ListStepIndices(firstIndex, firstNonSection)
    }

    private class ListStepIndices(
        val firstIndexById: Map<String, Int>,
        val firstNonSectionIndexById: Map<String, Int>,
    )
}

fun List<WorkflowStep>.cyclicSections(): Set<String> {
    val definitions = reusableSections()
    if (definitions.isEmpty()) return emptySet()
    val resolver = StepRangeResolver(this)
    return cyclicSections(definitions) { section -> resolver.resolveBody(section) }
}

internal fun List<WorkflowStep>.cyclicSections(
    definitions: Map<String, ReusableSection>,
    resolveBody: (ReusableSection) -> List<WorkflowStep>?,
): Set<String> {
    if (definitions.isEmpty()) return emptySet()
    val visiting = linkedSetOf<String>()
    val complete = mutableSetOf<String>()
    val cycles = mutableSetOf<String>()
    val pending = java.util.ArrayDeque<Pair<String, Boolean>>()
    for (root in definitions.keys) {
        if (root in complete) continue
        pending.addLast(root to false)
        while (pending.isNotEmpty()) {
            val (id, finished) = pending.removeLast()
            if (id in complete) continue
            if (finished) {
                visiting.remove(id)
                complete += id
                continue
            }
            if (!visiting.add(id)) {
                cycles += visiting.dropWhile { it != id }
                continue
            }
            pending.addLast(id to true)
            val body = definitions[id]?.let(resolveBody) ?: continue
            forEachRunSection(body) { runSection -> pending.addLast(runSection.sectionId to false) }
        }
    }
    return cycles
}

private fun forEachRunSection(steps: List<WorkflowStep>, action: (RunSection) -> Unit) {
    for (step in steps) {
        when (step) {
            is RunSection -> action(step)

            is IfElse -> {
                forEachRunSection(step.thenSteps, action)
                forEachRunSection(step.elseSteps, action)
            }

            is Repeat -> forEachRunSection(step.bodySteps, action)

            is WhileStep -> forEachRunSection(step.bodySteps, action)

            is ReusableSection -> forEachRunSection(step.bodySteps, action)

            else -> Unit
        }
    }
}

/** A section's temporary images belong to its body, never to its caller. */
fun List<WorkflowStep>.capturedImagesByStep(): Map<String, Map<String, List<CaptureImage>>> = buildMap {
    fun visit(steps: List<WorkflowStep>, captures: Map<String, List<CaptureImage>>) {
        steps.forEach { step ->
            put(step.id, captures)
            if (step is ReusableSection) visit(step.bodySteps, step.bodySteps.capturedImages()) else visit(step.childSteps(), captures)
        }
    }
    visit(this@capturedImagesByStep, this@capturedImagesByStep.capturedImages())
}

fun Condition.withCaptureNames(names: Map<VariableName, VariableName>): Condition {
    if (names.isEmpty()) return this
    fun name(value: VariableName?) = names[value] ?: value
    return when (this) {
        is ImagePresentCondition -> copy(capturedImage = name(capturedImage), capturedBackground = name(capturedBackground))
        is ImageAbsentCondition -> copy(capturedImage = name(capturedImage), capturedBackground = name(capturedBackground))
        is CapturedImageCondition -> copy(name = names[this.name] ?: this.name)
        is PixelColorCondition -> copy(capturedBackground = name(capturedBackground))
        is AndCondition -> copy(conditions = conditions.map { it.withCaptureNames(names) })
        is OrCondition -> copy(conditions = conditions.map { it.withCaptureNames(names) })
        is NotCondition -> copy(condition = condition.withCaptureNames(names))
        else -> this
    }
}
