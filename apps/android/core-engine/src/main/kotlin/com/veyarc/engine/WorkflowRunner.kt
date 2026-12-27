package com.veyarc.engine

import com.veyarc.model.AndCondition
import com.veyarc.model.ArithmeticOperator
import com.veyarc.model.CapturedImageCondition
import com.veyarc.model.ComparisonOperator
import com.veyarc.model.Condition
import com.veyarc.model.ForegroundPackageCondition
import com.veyarc.model.ImageAbsentCondition
import com.veyarc.model.ImagePresentCondition
import com.veyarc.model.ImageResultField
import com.veyarc.model.ImageResultOperand
import com.veyarc.model.LiteralOperand
import com.veyarc.model.NotCondition
import com.veyarc.model.NumberValue
import com.veyarc.model.Operand
import com.veyarc.model.OrientationCondition
import com.veyarc.model.PackageName
import com.veyarc.model.PixelColorCondition
import com.veyarc.model.ScalarValue
import com.veyarc.model.StepOutcome
import com.veyarc.model.StepResultCondition
import com.veyarc.model.StopReason
import com.veyarc.model.VariableComparisonCondition
import com.veyarc.model.VariableName
import com.veyarc.model.VariableOperand
import com.veyarc.model.variableType
import com.veyarc.model.withCaptureNames
import java.util.Collections
import java.util.IdentityHashMap
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

/** Executes one compiled plan at a time using injected, platform-neutral dependencies. */
class WorkflowRunner {
    private val active = AtomicBoolean(false)

    fun run(
        plan: ExecutionPlan,
        driver: AutomationDriver,
        clock: ExecutionClock,
        cancellation: CancellationSignal = CancellationSignals.NONE,
        pause: PauseSignal = PauseSignals.NONE,
        eventSink: (RunEvent) -> Unit = {},
        startupPackage: PackageName? = null,
        retainEvents: Boolean = true,
    ): WorkflowRunResult {
        if (!active.compareAndSet(false, true)) {
            val failure = RunFailure(
                code = RunFailureCode.ALREADY_RUNNING,
                stepId = null,
                path = "/",
                message = "Another workflow is already running",
            )
            val atMs = clock.nowMs()
            return WorkflowRunResult(
                outcome = RunOutcome.FAILED,
                events = listOf(RunEvent.Finished(atMs, RunOutcome.FAILED, failure, null)),
                stepOutcomes = emptyMap(),
                variables = emptyMap(),
                failure = failure,
            )
        }

        val state = RunState(
            plan = plan,
            driver = driver,
            clock = clock,
            cancellation = cancellation,
            pause = pause,
            eventSink = eventSink,
            startupPackage = startupPackage,
            startedAtMs = clock.nowMs(),
            retainEvents = retainEvents,
        )
        state.emit(
            RunEvent.Started(
                atMs = state.nowMs(),
                workflowId = plan.workflowId,
                workflowRevision = plan.workflowRevision,
            ),
        )

        return try {
            ensureBoundary(state)
            val execution = executeSteps(plan.steps, state)
            check(execution.control == null) { "A loop or sequence exit is outside its scope" }
            check(execution.jumpTargetId == null) { "Go to destination is not available" }
            if (execution.halt == null) {
                finish(state, RunOutcome.COMPLETED, null, null)
            } else {
                finish(state, execution.halt.outcome, execution.halt.failure, execution.halt.stopReason)
            }
        } catch (abort: RunAbort) {
            finish(state, abort.outcome, abort.failure, abort.stopReason)
        } catch (error: Exception) {
            val failure = RunFailure(
                code = RunFailureCode.DRIVER_ERROR,
                stepId = state.currentStepId,
                path = state.currentPath,
                message = state.visibleError(error.message ?: "Execution dependency failed"),
            )
            finish(state, RunOutcome.FAILED, failure, null)
        } finally {
            active.set(false)
        }
    }

    private fun executeSteps(steps: List<ExecutionStep>, state: RunState): StepExecution {
        var index = 0
        while (index in steps.indices) {
            val step = steps[index]
            state.currentStepId = step.id
            ensureBoundary(state)
            if (step is ExecutionStep.StageBoundary) {
                index++
                continue
            }
            val execution = executeStep(step, state)
            if (execution.halt != null || execution.control != null) return execution

            val targetId = if (step is ExecutionStep.Jump) {
                val previousVisits = state.jumpVisits.getOrDefault(step.id, 0)
                val visits = if (previousVisits < step.maxVisits) previousVisits + 1 else previousVisits
                state.jumpVisits[step.id] = visits
                if (visits < step.maxVisits) step.targetStepId else execution.jumpTargetId
            } else {
                execution.jumpTargetId
            }
            if (targetId != null) {
                val targetIndex = state.stepIndexOf(steps, targetId)
                if (targetIndex < 0) {
                    return if (execution.jumpTargetId == targetId) {
                        execution
                    } else {
                        execution.copy(jumpTargetId = targetId)
                    }
                }
                check(step !is ExecutionStep.Jump || targetIndex != index) { "Go to cannot target itself" }
                index = targetIndex
            } else {
                index++
            }
        }
        return COMPLETED_EXECUTION
    }

