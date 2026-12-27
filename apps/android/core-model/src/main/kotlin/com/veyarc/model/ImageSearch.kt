package com.veyarc.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("findImage")
data class FindImage(override val id: String, val name: VariableName, val condition: Condition) : WorkflowStep {
    init {
        ContractChecks.requireStableId(id, "Step id")
        require(condition is ImagePresentCondition) { "Find image needs an image target" }
    }
    val image: ImagePresentCondition get() = condition as ImagePresentCondition
}

@Serializable
enum class ImageResultField {
    @SerialName("found")
    FOUND,

    @SerialName("score")
    SCORE,
}

@Serializable
@SerialName("imageResult")
data class ImageResultOperand(val name: VariableName, val field: ImageResultField) : Operand

fun List<WorkflowStep>.imageSearches(): Map<String, List<FindImage>> = buildMap<String, MutableList<FindImage>> {
    fun visit(items: List<WorkflowStep>) {
        items.forEach { step ->
            when (step) {
                is FindImage -> getOrPut(step.name.value) { mutableListOf() }.add(step)

                is IfElse -> {
                    visit(step.thenSteps)
                    visit(step.elseSteps)
                }

                is WhileStep -> visit(step.bodySteps)

                is Repeat -> visit(step.bodySteps)

                else -> Unit
            }
        }
    }
    visit(this@imageSearches)
}

@Serializable
data class ImagePositionBinding(
    val name: VariableName,
    val offsetXPx: Int = 0,
    val offsetYPx: Int = 0,
    val offsetXVariable: VariableName? = null,
    val offsetYVariable: VariableName? = null,
)

/** Results are available only after their search on this execution path. */
fun List<WorkflowStep>.imageSearchesByStep(): Map<String, Map<String, List<FindImage>>> = buildMap {
    fun visit(
        items: List<WorkflowStep>,
        inherited: Map<String, List<FindImage>>,
        collector: ArrayList<FindImage>,
    ) {
        var available = inherited
        var timeline: SearchTimeline? = null

        for (step in items) {
            put(step.id, available)
            if (step is ReusableSection) {
                if (step.bodySteps.isNotEmpty()) {
                    visit(step.bodySteps, emptyMap(), ArrayList())
                }
                continue
            }
            when (step) {
                is FindImage -> {
                    collector.add(step)
                    val name = step.name.value
                    val newSize = if (name in available) available.size else available.size + 1
                    val currentTimeline = timeline ?: SearchTimeline().also { timeline = it }
                    val limit = currentTimeline.record(name, listOf(step))
                    available = TimelineSnapshotMap(inherited, currentTimeline, limit, newSize)
                }

                is IfElse, is Repeat, is WhileStep -> {
                    val startIndex = collector.size
                    when (step) {
                        is IfElse -> {
                            visit(step.thenSteps, available, collector)
                            visit(step.elseSteps, available, collector)
                        }

                        is Repeat -> visit(step.bodySteps, available, collector)

                        is WhileStep -> visit(step.bodySteps, available, collector)
                    }
                    // Conditional writes can replace an existing result, but cannot introduce one outside their branch.
                    if (available.isNotEmpty() && collector.size > startIndex) {
                        var overrides: LinkedHashMap<String, MutableList<FindImage>>? = null
                        for (i in startIndex until collector.size) {
                            val find = collector[i]
                            val name = find.name.value
                            if (name in available) {
                                val map = overrides ?: LinkedHashMap<String, MutableList<FindImage>>().also { overrides = it }
                                map.getOrPut(name) { mutableListOf() }.add(find)
                            }
                        }
                        val foundOverrides = overrides
                        if (foundOverrides != null) {
                            val currentTimeline = timeline ?: SearchTimeline().also { timeline = it }
                            var limit = currentTimeline.keys.size
                            foundOverrides.forEach { (name, definitions) ->
                                val merged = (available.getValue(name) + definitions).distinct()
                                limit = currentTimeline.record(name, merged)
                            }
                            available = TimelineSnapshotMap(inherited, currentTimeline, limit, available.size)
                        }
                    }
                }

                else -> Unit
            }
        }
    }

    visit(this@imageSearchesByStep, emptyMap(), ArrayList())
}

