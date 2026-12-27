package com.veyarc.model

import java.util.IdentityHashMap

/** Cross-field and cross-reference checks for an editable workflow document. */
object WorkflowValidator {
    fun validate(document: WorkflowDocument): List<ValidationError> {
        val errors = mutableListOf<ValidationError>()
        val sections = document.steps.reusableSections()
        val topLevelFirstIndexById = HashMap<String, Int>(document.steps.size * 2)
        for (i in document.steps.indices) {
            topLevelFirstIndexById.putIfAbsent(document.steps[i].id, i)
        }
        val context = ValidationContext(
            document = document,
            sections = sections,
            declaredAssets = document.assets.associateBy { it.assetId.value },
            errors = errors,
        )

        if (sections.size > 1) {
            sections.values.groupBy { it.name.trim().lowercase() }.values.forEach { group ->
                if (group.size > 1) {
                    group.forEach { section ->
                        errors += error(
                            ValidationErrorCode.INVALID_SECTION,
                            "/steps/${document.steps.indexOf(section)}/name",
                            "Choose a different section name",
                        )
                    }
                }
            }
        }
        if (sections.isNotEmpty()) {
            document.steps.cyclicSections(sections, context::resolveSectionBody).forEach { id ->
                errors += error(
                    ValidationErrorCode.INVALID_SECTION,
                    "/steps/${topLevelFirstIndexById[id] ?: -1}",
                    "Saved blocks cannot call themselves or form a circular reference",
                )
            }
        }

        val allStepIds = linkedSetOf<String>()
        val duplicateStepIds = mutableSetOf<String>()
        val rootVisibleStepIds = HashSet<String>(document.steps.size * 2)
        val runtimeCaptures = LinkedHashMap<String, MutableList<CaptureImage>>()
        val imageSearchNames = HashSet<String>()
        collectDocumentIndex(
            steps = document.steps,
            insideSectionDeclaration = false,
            allStepIds = allStepIds,
            duplicateStepIds = duplicateStepIds,
            visibleStepIds = rootVisibleStepIds,
            runtimeCaptures = runtimeCaptures,
            imageSearchNames = imageSearchNames,
        )
        context.imageSearchNames = imageSearchNames

        val imageSearchScopes = document.steps.imageSearchesByStep()
        fun validateImageResultOrder(
            items: List<WorkflowStep>,
            path: String,
            scopes: Map<String, Map<String, List<FindImage>>> = imageSearchScopes,
        ) {
            items.forEachIndexed { index, step ->
                val stepPath = "$path/$index"
                val resultNames = step.imageResultNames()
                if (resultNames.isNotEmpty()) {
                    val stepScope = scopes[step.id]
                    for (name in resultNames) {
                        if (stepScope == null || name.value !in stepScope) {
                            errors += error(
                                if (name.value in imageSearchNames) ValidationErrorCode.FORWARD_STEP_REFERENCE else ValidationErrorCode.MISSING_VARIABLE,
                                stepPath,
                                "Find image for ${name.value} must appear before this block on the same execution path.",
                            )
                        }
                    }
                }
                when (step) {
                    is ReusableSection -> {
                        val body = context.resolveSectionBody(step).orEmpty()
                        if (body.isNotEmpty()) {
                            validateImageResultOrder(body, "$stepPath/bodySteps", body.imageSearchesByStep())
                        }
                    }

                    is IfElse -> {
                        validateImageResultOrder(step.thenSteps, "$stepPath/thenSteps", scopes)
                        validateImageResultOrder(step.elseSteps, "$stepPath/elseSteps", scopes)
                    }

                    is Repeat -> validateImageResultOrder(step.bodySteps, "$stepPath/bodySteps", scopes)

                    is WhileStep -> validateImageResultOrder(step.bodySteps, "$stepPath/bodySteps", scopes)

                    else -> Unit
                }
            }
        }
        validateImageResultOrder(document.steps, "/steps")

        if (document.schemaVersion != WorkflowDocument.CURRENT_SCHEMA_VERSION) {
            errors += error(
                ValidationErrorCode.UNSUPPORTED_SCHEMA_VERSION,
                "/schemaVersion",
                "Only schema version ${WorkflowDocument.CURRENT_SCHEMA_VERSION} is supported",
            )
        }

        val allowedPackageSet = HashSet<PackageName>(document.allowedPackages.size * 2)
        val reportedDuplicatePackages = HashSet<String>()
        for (pkg in document.allowedPackages) {
            if (!allowedPackageSet.add(pkg) && reportedDuplicatePackages.add(pkg.value)) {
                errors += error(
                    ValidationErrorCode.DUPLICATE_PACKAGE,
                    "/allowedPackages",
                    "Package ${pkg.value} is listed more than once",
                )
            }
        }
        context.allowedPackageSet = allowedPackageSet

        document.variables.forEach { (name, declaration) ->
            if (!runCatching { VariableName(name) }.isSuccess) {
                errors += error(
                    ValidationErrorCode.INVALID_VARIABLE_NAME,
                    "/variables/${escape(name)}",
                    "Variable name is invalid",
                )
            }
            if (declaration.type != declaration.initialValue.variableType()) {
                errors += error(
                    ValidationErrorCode.VARIABLE_TYPE_MISMATCH,
                    "/variables/${escape(name)}",
                    "Variable type must match its initial value",
                )
            }
        }

        duplicateStepIds.forEach { duplicate ->
            errors += error(
                ValidationErrorCode.DUPLICATE_STEP_ID,
                "/steps",
                "Step ID $duplicate occurs more than once",
            )
        }

        val seenAssetIds = HashSet<String>(document.assets.size * 2)
        val reportedDuplicateAssetIds = HashSet<String>()
        val seenAssetNames = HashSet<String>(document.assets.size * 2)
        val reportedDuplicateAssetNames = HashSet<String>()
        document.assets.forEachIndexed { index, asset ->
            if (!seenAssetIds.add(asset.assetId.value) && reportedDuplicateAssetIds.add(asset.assetId.value)) {
                errors += error(
                    ValidationErrorCode.DUPLICATE_ASSET,
                    "/assets",
                    "Asset ${asset.assetId.value} is listed more than once",
                )
            }
            asset.displayName?.let { name ->
                if (name.isBlank() || name.length > 64) {
                    errors += error(
                        ValidationErrorCode.INVALID_ASSET_NAME,
                        "/assets/$index/displayName",
                        "Template name must be 1 to 64 characters",
                    )
                }
                val normalized = name.trim().lowercase()
                if (!seenAssetNames.add(normalized) && reportedDuplicateAssetNames.add(normalized)) {
                    errors += error(
                        ValidationErrorCode.DUPLICATE_ASSET_NAME,
                        "/assets",
                        "Template name $normalized is used more than once",
                    )
                }
            }
        }

        val seenStepIds = HashSet<String>(document.steps.size * 2)
        validateSteps(
            steps = document.steps,
            path = "/steps",
            depth = 1,
            context = context,
            runtimeCaptures = runtimeCaptures,
            allStepIds = rootVisibleStepIds,
            seenStepIds = seenStepIds,
            availableJumpTargets = HashSet(document.steps.size * 2),
        )

        context.referencedAssets
            .filterNot(context.declaredAssets::containsKey)
            .forEach { missing ->
                errors += error(
                    ValidationErrorCode.MISSING_ASSET,
                    "/assets",
                    "Asset $missing is referenced but not declared",
                )
            }
        return errors.sortedWith(compareBy<ValidationError> { it.path }.thenBy { it.code.name })
    }