    private fun executeStep(step: ExecutionStep, state: RunState): StepExecution {
        state.currentStepId = step.id
        ensureBoundary(state)
        state.emit(RunEvent.StepStarted(state.nowMs(), step.id, state.sectionCallId, state.sectionCallPath))
        var finished = false
        return try {
            val execution = executeStepBody(step, state)
            state.stepOutcomes[step.id] = execution.outcome
            state.emit(RunEvent.StepFinished(state.nowMs(), step.id, execution.outcome, execution.details, state.sectionCallId, state.sectionCallPath))
            finished = true
            if (execution.halt == null) ensureBoundary(state)
            execution
        } catch (abort: RunAbort) {
            if (!finished) {
                state.stepOutcomes[step.id] = abort.stepOutcome
                state.emit(RunEvent.StepFinished(state.nowMs(), step.id, abort.stepOutcome, sectionCallId = state.sectionCallId, sectionCallPath = state.sectionCallPath))
            }
            throw abort
        } catch (error: Exception) {
            if (state.cancellation.isCancellationRequested()) {
                if (!finished) {
                    state.stepOutcomes[step.id] = StepOutcome.CANCELLED
                    state.emit(RunEvent.StepFinished(state.nowMs(), step.id, StepOutcome.CANCELLED, sectionCallId = state.sectionCallId, sectionCallPath = state.sectionCallPath))
                }
                ensureNotCancelled(state)
            }
            val failure = RunFailure(
                code = RunFailureCode.DRIVER_ERROR,
                stepId = step.id,
                path = state.currentPath,
                message = state.visibleError(error.message ?: "Execution dependency failed"),
            )
            state.stepOutcomes[step.id] = StepOutcome.FAILED
            state.emit(RunEvent.StepFinished(state.nowMs(), step.id, StepOutcome.FAILED, sectionCallId = state.sectionCallId, sectionCallPath = state.sectionCallPath))
            throw RunAbort(RunOutcome.FAILED, StepOutcome.FAILED, failure, null)
        }
    }