private class SearchTimeline {
    val keys = ArrayList<String>()
    val values = ArrayList<List<FindImage>>()
    private val firstIndexByKey = HashMap<String, Int>()
    private val singleIndexByKey = HashMap<String, Int>()
    private var multiIndicesByKey: HashMap<String, MutableList<Int>>? = null

    fun record(key: String, value: List<FindImage>): Int {
        val index = keys.size
        keys.add(key)
        values.add(value)
        val previousSingle = singleIndexByKey[key]
        if (previousSingle == null) {
            firstIndexByKey[key] = index
            singleIndexByKey[key] = index
        } else {
            val multi = multiIndicesByKey ?: HashMap<String, MutableList<Int>>().also { multiIndicesByKey = it }
            val list = multi.getOrPut(key) { arrayListOf(previousSingle) }
            list.add(index)
        }
        return index + 1
    }

    fun containsBefore(key: String, limit: Int): Boolean {
        val first = firstIndexByKey[key] ?: return false
        return first < limit
    }

    fun getBefore(key: String, limit: Int): List<FindImage>? {
        val multi = multiIndicesByKey?.get(key)
        if (multi != null) {
            var lo = 0
            var hi = multi.lastIndex
            var chosen = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val idx = multi[mid]
                if (idx < limit) {
                    chosen = idx
                    lo = mid + 1
                } else {
                    hi = mid - 1
                }
            }
            return if (chosen >= 0) values[chosen] else null
        }
        val single = singleIndexByKey[key] ?: return null
        return if (single < limit) values[single] else null
    }
}

private class TimelineSnapshotMap(
    private val parent: Map<String, List<FindImage>>,
    private val timeline: SearchTimeline,
    private val limit: Int,
    override val size: Int,
) : AbstractMap<String, List<FindImage>>() {
    override fun isEmpty(): Boolean = size == 0

    override fun containsKey(key: String): Boolean = timeline.containsBefore(key, limit) || parent.containsKey(key)

    override fun get(key: String): List<FindImage>? = timeline.getBefore(key, limit) ?: parent[key]

    override val entries: Set<Map.Entry<String, List<FindImage>>>
        get() {
            val merged = LinkedHashMap<String, List<FindImage>>(size * 2)
            collectEntries(merged)
            return java.util.Collections.unmodifiableSet(merged.entries)
        }

    private fun collectEntries(out: LinkedHashMap<String, List<FindImage>>) {
        if (parent is TimelineSnapshotMap) {
            parent.collectEntries(out)
        } else if (parent.isNotEmpty()) {
            out.putAll(parent)
        }
        for (i in 0 until limit) {
            out[timeline.keys[i]] = timeline.values[i]
        }
    }
}

fun WorkflowStep.imageResultNames(): Set<VariableName> {
    var result: MutableSet<VariableName>? = null
    fun addName(name: VariableName) {
        val set = result ?: LinkedHashSet<VariableName>(2).also { result = it }
        set.add(name)
    }
    fun operand(value: Operand?) {
        if (value is ImageResultOperand) addName(value.name)
    }
    fun condition(value: Condition) {
        when (value) {
            is VariableComparisonCondition -> {
                operand(value.left)
                operand(value.right)
            }

            is AndCondition -> value.conditions.forEach(::condition)

            is OrCondition -> value.conditions.forEach(::condition)

            is NotCondition -> condition(value.condition)

            else -> Unit
        }
    }
    when (this) {
        is TapPoint -> return imagePosition?.let { setOf(it.name) } ?: emptySet()

        is LongPress -> return imagePosition?.let { setOf(it.name) } ?: emptySet()

        is RunSection -> inputs.values.forEach(::operand)

        is SetVariable -> {
            operand(source)
            operand(calculation?.operand)
        }

        is WaitUntil -> condition(condition)

        is IfElse -> condition(condition)

        is WhileStep -> condition(condition)

        else -> return emptySet()
    }
    return result ?: emptySet()
}