    private fun collectDocumentIndex(
        steps: List<WorkflowStep>,
        insideSectionDeclaration: Boolean,
        allStepIds: MutableSet<String>,
        duplicateStepIds: MutableSet<String>,
        visibleStepIds: MutableSet<String>,
        runtimeCaptures: MutableMap<String, MutableList<CaptureImage>>,
        imageSearchNames: MutableSet<String>,
    ) {
        for (step in steps) {
            if (!allStepIds.add(step.id)) {
                duplicateStepIds += step.id
            }
            if (!insideSectionDeclaration && step !is ReusableSection) {
                visibleStepIds += step.id
                when (step) {
                    is CaptureImage -> runtimeCaptures.getOrPut(step.name.value) { mutableListOf() }.add(step)
                    is FindImage -> imageSearchNames += step.name.value
                    else -> Unit
                }
            }
            when (step) {
                is ReusableSection -> collectDocumentIndex(
                    step.bodySteps,
                    insideSectionDeclaration = true,
                    allStepIds = allStepIds,
                    duplicateStepIds = duplicateStepIds,
                    visibleStepIds = visibleStepIds,
                    runtimeCaptures = runtimeCaptures,
                    imageSearchNames = imageSearchNames,
                )

                is IfElse -> {
                    collectDocumentIndex(step.thenSteps, insideSectionDeclaration, allStepIds, duplicateStepIds, visibleStepIds, runtimeCaptures, imageSearchNames)
                    collectDocumentIndex(step.elseSteps, insideSectionDeclaration, allStepIds, duplicateStepIds, visibleStepIds, runtimeCaptures, imageSearchNames)
                }

                is Repeat -> collectDocumentIndex(step.bodySteps, insideSectionDeclaration, allStepIds, duplicateStepIds, visibleStepIds, runtimeCaptures, imageSearchNames)

                is WhileStep -> collectDocumentIndex(step.bodySteps, insideSectionDeclaration, allStepIds, duplicateStepIds, visibleStepIds, runtimeCaptures, imageSearchNames)

                else -> Unit
            }
        }
    }