    private fun executeStepBody(step: ExecutionStep, state: RunState): StepExecution = when (step) {
        is ExecutionStep.RunSection -> {
            check(step.sectionId !in state.activeSections) { "Saved blocks cannot call themselves" }
            val section = state.plan.sections.getValue(step.sectionId)
            check(step.inputs.keys.all { it in section.inputs } && step.outputs.keys.all { it in section.outputs }) { "The sequence's inputs or outputs changed. Review this call." }
            check(hasUniqueValues(step.outputs)) { "Save each output to a different variable" }
            val isIsolatedScope = section.inputs.isNotEmpty() || section.outputs.isNotEmpty()
            val sectionVariables = if (isIsolatedScope) {
                val frame = ScopedVariables(state.plan.initialVariables, initialCapacity = maxOf(4, section.inputs.size * 2))
                for (name in section.inputs) {
                    val declaration = state.plan.variables.getValue(name)
                    val inputOperand = step.inputs[name]
                    val value = inputOperand?.let { resolveOperand(it, state) } ?: declaration.initialValue
                    check(value.variableType() == declaration.type) { "Choose a value with the same type as $name" }
                    if (inputOperand != null) frame.put(name, value)
                }
                frame
            } else {
                null
            }
            step.outputs.forEach { (name, target) -> check(state.plan.variables.getValue(name).type == state.plan.variables.getValue(target).type) { "Choose a variable with the same type as $name" } }

            val callerVariables = if (sectionVariables != null) state.variables else null
            var singleOutputTarget: String? = null
            var singleOutputValue: ScalarValue? = null
            var returnedTargets: Array<String>? = null
            var returnedValues: Array<ScalarValue>? = null
            val previousResults = state.imageResults
            val captures = section.captureAliasValues
            val previousAliases = state.captureAliases
            val previousPath = state.sectionCallPath
            val stepIds = section.stepIdArray
            val previousOutcomes = if (stepIds.isEmpty()) {
                EMPTY_OUTCOMES
            } else {
                Array(stepIds.size) { i ->
                    val id = stepIds[i]
                    val prev = state.stepOutcomes.getValue(id)
                    state.stepOutcomes[id] = StepOutcome.NOT_EXECUTED
                    prev
                }
            }
            var previousJumpIds: ArrayList<String>? = null
            var previousJumpCounts: ArrayList<Int>? = null
            if (state.jumpVisits.isNotEmpty() && stepIds.isNotEmpty()) {
                for (i in stepIds.indices) {
                    val id = stepIds[i]
                    val count = state.jumpVisits.remove(id)
                    if (count != null) {
                        val ids = previousJumpIds ?: ArrayList<String>(4).also { previousJumpIds = it }
                        val counts = previousJumpCounts ?: ArrayList<Int>(4).also { previousJumpCounts = it }
                        ids.add(id)
                        counts.add(count)
                    }
                }
            }

            state.sectionCallPath = if (previousPath.isEmpty()) {
                Collections.singletonList(step.id)
            } else {
                val nextPath = ArrayList<String>(previousPath.size + 1)
                nextPath.addAll(previousPath)
                nextPath.add(step.id)
                Collections.unmodifiableList(nextPath)
            }
            state.activeSections.add(step.sectionId)
            state.captureAliases = section.captureAliases
            state.imageResults = null
            try {
                if (sectionVariables != null) {
                    state.variables = sectionVariables
                }
                if (captures.isNotEmpty()) state.driver.releaseCapturedImages(captures)
                val result = executeSteps(section.steps, state)
                check(result.jumpTargetId == null) { "A section cannot jump outside its body" }
                check(result.control == null || result.control == ControlExit.RETURN_SECTION) { "A saved sequence cannot exit its caller's loop" }
                if (result.halt == null && step.outputs.isNotEmpty()) {
                    val outputCount = step.outputs.size
                    if (outputCount == 1) {
                        val entry = step.outputs.entries.first()
                        singleOutputTarget = entry.value
                        singleOutputValue = state.variables.getValue(entry.key)
                    } else {
                        val targets = arrayOfNulls<String>(outputCount)
                        val values = arrayOfNulls<ScalarValue>(outputCount)
                        var idx = 0
                        for ((name, target) in step.outputs) {
                            targets[idx] = target
                            values[idx] = state.variables.getValue(name)
                            idx++
                        }
                        @Suppress("UNCHECKED_CAST")
                        returnedTargets = targets as Array<String>
                        @Suppress("UNCHECKED_CAST")
                        returnedValues = values as Array<ScalarValue>
                    }
                }
                if (result.control == null) result else result.copy(control = null)
            } finally {
                var cleanupSucceeded = false
                try {
                    if (captures.isNotEmpty()) state.driver.releaseCapturedImages(captures)
                    cleanupSucceeded = true
                } finally {
                    if (callerVariables != null) {
                        state.variables = callerVariables
                        if (cleanupSucceeded && !state.cancellation.isCancellationRequested()) {
                            if (singleOutputTarget != null && singleOutputValue != null) {
                                callerVariables.put(singleOutputTarget, singleOutputValue)
                            } else if (returnedTargets != null && returnedValues != null) {
                                for (i in returnedTargets.indices) {
                                    callerVariables.put(returnedTargets[i], returnedValues[i])
                                }
                            }
                        }
                    }
                    state.imageResults = previousResults
                    state.captureAliases = previousAliases
                    state.sectionCallPath = previousPath
                    state.activeSections.remove(step.sectionId)
                    for (i in stepIds.indices) {
                        state.stepOutcomes[stepIds[i]] = previousOutcomes[i]
                    }
                    if (state.jumpVisits.isNotEmpty() && stepIds.isNotEmpty()) {
                        for (i in stepIds.indices) {
                            state.jumpVisits.remove(stepIds[i])
                        }
                    }
                    val savedJumpIds = previousJumpIds
                    val savedJumpCounts = previousJumpCounts
                    if (savedJumpIds != null && savedJumpCounts != null) {
                        for (i in savedJumpIds.indices) {
                            state.jumpVisits[savedJumpIds[i]] = savedJumpCounts[i]
                        }
                    }
                    state.currentStepId = step.id
                }
            }
        }

        is ExecutionStep.FindImage -> {
            state.imageResults?.remove(step.name.value)
            val viewport = currentViewportOrAbort(state)
            val foreground = state.driver.currentForegroundPackage()
            val positionEpoch = state.positionEpoch
            val observation = state.driver.findImage(step.condition.withCaptureNames(state.captureAliases) as ImagePresentCondition)
            ensureBoundary(state)
            check(currentViewportOrAbort(state) == viewport && state.driver.currentForegroundPackage() == foreground) { "The screen changed during image search. Find the image again." }
            require(observation.matchScore != null && (!observation.result || observation.matchedArea != null)) { "Image search returned an incomplete result" }
            state.mutableImageResults()[step.name.value] = SavedImageResult(observation.copy(matchedArea = observation.matchedArea.takeIf { observation.result }), viewport, foreground, step.condition.capturedBackground == null, positionEpoch)
            state.emit(RunEvent.ConditionEvaluated(state.nowMs(), step.id, "${step.id}/condition", observation.result, observation.matchScore, step.condition.matchThreshold, matchedArea = observation.matchedArea.takeIf { observation.result }, sectionCallId = state.sectionCallId, sectionCallPath = state.sectionCallPath))
            COMPLETED_EXECUTION
        }

        is ExecutionStep.CaptureImage -> {
            state.driver.captureImage(state.captureAliases[step.name] ?: step.name, step.region)
            COMPLETED_EXECUTION
        }

        is ExecutionStep.TapPoint -> {
            val point = dispatchAtViewport(
                state = state,
                map = { viewport -> resolvePoint(step.point, step.imagePosition, viewport, state) },
                dispatch = { point -> state.driver.tap(point) },
            )
            if (step.imagePosition == null) COMPLETED_EXECUTION else StepExecution(StepOutcome.COMPLETED, details = StepCompletionDetails.GestureResult(point))
        }

        is ExecutionStep.TapRegion -> {
            dispatchAtViewport(
                state = state,
                map = { viewport -> ViewportMapper.map(step.resolvedPoint, viewport) },
                dispatch = { point -> state.driver.tap(point) },
            )
            COMPLETED_EXECUTION
        }

        is ExecutionStep.LongPress -> {
            val duration = step.durationVariable?.let { wholeNumberVariable(it, MAX_GESTURE_DURATION_MS, "Hold duration", state, minimum = 1) } ?: step.durationMs.value
            val point = dispatchAtViewport(
                state = state,
                map = { viewport -> resolvePoint(step.point, step.imagePosition, viewport, state) },
                dispatch = { point -> state.driver.longPress(point, duration) },
            )
            if (step.imagePosition != null || step.durationVariable != null) {
                StepExecution(StepOutcome.COMPLETED, details = StepCompletionDetails.GestureResult(point, duration))
            } else {
                COMPLETED_EXECUTION
            }
        }

        is ExecutionStep.SwipePath -> {
            dispatchAtViewport(
                state = state,
                map = { viewport -> ViewportMapper.map(step.points, viewport) },
                dispatch = { points -> state.driver.swipePath(points, step.durationMs.value) },
            )
            COMPLETED_EXECUTION
        }

        is ExecutionStep.Wait -> {
            val variable = step.durationVariable
            val duration = variable?.let { wholeNumberVariable(it, Long.MAX_VALUE, "Wait time", state) } ?: step.durationMs.value
            if (variable == null) {
                state.clock.sleep(duration)
            } else {
                sleepWithControls(duration, state)
            }
            if (variable == null) COMPLETED_EXECUTION else StepExecution(StepOutcome.COMPLETED, details = StepCompletionDetails.WaitDuration(duration))
        }

        is ExecutionStep.StageBoundary -> COMPLETED_EXECUTION

        is ExecutionStep.Jump -> COMPLETED_EXECUTION

        is ExecutionStep.WaitUntil -> {
            awaitCondition(
                condition = step.condition,
                timeoutMs = step.timeoutMs.value,
                pollIntervalMs = step.pollIntervalMs.value,
                stepId = step.id,
                path = "${step.id}/condition",
                state = state,
            )
            COMPLETED_EXECUTION
        }

        is ExecutionStep.IfElse -> {
            val condition = evaluateCondition(step.condition, step.id, "${step.id}/condition", state)
            val branch = if (condition) step.thenSteps else step.elseSteps
            executeSteps(branch, state)
        }

        is ExecutionStep.Repeat -> {
            val count = step.countVariable?.let { wholeNumberVariable(it, state.plan.runLimits.maxLoopIterations.toLong(), "Repeat count", state).toInt() } ?: step.count
            var iterations = 0
            while (iterations < count) {
                ensureBoundary(state)
                val execution = executeSteps(step.bodySteps, state)
                iterations++
                if (execution.halt != null || execution.jumpTargetId != null || execution.control == ControlExit.RETURN_SECTION) return execution
                if (execution.control == ControlExit.BREAK_LOOP) break
            }
            StepExecution(StepOutcome.COMPLETED, details = StepCompletionDetails.LoopResult(iterations))
        }

        is ExecutionStep.While -> {
            var iterations = 0
            var leftLoop = false
            while (iterations < step.maxIterations) {
                ensureBoundary(state)
                val condition = evaluateCondition(step.condition, step.id, "${step.id}/condition", state)
                if (!condition) break
                val execution = executeSteps(step.bodySteps, state)
                iterations++
                if (execution.halt != null || execution.jumpTargetId != null || execution.control == ControlExit.RETURN_SECTION) return execution
                if (execution.control == ControlExit.BREAK_LOOP) {
                    leftLoop = true
                    break
                }
            }
            StepExecution(StepOutcome.COMPLETED, details = StepCompletionDetails.LoopResult(iterations, !leftLoop && iterations == step.maxIterations))
        }

        is ExecutionStep.LaunchApp -> {
            state.positionEpoch++
            state.driver.launchApp(step.packageName)
            awaitForeground(step.packageName, step.foregroundTimeoutMs.value, state)
            state.startupHandoffPending = false
            COMPLETED_EXECUTION
        }

        is ExecutionStep.BreakLoop -> BREAK_LOOP_EXECUTION

        is ExecutionStep.ContinueLoop -> CONTINUE_LOOP_EXECUTION

        is ExecutionStep.ReturnSection -> RETURN_SECTION_EXECUTION

        is ExecutionStep.Stop -> StepExecution(
            outcome = StepOutcome.STOPPED,
            halt = RunHalt(
                outcome = RunOutcome.STOPPED,
                failure = null,
                stopReason = step.reason,
            ),
        )

        is ExecutionStep.SetVariable -> {
            val source = step.source?.let { resolveOperand(it, state) } ?: step.value
            val value = step.calculation?.let { calculation ->
                val left = (source as? NumberValue)?.value ?: invalidVariableValue("Calculations require number values", state)
                val right = (resolveOperand(calculation.operand, state) as? NumberValue)?.value ?: invalidVariableValue("Calculations require number values", state)
                if (right == 0.0 && (calculation.operator == ArithmeticOperator.DIVIDE || calculation.operator == ArithmeticOperator.REMAINDER)) {
                    invalidVariableValue("Cannot divide ${step.name.value} by zero", state)
                }
                val result = when (calculation.operator) {
                    ArithmeticOperator.ADD -> left + right
                    ArithmeticOperator.SUBTRACT -> left - right
                    ArithmeticOperator.MULTIPLY -> left * right
                    ArithmeticOperator.DIVIDE -> left / right
                    ArithmeticOperator.REMAINDER -> left % right
                }
                if (!result.isFinite()) invalidVariableValue("Calculation for ${step.name.value} produced a number too large to use", state)
                NumberValue(result)
            } ?: source
            val previous = state.variables.put(step.name.value, value)
            StepExecution(StepOutcome.COMPLETED, details = StepCompletionDetails.VariableChange(previous, value))
        }
    }