    private fun validateSteps(
        steps: List<WorkflowStep>,
        path: String,
        depth: Int,
        context: ValidationContext,
        runtimeCaptures: Map<String, List<CaptureImage>>,
        allStepIds: Set<String>,
        seenStepIds: MutableSet<String>,
        availableJumpTargets: MutableSet<String>,
        insideSection: Boolean = false,
        loopDepth: Int = 0,
    ) {
        val document = context.document
        val errors = context.errors
        if (depth > document.runLimits.maxNestingDepth) {
            errors += error(
                ValidationErrorCode.LIMIT_EXCEEDED,
                path,
                "Workflow nesting depth exceeds maxNestingDepth",
            )
        }
        val addedJumpTargets = ArrayList<String>(steps.size)
        for (step in steps) {
            if (step !is ReusableSection && availableJumpTargets.add(step.id)) {
                addedJumpTargets.add(step.id)
            }
        }
        try {
            steps.forEachIndexed { index, step ->
                val stepPath = "$path/$index"
                step.backgroundAssetId()?.let { validateImageAsset(it, "$stepPath/backgroundAssetId", AssetKind.IMAGE_TEMPLATE, context) }
                val imagePosition = when (step) {
                    is TapPoint -> step.imagePosition
                    is LongPress -> step.imagePosition
                    else -> null
                }
                imagePosition?.offsetXVariable?.let { validateNumberVariable(it, "$stepPath/imagePosition/offsetXVariable", context) }
                imagePosition?.offsetYVariable?.let { validateNumberVariable(it, "$stepPath/imagePosition/offsetYVariable", context) }
                var resolvedSectionBody: List<WorkflowStep>? = null
                when (step) {
                    is ReusableSection -> {
                        if (depth != 1 || insideSection) errors += error(ValidationErrorCode.INVALID_SECTION, stepPath, "Keep reusable sections at the workflow's top level")
                        for (name in step.inputs) {
                            if (name !in document.variables) errors += error(ValidationErrorCode.MISSING_VARIABLE, "$stepPath/inputs", "Add $name to Variables or remove it from this sequence's inputs and outputs")
                        }
                        for (name in step.outputs) {
                            if (name !in document.variables) errors += error(ValidationErrorCode.MISSING_VARIABLE, "$stepPath/inputs", "Add $name to Variables or remove it from this sequence's inputs and outputs")
                        }
                        val body = context.resolveSectionBody(step)
                        resolvedSectionBody = body
                        if (body == null) {
                            errors += error(ValidationErrorCode.INVALID_SECTION, stepPath, "Choose existing start and end blocks in order, on the same level")
                        } else if (body.none { it !is StageBoundary }) {
                            errors += error(ValidationErrorCode.INVALID_SECTION, "$stepPath/bodySteps", "Choose at least one action to save")
                        }
                    }

                    is RunSection -> {
                        val section = context.sections[step.sectionId]
                        if (section == null) {
                            errors += error(ValidationErrorCode.UNKNOWN_STEP_REFERENCE, "$stepPath/sectionId", "Choose a reusable section from this workflow")
                        } else {
                            step.inputs.forEach { (name, source) ->
                                val type = operandType(source, "$stepPath/inputs/$name", context)
                                if (name !in section.inputs) errors += error(ValidationErrorCode.INVALID_SECTION, "$stepPath/inputs/$name", "Remove $name from this call; it is not an input of ${section.name}")
                                if (type != null && type != document.variables[name]?.type) errors += error(ValidationErrorCode.VARIABLE_TYPE_MISMATCH, "$stepPath/inputs/$name", "Choose a value with the same type as $name")
                            }
                            step.outputs.forEach { (name, target) ->
                                val type = document.variables[target]?.type
                                if (name !in section.outputs) errors += error(ValidationErrorCode.INVALID_SECTION, "$stepPath/outputs/$name", "Remove $name from this call; it is not an output of ${section.name}")
                                if (type == null) {
                                    errors += error(ValidationErrorCode.MISSING_VARIABLE, "$stepPath/outputs/$name", "Choose an existing variable to receive $name")
                                } else if (type != document.variables[name]?.type) {
                                    errors += error(ValidationErrorCode.VARIABLE_TYPE_MISMATCH, "$stepPath/outputs/$name", "Choose a variable with the same type as $name")
                                }
                            }
                            if (hasDuplicateValues(step.outputs)) errors += error(ValidationErrorCode.INVALID_SECTION, "$stepPath/outputs", "Save each output to a different variable")
                        }
                    }

                    is BreakLoop, is ContinueLoop -> if (loopDepth == 0) {
                        errors += error(ValidationErrorCode.INVALID_CONTROL_FLOW, stepPath, "Put this block inside a Repeat or While in the same sequence")
                    }

                    is ReturnSection -> if (!insideSection) {
                        errors += error(ValidationErrorCode.INVALID_CONTROL_FLOW, stepPath, "Put Finish sequence inside saved blocks. Use Stop to end the workflow.")
                    }

                    is FindImage -> validateCondition(step.condition, "$stepPath/condition", context, runtimeCaptures, allStepIds, seenStepIds)

                    is WaitUntil -> validateCondition(
                        condition = step.condition,
                        path = "$stepPath/condition",
                        context = context,
                        runtimeCaptures = runtimeCaptures,
                        allStepIds = allStepIds,
                        seenStepIds = seenStepIds,
                    )

                    is IfElse -> validateCondition(
                        condition = step.condition,
                        path = "$stepPath/condition",
                        context = context,
                        runtimeCaptures = runtimeCaptures,
                        allStepIds = allStepIds,
                        seenStepIds = seenStepIds,
                    )

                    is WhileStep -> {
                        validateCondition(
                            condition = step.condition,
                            path = "$stepPath/condition",
                            context = context,
                            runtimeCaptures = runtimeCaptures,
                            allStepIds = allStepIds,
                            seenStepIds = seenStepIds,
                        )
                        if (step.maxIterations > document.runLimits.maxLoopIterations) {
                            errors += error(
                                ValidationErrorCode.LIMIT_EXCEEDED,
                                "$stepPath/maxIterations",
                                "While maxIterations exceeds maxLoopIterations",
                            )
                        }
                    }

                    is Repeat -> {
                        step.countVariable?.let { validateNumberVariable(it, "$stepPath/countVariable", context) }
                        if (step.countVariable == null && step.count > document.runLimits.maxLoopIterations) {
                            errors += error(
                                ValidationErrorCode.LIMIT_EXCEEDED,
                                "$stepPath/count",
                                "Repeat count exceeds maxLoopIterations",
                            )
                        }
                    }

                    is Jump -> {
                        if (step.targetStepId == step.id || step.targetStepId !in availableJumpTargets) {
                            errors += error(
                                ValidationErrorCode.UNKNOWN_STEP_REFERENCE,
                                "$stepPath/targetStepId",
                                "Go to must target another block or boundary in this nest or an enclosing level",
                            )
                        }
                        if (step.maxVisits > document.runLimits.maxLoopIterations) {
                            errors += error(
                                ValidationErrorCode.LIMIT_EXCEEDED,
                                "$stepPath/maxVisits",
                                "Jump count exceeds maxLoopIterations",
                            )
                        }
                    }

                    is SwipePath -> {
                        if (step.points.size > document.runLimits.maxPathPoints) {
                            errors += error(
                                ValidationErrorCode.LIMIT_EXCEEDED,
                                "$stepPath/points",
                                "Path point count exceeds maxPathPoints",
                            )
                        }
                    }

                    is LaunchApp -> validatePackage(step.packageName, "$stepPath/packageName", context)

                    is SetVariable -> validateSetVariable(step, stepPath, context)

                    is Wait -> step.durationVariable?.let { validateNumberVariable(it, "$stepPath/durationVariable", context) }

                    is LongPress -> step.durationVariable?.let { validateNumberVariable(it, "$stepPath/durationVariable", context) }

                    is CaptureImage, is StageBoundary, is Stop, is TapPoint, is TapRegion -> Unit
                }

                seenStepIds += step.id
                when (step) {
                    is ReusableSection -> {
                        val body = resolvedSectionBody.orEmpty()
                        val sectionCaptures = if (body.isEmpty()) emptyMap() else body.capturedImages()
                        val sectionVisibleStepIds = if (body.isEmpty()) emptySet() else visibleStepIds(body)
                        validateSteps(
                            steps = body,
                            path = "$stepPath/bodySteps",
                            depth = if (depth == 1) 1 else depth + 1,
                            context = context,
                            runtimeCaptures = sectionCaptures,
                            allStepIds = sectionVisibleStepIds,
                            seenStepIds = HashSet(body.size * 2),
                            availableJumpTargets = HashSet(body.size * 2),
                            insideSection = true,
                        )
                    }

                    is IfElse -> {
                        validateSteps(
                            step.thenSteps,
                            "$stepPath/thenSteps",
                            depth + 1,
                            context,
                            runtimeCaptures,
                            allStepIds,
                            seenStepIds,
                            availableJumpTargets,
                            insideSection,
                            loopDepth,
                        )
                        validateSteps(
                            step.elseSteps,
                            "$stepPath/elseSteps",
                            depth + 1,
                            context,
                            runtimeCaptures,
                            allStepIds,
                            seenStepIds,
                            availableJumpTargets,
                            insideSection,
                            loopDepth,
                        )
                    }

                    is Repeat -> validateSteps(
                        step.bodySteps,
                        "$stepPath/bodySteps",
                        depth + 1,
                        context,
                        runtimeCaptures,
                        allStepIds,
                        seenStepIds,
                        availableJumpTargets,
                        insideSection,
                        loopDepth + 1,
                    )

                    is WhileStep -> validateSteps(
                        step.bodySteps,
                        "$stepPath/bodySteps",
                        depth + 1,
                        context,
                        runtimeCaptures,
                        allStepIds,
                        seenStepIds,
                        availableJumpTargets,
                        insideSection,
                        loopDepth + 1,
                    )

                    else -> Unit
                }
            }
        } finally {
            for (i in 0 until addedJumpTargets.size) {
                availableJumpTargets.remove(addedJumpTargets[i])
            }
        }
    }