    private fun awaitCondition(
        condition: Condition,
        timeoutMs: Long,
        pollIntervalMs: Long,
        stepId: String,
        path: String,
        state: RunState,
    ) {
        val deadline = deadline(state.nowMs(), timeoutMs)
        while (true) {
            ensureBoundary(state)
            if (evaluateCondition(condition, stepId, path, state)) return
            val remaining = deadline - state.nowMs()
            if (remaining <= 0L) {
                throw RunAbort(
                    outcome = RunOutcome.TIMED_OUT,
                    stepOutcome = StepOutcome.TIMED_OUT,
                    failure = RunFailure(
                        code = RunFailureCode.CONDITION_TIMEOUT,
                        stepId = stepId,
                        path = path,
                        message = "Condition did not become true before its timeout",
                    ),
                    stopReason = null,
                )
            }
            sleepWithControls(min(pollIntervalMs, remaining), state)
        }
    }

    private fun awaitForeground(packageName: com.veyarc.model.PackageName, timeoutMs: Long, state: RunState) {
        val deadline = deadline(state.nowMs(), timeoutMs)
        while (true) {
            ensureBoundary(state)
            if (state.driver.currentForegroundPackage() == packageName) return
            val remaining = deadline - state.nowMs()
            if (remaining <= 0L) {
                throw RunAbort(
                    outcome = RunOutcome.TIMED_OUT,
                    stepOutcome = StepOutcome.TIMED_OUT,
                    failure = RunFailure(
                        code = RunFailureCode.FOREGROUND_TIMEOUT,
                        stepId = state.currentStepId,
                        path = state.currentPath,
                        message = "Application did not reach the foreground before its timeout",
                    ),
                    stopReason = null,
                )
            }
            sleepWithControls(min(FOREGROUND_POLL_INTERVAL_MS, remaining), state)
        }
    }

    private fun evaluateCondition(
        condition: Condition,
        stepId: String,
        path: String,
        state: RunState,
    ): Boolean {
        var observation: ConditionObservation? = null
        var comparison: ComparisonValues? = null
        val result = when (condition) {
            is PixelColorCondition,
            is CapturedImageCondition,
            is ImagePresentCondition,
            is ImageAbsentCondition,
            is OrientationCondition,
            -> state.driver.observe(condition.withCaptureNames(state.captureAliases)).also { observation = it }.result

            is ForegroundPackageCondition -> {
                ensureForeground(state)
                state.driver.currentForegroundPackage() == condition.packageName
            }

            is VariableComparisonCondition -> {
                val values = ComparisonValues(resolveOperand(condition.left, state), resolveOperand(condition.right, state))
                comparison = values
                compare(condition, values)
            }

            is StepResultCondition -> state.stepOutcomes[condition.stepId] == condition.outcome

            is AndCondition -> condition.conditions.allIndexed { index, child ->
                evaluateCondition(child, stepId, "$path/conditions/$index", state)
            }

            is com.veyarc.model.OrCondition -> condition.conditions.anyIndexed { index, child ->
                evaluateCondition(child, stepId, "$path/conditions/$index", state)
            }

            is NotCondition -> !evaluateCondition(condition.condition, stepId, "$path/condition", state)
        }
        state.emit(
            RunEvent.ConditionEvaluated(
                atMs = state.nowMs(),
                stepId = stepId,
                path = path,
                result = result,
                matchScore = observation?.matchScore,
                threshold = observation?.threshold,
                colorMatch = observation?.colorMatch,
                comparison = comparison,
                sectionCallId = state.sectionCallId,
                sectionCallPath = state.sectionCallPath,
            ),
        )
        return result
    }

    private fun compare(condition: VariableComparisonCondition, values: ComparisonValues): Boolean {
        val (left, right) = values
        return when (condition.operator) {
            ComparisonOperator.EQUALS -> scalarEquals(left, right)
            ComparisonOperator.NOT_EQUALS -> !scalarEquals(left, right)
            ComparisonOperator.LESS_THAN -> number(left) < number(right)
            ComparisonOperator.LESS_THAN_OR_EQUAL -> number(left) <= number(right)
            ComparisonOperator.GREATER_THAN -> number(left) > number(right)
            ComparisonOperator.GREATER_THAN_OR_EQUAL -> number(left) >= number(right)
        }
    }

    private fun scalarEquals(
        left: com.veyarc.model.ScalarValue,
        right: com.veyarc.model.ScalarValue,
    ): Boolean = when {
        left is NumberValue && right is NumberValue -> left.value == right.value
        else -> left == right
    }

    private fun resolveOperand(operand: Operand, state: RunState) = when (operand) {
        is ImageResultOperand -> {
            val result = state.imageResults?.get(operand.name.value)?.observation ?: invalidVariableValue("Run Find image for ${operand.name.value} first", state)
            if (operand.field == ImageResultField.FOUND) com.veyarc.model.BooleanValue(result.result) else NumberValue(requireNotNull(result.matchScore))
        }

        is LiteralOperand -> operand.value

        is VariableOperand -> state.variables[operand.name.value] ?: throw RunAbort(
            outcome = RunOutcome.FAILED,
            stepOutcome = StepOutcome.FAILED,
            failure = RunFailure(
                code = RunFailureCode.DRIVER_ERROR,
                stepId = state.currentStepId,
                path = state.currentPath,
                message = "Variable ${operand.name.value} is not available",
            ),
            stopReason = null,
        )
    }

    private fun number(value: com.veyarc.model.ScalarValue): Double = when (value) {
        is NumberValue -> value.value
        else -> throw IllegalStateException("Ordered comparison requires number values")
    }