    private fun visibleStepIds(steps: List<WorkflowStep>): Set<String> = HashSet<String>(steps.size * 2).apply {
        fun visit(items: List<WorkflowStep>) {
            for (step in items) {
                if (step is ReusableSection) continue
                add(step.id)
                when (step) {
                    is IfElse -> {
                        visit(step.thenSteps)
                        visit(step.elseSteps)
                    }

                    is Repeat -> visit(step.bodySteps)

                    is WhileStep -> visit(step.bodySteps)

                    else -> Unit
                }
            }
        }
        visit(steps)
    }

    private fun validateCondition(
        condition: Condition,
        path: String,
        context: ValidationContext,
        runtimeCaptures: Map<String, List<CaptureImage>>,
        allStepIds: Set<String>,
        seenStepIds: Set<String>,
    ) {
        val document = context.document
        val errors = context.errors
        condition.capturedBackgroundName()?.let { errors += error(ValidationErrorCode.WRONG_ASSET_KIND, "$path/capturedBackground", "Captured images cannot be visual backgrounds. Choose a saved preview; checks use the current screen.") }
        if (condition.capturedImageName() != null) {
            condition.capturedTargetIssue(runtimeCaptures, document.viewport.recordedWidthPx, document.viewport.recordedHeightPx)?.let { errors += error(ValidationErrorCode.LIMIT_EXCEEDED, "$path/region", it) }
        }
        condition.backgroundAssetId()?.let { validateImageAsset(it, "$path/backgroundAssetId", AssetKind.IMAGE_TEMPLATE, context) }
        when (condition) {
            is CapturedImageCondition -> validateCondition(condition.integratedImageCondition(), path, context, runtimeCaptures, allStepIds, seenStepIds)

            is PixelColorCondition -> Unit

            is ImagePresentCondition -> validateVisualImage(condition.assetId, condition.capturedImage, condition.region, condition.matchMode == ImageMatchMode.SCREEN_STATE, path, context, runtimeCaptures)

            is ImageAbsentCondition -> validateVisualImage(condition.assetId, condition.capturedImage, condition.region, false, path, context, runtimeCaptures)

            is ForegroundPackageCondition -> validatePackage(condition.packageName, "$path/packageName", context)

            is OrientationCondition -> Unit

            is VariableComparisonCondition -> validateComparison(condition, path, context)

            is StepResultCondition -> {
                when {
                    condition.stepId !in allStepIds ->
                        errors += error(
                            ValidationErrorCode.UNKNOWN_STEP_REFERENCE,
                            "$path/stepId",
                            "Referenced step does not exist",
                        )

                    condition.stepId !in seenStepIds ->
                        errors += error(
                            ValidationErrorCode.FORWARD_STEP_REFERENCE,
                            "$path/stepId",
                            "Referenced step must appear earlier in document traversal order",
                        )
                }
            }

            is AndCondition -> {
                if (condition.conditions.size < 2) {
                    errors += error(
                        ValidationErrorCode.INVALID_LOGICAL_ARITY,
                        path,
                        "And requires at least two conditions",
                    )
                }
                condition.conditions.forEachIndexed { index, child ->
                    validateCondition(
                        child,
                        "$path/conditions/$index",
                        context,
                        runtimeCaptures,
                        allStepIds,
                        seenStepIds,
                    )
                }
            }

            is OrCondition -> {
                if (condition.conditions.size < 2) {
                    errors += error(
                        ValidationErrorCode.INVALID_LOGICAL_ARITY,
                        path,
                        "Or requires at least two conditions",
                    )
                }
                condition.conditions.forEachIndexed { index, child ->
                    validateCondition(
                        child,
                        "$path/conditions/$index",
                        context,
                        runtimeCaptures,
                        allStepIds,
                        seenStepIds,
                    )
                }
            }

            is NotCondition -> validateCondition(
                condition.condition,
                "$path/condition",
                context,
                runtimeCaptures,
                allStepIds,
                seenStepIds,
            )
        }
    }