    private fun resolvePoint(fixed: com.veyarc.model.NormalizedCoordinate, binding: com.veyarc.model.ImagePositionBinding?, viewport: ActiveViewport, state: RunState): DisplayCoordinate {
        if (binding == null) return ViewportMapper.map(fixed, viewport)
        val saved = state.imageResults?.get(binding.name.value) ?: invalidVariableValue("Run Find image for ${binding.name.value} before using its position", state)
        val area = saved.observation.matchedArea?.takeIf { saved.observation.result }
            ?: invalidVariableValue("${binding.name.value} was not found. Find it again before using its position.", state)
        if (!saved.liveScreen) invalidVariableValue("A captured background result cannot control a tap. Find ${binding.name.value} on the current screen.", state)
        if (saved.viewport != viewport || saved.foreground != state.driver.currentForegroundPackage() || saved.positionEpoch != state.positionEpoch) invalidVariableValue("The screen changed or the run was paused. Find ${binding.name.value} again before tapping.", state)
        // Match rectangles use pixel boundaries; touch coordinates use pixel centers.
        val offsetX = binding.offsetXVariable?.let { wholeNumberVariable(it, Int.MAX_VALUE.toLong(), "X offset", state, Int.MIN_VALUE.toLong()) } ?: binding.offsetXPx.toLong()
        val offsetY = binding.offsetYVariable?.let { wholeNumberVariable(it, Int.MAX_VALUE.toLong(), "Y offset", state, Int.MIN_VALUE.toLong()) } ?: binding.offsetYPx.toLong()
        val x = (area.x + area.width / 2) * viewport.widthPx - 0.5 + offsetX
        val y = (area.y + area.height / 2) * viewport.heightPx - 0.5 + offsetY
        if (x !in 0.0..(viewport.widthPx - 1).toDouble() || y !in 0.0..(viewport.heightPx - 1).toDouble()) invalidVariableValue("The image position and offset fall outside the screen. Reduce the offset.", state)
        return DisplayCoordinate(x, y)
    }

    private fun wholeNumberVariable(name: com.veyarc.model.VariableName, maximum: Long, label: String, state: RunState, minimum: Long = 0): Long {
        val value = (resolveOperand(VariableOperand(name), state) as? NumberValue)?.value
            ?: invalidVariableValue("$label requires a number variable", state)
        // Long.MAX_VALUE rounds up as a Double; reject that boundary before conversion.
        val withinMaximum = if (maximum == Long.MAX_VALUE) value < maximum.toDouble() else value <= maximum.toDouble()
        if (value < minimum.toDouble() || value % 1.0 != 0.0 || !withinMaximum) {
            invalidVariableValue("$label uses ${name.value}, which must be a whole number from $minimum to $maximum", state)
        }
        return value.toLong()
    }

    private fun invalidVariableValue(message: String, state: RunState): Nothing = throw RunAbort(
        RunOutcome.FAILED,
        StepOutcome.FAILED,
        RunFailure(RunFailureCode.INVALID_VARIABLE_VALUE, state.currentStepId, state.currentPath, message),
        null,
    )

    private fun ensureBoundary(state: RunState) {
        ensureNotCancelled(state)
        awaitResume(state)
        val now = state.nowMs()
        if (now < state.startedAtMs) {
            throw RunAbort(
                outcome = RunOutcome.FAILED,
                stepOutcome = StepOutcome.FAILED,
                failure = RunFailure(
                    code = RunFailureCode.DRIVER_ERROR,
                    stepId = state.currentStepId,
                    path = state.currentPath,
                    message = "Execution clock moved backwards",
                ),
                stopReason = null,
            )
        }
        currentViewportOrAbort(state)
        ensureForeground(state)
    }

    private fun ensureNotCancelled(state: RunState) {
        if (state.cancellation.isCancellationRequested()) {
            throw RunAbort(
                outcome = RunOutcome.CANCELLED,
                stepOutcome = StepOutcome.CANCELLED,
                failure = RunFailure(
                    code = RunFailureCode.CANCELLATION_REQUESTED,
                    stepId = state.currentStepId,
                    path = state.currentPath,
                    message = "Cancellation was requested",
                ),
                stopReason = null,
            )
        }
    }

    private fun awaitResume(state: RunState) {
        if (!state.pause.isPauseRequested()) {
            if (state.pauseEventPublished) {
                state.emit(RunEvent.Resumed(state.nowMs()))
                state.pauseEventPublished = false
            }
            return
        }
        if (!state.pauseEventPublished) {
            state.positionEpoch++
            state.emit(RunEvent.Paused(state.nowMs()))
            state.pauseEventPublished = true
        }
        while (state.pause.isPauseRequested()) {
            ensureNotCancelled(state)
            state.clock.sleep(PAUSE_POLL_INTERVAL_MS)
        }
        state.emit(RunEvent.Resumed(state.nowMs()))
        state.pauseEventPublished = false
    }

    private fun sleepWithControls(durationMs: Long, state: RunState) {
        var remaining = durationMs
        while (remaining > 0L) {
            ensureBoundary(state)
            val slice = min(PAUSE_POLL_INTERVAL_MS, remaining)
            state.clock.sleep(slice)
            remaining -= slice
        }
    }

    private inline fun <T> dispatchAtViewport(
        state: RunState,
        map: (ActiveViewport) -> T,
        dispatch: (T) -> Unit,
    ): T {
        ensureBoundary(state)
        val before = currentViewportOrAbort(state)
        val mapped = map(before)
        ensureNotCancelled(state)
        dispatch(mapped)
        val after = state.driver.currentViewport()
            ?: throw viewportAbort(
                state = state,
                code = RunFailureCode.VIEWPORT_UNAVAILABLE,
                message = "Active viewport became unavailable during a gesture",
            )
        if (after != before) {
            throw viewportAbort(
                state = state,
                code = RunFailureCode.VIEWPORT_CHANGED_DURING_GESTURE,
                message = "Active viewport changed during a gesture",
            )
        }
        return mapped
    }

    private fun currentViewportOrAbort(state: RunState): ActiveViewport {
        val viewport = state.driver.currentViewport()
            ?: throw viewportAbort(
                state = state,
                code = RunFailureCode.VIEWPORT_UNAVAILABLE,
                message = "Active viewport is unavailable",
            )
        if (viewport.windowMode != ActiveWindowMode.FULL_DISPLAY) {
            throw viewportAbort(
                state = state,
                code = RunFailureCode.UNSUPPORTED_WINDOW_MODE,
                message = "Workflow playback requires full-display mode",
            )
        }
        val initialRotation = state.initialRotationQuarterTurns
        if (initialRotation != null && viewport.rotationQuarterTurns != initialRotation) {
            throw viewportAbort(
                state = state,
                code = RunFailureCode.DISPLAY_ROTATION_CHANGED_DURING_RUN,
                message = "Display rotation changed during the workflow",
            )
        }
        if (viewport.orientation != state.plan.viewport.recordedOrientation) {
            throw viewportAbort(
                state = state,
                code = RunFailureCode.ORIENTATION_MISMATCH,
                message = "Workflow requires ${state.plan.viewport.recordedOrientation.name.lowercase()} orientation",
            )
        }
        if (initialRotation == null) state.initialRotationQuarterTurns = viewport.rotationQuarterTurns
        return viewport
    }

    private fun viewportAbort(
        state: RunState,
        code: RunFailureCode,
        message: String,
    ): RunAbort = RunAbort(
        outcome = RunOutcome.FAILED,
        stepOutcome = StepOutcome.FAILED,
        failure = RunFailure(
            code = code,
            stepId = state.currentStepId,
            path = state.currentPath,
            message = message,
        ),
        stopReason = null,
    )

    private fun ensureForeground(state: RunState) {
        val current = state.driver.currentForegroundPackage()
            ?: throw RunAbort(
                outcome = RunOutcome.FAILED,
                stepOutcome = StepOutcome.FAILED,
                failure = RunFailure(
                    code = RunFailureCode.FOREGROUND_UNAVAILABLE,
                    stepId = state.currentStepId,
                    path = state.currentPath,
                    message = "Current foreground package is unavailable",
                ),
                stopReason = null,
            )
        if (current !in state.plan.allowedPackages) {
            if (state.startupHandoffPending && current == state.startupPackage) return
            throw RunAbort(
                outcome = RunOutcome.FAILED,
                stepOutcome = StepOutcome.FAILED,
                failure = RunFailure(
                    code = RunFailureCode.UNEXPECTED_FOREGROUND_PACKAGE,
                    stepId = state.currentStepId,
                    path = state.currentPath,
                    message = "Foreground package ${current.value} is not declared by the workflow",
                ),
                stopReason = null,
            )
        }
    }

    private fun finish(
        state: RunState,
        outcome: RunOutcome,
        failure: RunFailure?,
        stopReason: StopReason?,
    ): WorkflowRunResult {
        val finished = RunEvent.Finished(state.nowMs(), outcome, failure, stopReason)
        state.emit(finished)
        return WorkflowRunResult(
            outcome = outcome,
            events = state.events?.let(::immutableRuntimeList) ?: listOf(finished),
            stepOutcomes = immutableRuntimeMap(state.stepOutcomes),
            variables = state.variables.toSnapshotMap(),
            failure = failure,
            stopReason = stopReason,
        )
    }

    private fun deadline(startMs: Long, durationMs: Long): Long = if (durationMs > Long.MAX_VALUE - startMs) Long.MAX_VALUE else startMs + durationMs

    private data class SavedImageResult(val observation: ConditionObservation, val viewport: ActiveViewport, val foreground: PackageName?, val liveScreen: Boolean, val positionEpoch: Long)

    private class ScopedVariables(
        private val defaults: Map<String, ScalarValue>,
        initialCapacity: Int = 0,
    ) {
        private var overrides: HashMap<String, ScalarValue>? =
            if (initialCapacity > 0) HashMap(initialCapacity) else null

        operator fun get(name: String): ScalarValue? {
            val map = overrides
            if (map != null) {
                val value = map[name]
                if (value != null) return value
            }
            return defaults[name]
        }

        fun getValue(name: String): ScalarValue = get(name) ?: throw NoSuchElementException("Key $name is missing in the map.")

        fun put(name: String, value: ScalarValue): ScalarValue? {
            val map = overrides ?: HashMap<String, ScalarValue>().also { overrides = it }
            val previous = map.put(name, value)
            return previous ?: defaults[name]
        }

        fun toSnapshotMap(): Map<String, ScalarValue> {
            val map = overrides
            if (map.isNullOrEmpty()) return defaults
            val merged = LinkedHashMap<String, ScalarValue>(defaults.size * 2)
            merged.putAll(defaults)
            merged.putAll(map)
            return Collections.unmodifiableMap(merged)
        }
    }