    private fun captureDimensions(
        name: VariableName,
        path: String,
        document: WorkflowDocument,
        captures: Map<String, List<CaptureImage>>,
        errors: MutableList<ValidationError>,
    ): List<Pair<Int, Int>> {
        val definitions = captures[name.value]
        if (definitions.isNullOrEmpty()) errors += error(ValidationErrorCode.MISSING_VARIABLE, path, "Add a Capture image block for ${name.value}")
        fun span(start: Double, size: Double, pixels: Int) = kotlin.math.ceil((start + size) * pixels).toInt().coerceAtMost(pixels) - kotlin.math.floor(start * pixels).toInt()
        return definitions.orEmpty().map { span(it.region.x, it.region.width, document.viewport.recordedWidthPx) to span(it.region.y, it.region.height, document.viewport.recordedHeightPx) }.distinct()
    }

    private fun validateVisualImage(
        assetId: AssetId?,
        captured: VariableName?,
        region: NormalizedRect,
        screenState: Boolean,
        path: String,
        context: ValidationContext,
        captures: Map<String, List<CaptureImage>>,
    ) {
        val document = context.document
        val errors = context.errors
        if ((assetId == null) == (captured == null)) errors += error(ValidationErrorCode.MISSING_ASSET, path, "Choose one saved or captured target image.")
        val bw = document.viewport.recordedWidthPx
        val bh = document.viewport.recordedHeightPx
        val rw = kotlin.math.ceil((region.x + region.width) * bw).toInt().coerceAtMost(bw) - kotlin.math.floor(region.x * bw).toInt()
        val rh = kotlin.math.ceil((region.y + region.height) * bh).toInt().coerceAtMost(bh) - kotlin.math.floor(region.y * bh).toInt()
        if (captured != null) {
            val sizes = captureDimensions(captured, "$path/capturedImage", document, captures, errors)
            for ((w, h) in sizes) {
                val invalid = if (screenState) w != bw || h != bh else w > rw || h > rh
                if (invalid) errors += error(ValidationErrorCode.LIMIT_EXCEEDED, "$path/region", if (screenState) "The target image must match the $bw × $bh px background size." else "The $w × $h px image cannot fit the $rw × $rh px search area. Enlarge the area or use a smaller crop.")
            }
        } else if (assetId != null) {
            validateImageAsset(assetId, path, AssetKind.IMAGE_TEMPLATE, context)
            val image = context.declaredAssets[assetId.value]
            val w = image?.widthPx
            val h = image?.heightPx
            if (w != null && h != null) {
                val invalid = if (screenState) w != bw || h != bh else w > rw || h > rh
                if (invalid) errors += error(ValidationErrorCode.LIMIT_EXCEEDED, "$path/region", if (screenState) "The target image must match the $bw × $bh px background size." else "The $w × $h px image cannot fit the $rw × $rh px search area. Enlarge the area or use a smaller crop.")
            }
        }
    }