    private class RunState(
        val plan: ExecutionPlan,
        val driver: AutomationDriver,
        val clock: ExecutionClock,
        val cancellation: CancellationSignal,
        val pause: PauseSignal,
        val eventSink: (RunEvent) -> Unit,
        val startupPackage: PackageName?,
        val startedAtMs: Long,
        retainEvents: Boolean,
    ) {
        val events: MutableList<RunEvent>? = if (retainEvents) mutableListOf() else null
        val stepOutcomes: MutableMap<String, StepOutcome> = LinkedHashMap<String, StepOutcome>().apply {
            populateStepOutcomes(plan.steps, this)
            plan.sections.values.forEach { section ->
                section.stepIds.forEach { put(it, StepOutcome.NOT_EXECUTED) }
            }
        }
        var variables: ScopedVariables = ScopedVariables(plan.initialVariables)
        val jumpVisits = mutableMapOf<String, Int>()
        var imageResults: MutableMap<String, SavedImageResult>? = null
        var sectionCallPath: List<String> = emptyList()
        val sectionCallId: String? get() = sectionCallPath.lastOrNull()
        val activeSections = HashSet<String>()
        var captureAliases: Map<VariableName, VariableName> = emptyMap()
        private var stepIndexMaps: IdentityHashMap<List<ExecutionStep>, Map<String, Int>>? = null
        fun visibleError(message: String): String = captureAliases.entries.fold(message) { text, (original, alias) -> text.replace(alias.value, original.value) }
        var positionEpoch = 0L
        var currentStepId: String? = null
        val currentPath: String get() = currentStepId?.let { "/steps/$it" } ?: "/"
        var startupHandoffPending: Boolean = startupPackage != null && plan.steps.firstOrNull() is ExecutionStep.LaunchApp
        var pauseEventPublished = false
        var initialRotationQuarterTurns: Int? = null

        fun nowMs(): Long = clock.nowMs()

        fun mutableImageResults(): MutableMap<String, SavedImageResult> = imageResults ?: HashMap<String, SavedImageResult>().also { imageResults = it }

        fun stepIndexOf(steps: List<ExecutionStep>, targetId: String): Int {
            val cache = stepIndexMaps ?: IdentityHashMap<List<ExecutionStep>, Map<String, Int>>().also { stepIndexMaps = it }
            val indexMap = cache.getOrPut(steps) {
                HashMap<String, Int>(steps.size * 2).apply {
                    for (i in steps.indices) {
                        putIfAbsent(steps[i].id, i)
                    }
                }
            }
            return indexMap[targetId] ?: -1
        }

        fun emit(event: RunEvent) {
            events?.add(event)
            runCatching { eventSink(event) }
        }
    }

    private enum class ControlExit { BREAK_LOOP, CONTINUE_LOOP, RETURN_SECTION }

    private data class StepExecution(
        val outcome: StepOutcome,
        val halt: RunHalt? = null,
        val jumpTargetId: String? = null,
        val control: ControlExit? = null,
        val details: StepCompletionDetails? = null,
    )

    private data class RunHalt(
        val outcome: RunOutcome,
        val failure: RunFailure?,
        val stopReason: StopReason?,
    )

    private class RunAbort(
        val outcome: RunOutcome,
        val stepOutcome: StepOutcome,
        val failure: RunFailure,
        val stopReason: StopReason?,
    ) : RuntimeException(null, null, false, false)

    private companion object {
        const val FOREGROUND_POLL_INTERVAL_MS = 50L
        const val PAUSE_POLL_INTERVAL_MS = 50L
        val COMPLETED_EXECUTION = StepExecution(StepOutcome.COMPLETED)
        val BREAK_LOOP_EXECUTION = StepExecution(StepOutcome.COMPLETED, control = ControlExit.BREAK_LOOP)
        val CONTINUE_LOOP_EXECUTION = StepExecution(StepOutcome.COMPLETED, control = ControlExit.CONTINUE_LOOP)
        val RETURN_SECTION_EXECUTION = StepExecution(StepOutcome.COMPLETED, control = ControlExit.RETURN_SECTION)
        val EMPTY_OUTCOMES = emptyArray<StepOutcome>()

        fun hasUniqueValues(values: Map<String, String>): Boolean {
            val size = values.size
            if (size <= 1) return true
            if (size == 2) {
                val iterator = values.values.iterator()
                return iterator.next() != iterator.next()
            }
            val seen = HashSet<String>(size * 2)
            for (value in values.values) {
                if (!seen.add(value)) return false
            }
            return true
        }

        fun populateStepOutcomes(steps: List<ExecutionStep>, out: MutableMap<String, StepOutcome>) {
            for (step in steps) {
                if (step !is ExecutionStep.StageBoundary) out[step.id] = StepOutcome.NOT_EXECUTED
                when (step) {
                    is ExecutionStep.IfElse -> {
                        populateStepOutcomes(step.thenSteps, out)
                        populateStepOutcomes(step.elseSteps, out)
                    }

                    is ExecutionStep.Repeat -> populateStepOutcomes(step.bodySteps, out)

                    is ExecutionStep.While -> populateStepOutcomes(step.bodySteps, out)

                    else -> Unit
                }
            }
        }

        private fun <T> Iterable<T>.allIndexed(predicate: (Int, T) -> Boolean): Boolean {
            forEachIndexed { index, value ->
                if (!predicate(index, value)) return false
            }
            return true
        }

        private fun <T> Iterable<T>.anyIndexed(predicate: (Int, T) -> Boolean): Boolean {
            forEachIndexed { index, value ->
                if (predicate(index, value)) return true
            }
            return false
        }
    }
}