    private fun validateImageAsset(
        assetId: AssetId,
        path: String,
        expectedKind: AssetKind,
        context: ValidationContext,
    ) {
        context.referencedAssets += assetId.value
        val asset = context.declaredAssets[assetId.value]
        if (asset != null && asset.kind != expectedKind) {
            context.errors += error(
                ValidationErrorCode.WRONG_ASSET_KIND,
                "$path/assetId",
                "Asset kind does not support this condition",
            )
        }
    }

    private fun validateSetVariable(
        step: SetVariable,
        path: String,
        context: ValidationContext,
    ) {
        val document = context.document
        val errors = context.errors
        val declaration = document.variables[step.name.value]
        if (declaration == null) {
            errors += error(
                ValidationErrorCode.MISSING_VARIABLE,
                "$path/name",
                "Variable is not declared",
            )
        } else if (declaration.type != step.value.variableType()) {
            errors += error(
                ValidationErrorCode.VARIABLE_TYPE_MISMATCH,
                "$path/value",
                "Assigned value does not match the declared variable type",
            )
        }
        val sourceType = step.source?.let { operandType(it, "$path/source", context) } ?: step.value.variableType()
        if (declaration != null && sourceType != declaration.type) {
            errors += error(ValidationErrorCode.VARIABLE_TYPE_MISMATCH, "$path/source", "Source must match the assigned variable's type")
        }
        step.calculation?.let { calculation ->
            val rightType = operandType(calculation.operand, "$path/calculation/operand", context)
            if (declaration?.type != VariableType.NUMBER || sourceType != VariableType.NUMBER || rightType != VariableType.NUMBER) {
                errors += error(ValidationErrorCode.VARIABLE_TYPE_MISMATCH, "$path/calculation", "Calculations require number values and a number variable")
            }
        }
    }

    private fun validateNumberVariable(name: VariableName, path: String, context: ValidationContext) {
        if (operandType(VariableOperand(name), path, context)?.let { it != VariableType.NUMBER } == true) {
            context.errors += error(ValidationErrorCode.VARIABLE_TYPE_MISMATCH, path, "Choose a number variable")
        }
    }

    private fun validateComparison(
        condition: VariableComparisonCondition,
        path: String,
        context: ValidationContext,
    ) {
        val leftType = operandType(condition.left, "$path/left", context)
        val rightType = operandType(condition.right, "$path/right", context)
        if (leftType != null && rightType != null && leftType != rightType) {
            context.errors += error(
                ValidationErrorCode.VARIABLE_TYPE_MISMATCH,
                path,
                "Comparison operands must have the same type",
            )
        }
        if (isOrderedComparison(condition.operator) && (leftType != VariableType.NUMBER || rightType != VariableType.NUMBER)) {
            context.errors += error(
                ValidationErrorCode.ORDERED_COMPARISON_REQUIRES_NUMBER,
                path,
                "Ordered comparisons require number operands",
            )
        }
    }

    private fun isOrderedComparison(operator: ComparisonOperator): Boolean = when (operator) {
        ComparisonOperator.LESS_THAN,
        ComparisonOperator.LESS_THAN_OR_EQUAL,
        ComparisonOperator.GREATER_THAN,
        ComparisonOperator.GREATER_THAN_OR_EQUAL,
        -> true

        ComparisonOperator.EQUALS,
        ComparisonOperator.NOT_EQUALS,
        -> false
    }

    private fun operandType(
        operand: Operand,
        path: String,
        context: ValidationContext,
    ): VariableType? = when (operand) {
        is ImageResultOperand -> {
            if (operand.name.value !in context.imageSearchNames) {
                context.errors += error(ValidationErrorCode.MISSING_VARIABLE, path, "Add a Find image block for ${operand.name.value}")
            }
            if (operand.field == ImageResultField.FOUND) VariableType.BOOLEAN else VariableType.NUMBER
        }

        is LiteralOperand -> operand.value.variableType()

        is VariableOperand -> context.document.variables[operand.name.value]?.type ?: run {
            context.errors += error(
                ValidationErrorCode.MISSING_VARIABLE,
                "$path/name",
                "Variable is not declared",
            )
            null
        }
    }

    private fun validatePackage(
        packageName: PackageName,
        path: String,
        context: ValidationContext,
    ) {
        if (packageName !in context.allowedPackageSet) {
            context.errors += error(
                ValidationErrorCode.PACKAGE_NOT_ALLOWED,
                path,
                "Package must appear in allowedPackages",
            )
        }
    }

    private fun hasDuplicateValues(values: Map<String, String>): Boolean {
        val size = values.size
        if (size <= 1) return false
        if (size == 2) {
            val iterator = values.values.iterator()
            return iterator.next() == iterator.next()
        }
        val seen = HashSet<String>(size * 2)
        for (value in values.values) {
            if (!seen.add(value)) return true
        }
        return false
    }

    private class ValidationContext(
        val document: WorkflowDocument,
        val sections: Map<String, ReusableSection>,
        val declaredAssets: Map<String, AssetReference>,
        val errors: MutableList<ValidationError>,
    ) {
        val referencedAssets = HashSet<String>()
        var imageSearchNames: Set<String> = emptySet()
        var allowedPackageSet: Set<PackageName> = emptySet()
        private var rangeResolver: StepRangeResolver? = null
        private val resolvedSectionBodies = IdentityHashMap<ReusableSection, List<WorkflowStep>?>()

        fun resolveSectionBody(section: ReusableSection): List<WorkflowStep>? {
            if (!section.isLinked) return section.bodySteps
            if (resolvedSectionBodies.containsKey(section)) return resolvedSectionBodies[section]
            val resolver = rangeResolver ?: StepRangeResolver(document.steps).also { rangeResolver = it }
            val body = resolver.resolveBody(section)
            resolvedSectionBodies[section] = body
            return body
        }
    }

    private fun error(code: ValidationErrorCode, path: String, message: String) = ValidationError(code = code, path = path, message = message)

    private fun escape(segment: String): String = segment.replace("~", "~0").replace("/", "~1")
}
