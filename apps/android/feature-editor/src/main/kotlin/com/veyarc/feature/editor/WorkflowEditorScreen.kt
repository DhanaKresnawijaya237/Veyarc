@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package com.veyarc.feature.editor

import android.content.Context
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Loop
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.veyarc.automation.android.ReplayControllerWorkflow
import com.veyarc.automation.android.ReplayWorkflowCatalog
import com.veyarc.data.storage.RevisionSummary
import com.veyarc.data.storage.WorkflowRepository
import com.veyarc.data.storage.WorkflowRevisionDocument
import com.veyarc.data.storage.WorkflowStorageException
import com.veyarc.model.AssetId
import com.veyarc.model.BreakLoop
import com.veyarc.model.Condition
import com.veyarc.model.ContinueLoop
import com.veyarc.model.DisplayOrientation
import com.veyarc.model.IfElse
import com.veyarc.model.Jump
import com.veyarc.model.LaunchApp
import com.veyarc.model.LongPress
import com.veyarc.model.Repeat
import com.veyarc.model.ReturnSection
import com.veyarc.model.ReusableSection
import com.veyarc.model.RunSection
import com.veyarc.model.StageBoundary
import com.veyarc.model.Stop
import com.veyarc.model.SwipePath
import com.veyarc.model.TapPoint
import com.veyarc.model.TapRegion
import com.veyarc.model.Wait
import com.veyarc.model.WaitUntil
import com.veyarc.model.WhileStep
import com.veyarc.model.WorkflowIds
import com.veyarc.model.WorkflowStep
import com.veyarc.model.bundle.WorkflowBundle
import com.veyarc.model.capturedImagesByStep
import com.veyarc.model.cyclicSections
import com.veyarc.model.imageSearchesByStep
import com.veyarc.model.reusableSections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt
import kotlin.math.sqrt

@Composable
fun WorkflowEditorScreen(
    repository: WorkflowRepository,
    session: WorkflowEditorSession,
    onRunWorkflow: (WorkflowRevisionDocument) -> Unit,
    onOpenWorkflowManager: () -> Unit,
    onRunSequence: ((WorkflowRevisionDocument, String) -> Unit)? = null,
    onAskAi: (() -> Unit)? = null,
    initialBundle: WorkflowBundle? = null,
    initialStoredWorkflowId: String? = null,
    initialStoredRevision: Int? = null,
    initialRecordingJournalFileName: String? = null,
    onInitialBundleConsumed: () -> Unit = {},
    newWorkflowRequestId: Int = 0,
    newWorkflowFolderId: String? = null,
    onNewWorkflowRequestConsumed: () -> Unit = {},
    onWorkflowClosed: () -> Unit = {},
    modifier: Modifier = Modifier,
    onOpenGuide: (() -> Unit)? = null,
    recordingControls: RecordingEditorControls? = null,
    initialRecordingDraft: WorkflowDraft? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isWorking by remember { mutableStateOf(false) }
    val isBusy = isWorking || session.isBusy
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isOpening by remember { mutableStateOf(false) }
    var initialLoadFinished by remember(initialBundle, initialStoredWorkflowId, initialStoredRevision) { mutableStateOf(false) }
    var geometryTarget by session::geometryTarget
    var conditionTarget by session::conditionTarget
    var pendingTemplateCrop by session::pendingTemplateCrop
    var pendingClose by remember { mutableStateOf(false) }
    var pendingReplacement by remember { mutableStateOf<DraftReplacement?>(null) }
    var pendingOrientationSave by remember { mutableStateOf<PendingOrientationSave?>(null) }
    val blockClipboard = remember(context) { EditorBlockClipboard(context) }
    val previewLoadMutex = remember { Mutex() }
    var clipboardAvailable by remember { mutableStateOf(false) }
    var pendingBlockPaste by remember { mutableStateOf<PendingBlockPaste?>(null) }

    LaunchedEffect(EditorBlockClipboard.isBusy) {
        if (EditorBlockClipboard.isBusy) return@LaunchedEffect
        clipboardAvailable = withContext(Dispatchers.IO) { runCatching { blockClipboard.read() != null }.getOrDefault(false) }
    }
    LaunchedEffect(EditorBlockClipboard.copyMessage) {
        EditorBlockClipboard.copyMessage?.let { statusMessage = it }
    }

    val templatePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isWorking = true
            statusMessage = null
            runCatching {
                withContext(Dispatchers.Default) {
                    loadTemplateCropSource(context.contentResolver, uri)
                }
            }.onSuccess { source ->
                pendingTemplateCrop = TemplateCropDraft(source)
                statusMessage = "Select the stable part of the image that Veyarc should match."
            }.onFailure { error ->
                statusMessage = "Could not open image: ${error.userMessage()}"
            }
            isWorking = false
        }
    }
    val appPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val packageName = result.data?.component?.packageName ?: return@rememberLauncherForActivityResult
        val current = session.draft ?: return@rememberLauncherForActivityResult
        val packages = current.allowedPackagesText.packageNames()
        if (packageName !in packages) {
            session.update(current.copy(allowedPackagesText = (packages + packageName).joinToString(", ")))
        }
    }

    fun applyReplacement(request: DraftReplacement) {
        clearTemplatePreviewCache()
        when (request) {
            is DraftReplacement.Revision -> {
                val currentRevision = session.draft
                    ?.takeIf { it.workflowId == request.draft.workflowId }
                    ?.latestKnownRevision ?: 0
                val opened = if (currentRevision > (request.draft.latestKnownRevision ?: 0)) {
                    request.draft.copy(latestKnownRevision = currentRevision)
                } else {
                    request.draft
                }
                if (request.draft === initialRecordingDraft) {
                    session.openRecordingDraft(opened)
                } else {
                    session.openPrepared(opened, request.validation.takeIf { opened === request.draft })
                }
                session.cacheRevisionSummaries(opened.workflowId, request.revisions.takeIf { opened === request.draft }.orEmpty())
                statusMessage = "Workflow opened."
                if (request.consumeInitialBundle) onInitialBundleConsumed()
            }

            is DraftReplacement.New -> {
                session.create(request.viewport, request.folderId)
                statusMessage = null
                onNewWorkflowRequestConsumed()
            }
        }
        pendingReplacement = null
    }

    fun cancelReplacement(request: DraftReplacement) {
        session.requestedNavigation = null
        when (request) {
            is DraftReplacement.Revision -> if (request.consumeInitialBundle) onInitialBundleConsumed()
            is DraftReplacement.New -> onNewWorkflowRequestConsumed()
        }
        pendingReplacement = null
    }

    suspend fun prepareRevision(
        revisions: List<RevisionSummary>,
        consumeInitial: Boolean,
        createDraft: () -> WorkflowDraft,
    ): DraftReplacement.Revision = withContext(Dispatchers.Default) {
        val prepared = createDraft()
        DraftReplacement.Revision(prepared, prepared.buildBundle(), revisions, consumeInitial)
    }

    suspend fun loadStoredRevision(
        workflowId: String,
        revision: Int,
        journalFileName: String?,
        consumeInitial: Boolean,
    ): DraftReplacement.Revision {
        val (data, revisions) = withContext(Dispatchers.IO) {
            repository.loadRevisionForEditor(workflowId, revision) to repository.listRevisions(workflowId)
        }
        val latest = maxOf(revision, revisions.maxOfOrNull(RevisionSummary::revision) ?: revision)
        return prepareRevision(revisions, consumeInitial) { WorkflowDraft.fromRevision(data, journalFileName, latest) }
    }

    LaunchedEffect(initialRecordingDraft, session.isPasting) {
        if (session.isPasting) return@LaunchedEffect
        val recorded = initialRecordingDraft ?: return@LaunchedEffect
        val request = prepareRevision(emptyList(), true) { recorded }
        if (session.isDirty) pendingReplacement = request else applyReplacement(request)
    }

    LaunchedEffect(initialBundle, initialRecordingJournalFileName, session.isPasting) {
        if (session.isPasting) return@LaunchedEffect
        val bundle = initialBundle ?: return@LaunchedEffect
        val current = session.draft
        if (current?.workflowId == bundle.document.id && current.lastSavedRevision == bundle.document.revision) {
            initialLoadFinished = true
            onInitialBundleConsumed()
            return@LaunchedEffect
        }
        isWorking = true
        isOpening = true
        try {
            val revisions = withContext(Dispatchers.IO) { repository.listRevisions(bundle.document.id) }
            val latest = maxOf(bundle.document.revision, revisions.maxOfOrNull(RevisionSummary::revision) ?: 0)
            val request = prepareRevision(revisions, true) { WorkflowDraft.fromBundle(bundle, initialRecordingJournalFileName, latest) }
            if (session.isDirty) pendingReplacement = request else applyReplacement(request)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            statusMessage = "Could not open workflow: ${error.userMessage()}"
            onInitialBundleConsumed()
        } finally {
            isWorking = false
            isOpening = false
            initialLoadFinished = true
        }
    }

    LaunchedEffect(initialStoredWorkflowId, initialStoredRevision, session.isPasting) {
        if (session.isPasting) return@LaunchedEffect
        val workflowId = initialStoredWorkflowId ?: return@LaunchedEffect
        val revision = initialStoredRevision?.takeIf { it > 0 } ?: return@LaunchedEffect
        val current = session.draft
        if (current?.workflowId == workflowId && current.lastSavedRevision == revision && (session.requestedNavigation == null || !session.isDirty)) {
            initialLoadFinished = true
            onInitialBundleConsumed()
            return@LaunchedEffect
        }
        isWorking = true
        isOpening = true
        try {
            val request = loadStoredRevision(workflowId, revision, initialRecordingJournalFileName, true)
            if (session.isDirty) pendingReplacement = request else applyReplacement(request)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            statusMessage = "Could not open workflow: ${error.userMessage()}"
            onInitialBundleConsumed()
        } finally {
            isWorking = false
            isOpening = false
            initialLoadFinished = true
        }
    }

    LaunchedEffect(newWorkflowRequestId, session.isPasting) {
        if (session.isPasting) return@LaunchedEffect
        if (newWorkflowRequestId == 0) return@LaunchedEffect
        val request = DraftReplacement.New(viewportFor(context), newWorkflowFolderId)
        if (session.isDirty) pendingReplacement = request else applyReplacement(request)
    }

    LaunchedEffect(session.draft?.workflowId, session.draft?.lastSavedRevision) {
        val current = session.draft ?: return@LaunchedEffect
        if (session.cachedRevisionSummaries(current.workflowId, current.lastSavedRevision) != null) {
            return@LaunchedEffect
        }
        val summaries = if (current.lastSavedRevision == null) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) { repository.listRevisions(current.workflowId) }
        }
        session.cacheRevisionSummaries(current.workflowId, summaries)
    }

    fun openRevision(revision: Int) {
        val current = session.draft ?: return
        if (isBusy || current.lastSavedRevision == revision) return
        scope.launch {
            isWorking = true
            isOpening = true
            statusMessage = null
            try {
                val request = loadStoredRevision(current.workflowId, revision, null, false)
                if (session.isDirty) pendingReplacement = request else applyReplacement(request)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                statusMessage = "Could not open revision: ${error.userMessage()}"
            } finally {
                isWorking = false
                isOpening = false
            }
        }
    }

    fun saveWorkflow(
        draft: WorkflowDraft,
        afterSave: ((WorkflowRevisionDocument) -> Unit)? = null,
        orientationConfirmed: Boolean = false,
    ) {
        if (session.draft !== draft) {
            statusMessage = "The draft changed. Review it before saving."
            return
        }
        val build = session.validationFor(draft)
        val document = build.document
        if (document == null) {
            statusMessage = build.issues.firstOrNull()?.message ?: "Workflow is not valid."
            return
        }
        val savedOrientation = session.savedOrientation
        if (!orientationConfirmed && savedOrientation != null && savedOrientation != document.viewport.recordedOrientation) {
            pendingOrientationSave = PendingOrientationSave(draft, afterSave)
            return
        }
        if (isBusy) return
        isWorking = true
        scope.launch {
            try {
                statusMessage = null
                val stored = session.saveRevision(repository, draft)
                ReplayWorkflowCatalog.addOrReplace(
                    context.applicationContext,
                    ReplayControllerWorkflow(
                        workflowId = stored.revision.document.id,
                        revision = stored.revision.document.revision,
                        name = stored.revision.document.name,
                    ),
                )
                currentCoroutineContext().ensureActive()
                statusMessage = "Saved revision ${stored.revision.document.revision}."
                afterSave?.invoke(stored.revision)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                statusMessage = "Could not save revision: ${error.userMessage()}"
            } finally {
                isWorking = false
            }
        }
    }

    fun saveAndRun(draft: WorkflowDraft, sectionId: String? = null) {
        if (isWorking || session.isBusy) return
        val onReady: (WorkflowRevisionDocument) -> Unit = { revision ->
            if (sectionId == null) {
                onRunWorkflow(revision)
            } else {
                session.savedBlockEditorId = null
                onRunSequence?.invoke(revision, sectionId)
            }
        }
        val revision = draft.lastSavedRevision
        if (!session.isDirty && revision != null) {
            scope.launch {
                isWorking = true
                statusMessage = null
                runCatching {
                    withContext(Dispatchers.IO) {
                        repository.loadRevisionDocument(draft.workflowId, revision)
                    }
                }.onSuccess(onReady).onFailure { error ->
                    statusMessage = "Could not open workflow: ${error.userMessage()}"
                }
                isWorking = false
            }
        } else {
            saveWorkflow(draft, afterSave = onReady)
        }
    }

    fun discardDraft() {
        geometryTarget = null
        conditionTarget = null
        session.close()
        pendingClose = false
        onWorkflowClosed()
    }

    fun requestCloseDraft() {
        if (session.isPasting) {
            statusMessage = "Finishing paste. You can switch pages while it completes."
            return
        }
        recordingControls?.onClose?.let {
            it()
            return
        }
        if (session.isDirty) pendingClose = true else discardDraft()
    }

    suspend fun loadDraftAsset(assetId: com.veyarc.model.AssetId): com.veyarc.model.bundle.BundleAsset? {
        val current = session.draft ?: return null
        current.assets.firstOrNull { it.assetId == assetId }?.let { return it }
        val sourceRevision = current.lastSavedRevision ?: return null
        return runCatching {
            withContext(Dispatchers.IO) {
                repository.loadRevisionAsset(current.workflowId, sourceRevision, assetId)
            }
        }.getOrNull()
    }

    suspend fun loadDraftPreview(assetId: com.veyarc.model.AssetId, maxDimension: Int): TemplatePreviewData? = previewLoadMutex.withLock {
        cachedTemplatePreview(assetId, maxDimension)?.let { return@withLock it }
        val current = session.draft ?: return@withLock null
        current.assets.firstOrNull { it.assetId == assetId }?.let { asset ->
            return@withLock withContext(Dispatchers.Default) { decodeDisplayTemplatePreview(asset, maxDimension) }
        }
        val sourceRevision = current.lastSavedRevision ?: return@withLock null
        val decoded = runCatching {
            withContext(Dispatchers.IO) {
                repository.loadRevisionAssetPreviewDecoded(current.workflowId, sourceRevision, assetId)
            }
        }.getOrNull() ?: return@withLock null
        try {
            val descriptor = current.assetDescriptors.firstOrNull { it.assetId == assetId }
            withContext(Dispatchers.Default) {
                decodeTemplatePreview(assetId, decoded, maxDimension, descriptor?.widthPx ?: decoded.widthPx, descriptor?.heightPx ?: decoded.heightPx)
            }
        } finally {
            decoded.clear()
        }
    }

    val editTemplateTarget = session.editTemplateTarget
    LaunchedEffect(editTemplateTarget) {
        val target = editTemplateTarget ?: return@LaunchedEffect
        val workflowId = session.draft?.workflowId
        var placeholder: TemplateCropDraft? = null
        isWorking = true
        try {
            loadDraftPreview(target, PREVIEW_MAX_DIMENSION)?.let { preview ->
                placeholder = TemplateCropDraft(TemplateCropSource(android.net.Uri.EMPTY, preview.widthPx, preview.heightPx, preview.image), session.draft?.assetNames?.get(target.value).orEmpty(), com.veyarc.ui.ImageEdits(FULL_TEMPLATE_CROP, "view"))
                pendingTemplateCrop = placeholder
            }
            val asset = requireNotNull(loadDraftAsset(target)) { "Image is unavailable" }
            val source = withContext(Dispatchers.Default) { loadTemplateCropSource(asset) }
            if (session.draft?.workflowId == workflowId && (placeholder == null || pendingTemplateCrop === placeholder)) pendingTemplateCrop = TemplateCropDraft(source, session.draft?.assetNames?.get(target.value).orEmpty(), com.veyarc.ui.ImageEdits(FULL_TEMPLATE_CROP, "view"))
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            statusMessage = "Could not open image: ${error.userMessage()}"
        } finally {
            if (pendingTemplateCrop === placeholder) pendingTemplateCrop = null
            if (session.editTemplateTarget == target) session.editTemplateTarget = null
            isWorking = false
        }
    }

    fun copyBlocks(path: StepListPath, ids: List<String>) {
        val current = session.draft ?: return
        val selected = current.stepsAt(path).filter { it.id in ids }
        EditorBlockClipboard.copy(context, current, selected)
    }

    fun requestBlockPaste(path: StepListPath, index: Int) {
        if (EditorBlockClipboard.isBusy || isBusy) return
        val current = session.draft ?: return
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { blockClipboard.read() } }
                .onSuccess { entry ->
                    if (session.draft !== current) return@onSuccess
                    if (entry == null) {
                        clipboardAvailable = false
                        statusMessage = "The block clipboard is empty."
                    } else {
                        pendingBlockPaste = PendingBlockPaste(path, index, entry, current)
                    }
                }.onFailure { error -> statusMessage = "Could not open block clipboard: ${error.userMessage()}" }
        }
    }

    fun confirmBlockPaste(importImages: Boolean) {
        if (EditorBlockClipboard.isBusy || isBusy) return
        val pending = pendingBlockPaste ?: return
        pendingBlockPaste = null
        if (session.draft !== pending.draft) {
            statusMessage = "The workflow changed. Choose where to paste again."
            return
        }
        EditorBlockClipboard.paste(context, session, pending.draft, pending.path, pending.index, pending.entry, importImages)
    }

    val draft = session.draft
    val awaitingInitial = !initialLoadFinished && (
        (
            initialStoredWorkflowId != null && initialStoredRevision != null &&
                (draft?.workflowId != initialStoredWorkflowId || draft.lastSavedRevision != initialStoredRevision)
            ) ||
            (initialBundle != null && (draft?.workflowId != initialBundle.document.id || draft.lastSavedRevision != initialBundle.document.revision))
        )
    val loading = isOpening || awaitingInitial
    LaunchedEffect(session.requestedNavigation, draft, loading, session.isBusy) {
        if (!loading) session.applyRequestedNavigation()
    }
    LaunchedEffect(session.navigationMessage) {
        session.navigationMessage?.let {
            statusMessage = it
            session.navigationMessage = null
        }
    }
    val validation = draft?.takeUnless { loading }?.let(session::validationFor)
    if (loading) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator()
                Text("Opening workflow…")
            }
        }
    } else if (draft == null) {
        EmptyWorkflowEditorScreen(
            onCreate = {
                session.create(viewportFor(context))
                statusMessage = null
            },
            onOpenWorkflowManager = onOpenWorkflowManager,
            onOpenGuide = onOpenGuide,
            statusMessage = statusMessage,
            onAskAi = onAskAi?.let { openChat ->
                {
                    session.createForAssistant(viewportFor(context))
                    statusMessage = null
                    openChat()
                }
            },
            modifier = modifier,
            onRecord = recordingControls?.onStart,
            onPlay = recordingControls?.onPlay,
        )
    } else {
        BackHandler { requestCloseDraft() }
        CompositionLocalProvider(LocalRecordingEditorControls provides recordingControls) {
            WorkflowDraftScreen(
                draft = draft,
                validation = requireNotNull(validation),
                isBusy = isBusy,
                statusMessage = statusMessage,
                session = session,
                onDraftChange = session::update,
                onAskAi = onAskAi?.takeUnless { isBusy },
                onSave = { saveWorkflow(draft) },
                onRun = { saveAndRun(draft) },
                onRunSequence = onRunSequence?.let { { id -> saveAndRun(draft, id) } },
                onValidate = {
                    statusMessage = validation.issues.firstOrNull()?.displayMessage(draft)
                        ?: "Workflow is valid."
                },
                onEditGeometry = { path, index -> geometryTarget = GeometryTarget(path, index) },
                onEditCondition = { path, index -> conditionTarget = ConditionTarget(path, index) },
                onAddTemplate = { templatePicker.launch("image/*") },
                loadPreview = ::loadDraftPreview,
                revisions = session.revisionSummaries,
                onOpenRevision = ::openRevision,
                onPickApplication = {
                    appPicker.launch(allowedApplicationPickerIntent())
                },
                clipboardAvailable = clipboardAvailable,
                onCopyBlocks = ::copyBlocks,
                onPasteBlocks = ::requestBlockPaste,
                modifier = modifier,
            )
        }
        pendingBlockPaste?.let { pending ->
            val missing = pending.entry.images.filter { image ->
                image.id.value in pending.entry.steps.clipboardImageIds() && draft.assetDescriptors.none { it.assetId == image.id }
            }
            AlertDialog(
                onDismissRequest = { pendingBlockPaste = null },
                title = { Text("Paste ${pending.entry.steps.size} blocks?") },
                text = {
                    Column {
                        if (pending.entry.orientation != draft.viewport.recordedOrientation) Text("These blocks were copied from a ${pending.entry.orientation.name.lowercase()} workflow. Check touch coordinates and images after pasting.")
                        if (missing.isNotEmpty()) Text("Include ${missing.size} referenced image${if (missing.size == 1) "" else "s"}? Identical images will be reused.")
                        Text("Packages, variables, and links to blocks outside the copied group may need review after pasting.")
                    }
                },
                confirmButton = { TextButton(onClick = { confirmBlockPaste(true) }) { Text(if (missing.isEmpty()) "Paste" else "Paste with images") } },
                dismissButton = {
                    if (missing.isEmpty()) {
                        TextButton(onClick = { pendingBlockPaste = null }) { Text("Cancel") }
                    } else {
                        TextButton(onClick = { confirmBlockPaste(false) }) { Text("Without images") }
                    }
                },
            )
        }
        geometryTarget?.let { target ->
            val targetStep = draft.stepsAt(target.path).getOrNull(target.index)
            if (targetStep != null) {
                GeometryEditorDialog(
                    step = targetStep,
                    viewport = draft.viewport,
                    maxPathPoints = draft.runLimits.maxPathPoints,
                    assets = draft.assetDescriptors,
                    assetNames = draft.assetNames,
                    loadPreview = ::loadDraftPreview,
                    onDismiss = { geometryTarget = null },
                    onAddImage = { templatePicker.launch("image/*") },
                    imageSearches = remember(draft.steps, targetStep.id) { draft.steps.imageSearchesByStep()[targetStep.id].orEmpty() },
                    variables = draft.variables,
                    onApply = { updatedStep ->
                        session.update(draft.updateStep(target.path, target.index) { updatedStep })
                        geometryTarget = null
                    },
                )
            }
        }
        conditionTarget?.let { target ->
            val targetStep = draft.stepsAt(target.path).getOrNull(target.index)
            val condition = targetStep?.conditionOrNull()
            if (condition != null) {
                CompositionLocalProvider(LocalColorPickerImages provides session.colorPickerImages) {
                    ConditionEditorDialog(
                        initialCondition = condition,
                        variables = draft.variables,
                        capturedImages = remember(draft.steps, targetStep.id) { draft.steps.capturedImagesByStep()[targetStep.id].orEmpty() },
                        imageResults = remember(draft.steps, targetStep.id) { draft.steps.imageSearchesByStep()[targetStep.id].orEmpty().keys },
                        imageSearchOnly = targetStep is com.veyarc.model.FindImage,
                        assets = draft.assetDescriptors,
                        assetNames = draft.assetNames,
                        defaultPackage = draft.allowedPackagesText.firstPackageOrDefault(),
                        allowedPackages = draft.allowedPackagesText.packageNames(),
                        onAddAllowedPackage = { packageName ->
                            val current = session.draft ?: return@ConditionEditorDialog
                            val packages = current.allowedPackagesText.packageNames()
                            if (packageName !in packages) session.update(current.copy(allowedPackagesText = (packages + packageName).joinToString(", ")))
                        },
                        onAddTemplate = { templatePicker.launch("image/*") },
                        loadAsset = ::loadDraftAsset,
                        loadPreview = ::loadDraftPreview,
                        previewWidthPx = draft.viewport.recordedWidthPx,
                        previewHeightPx = draft.viewport.recordedHeightPx,
                        onDismiss = {
                            session.colorPickerImages.clear()
                            conditionTarget = null
                        },
                        onApply = { updatedCondition ->
                            session.update(draft.updateCondition(target.path, target.index) { updatedCondition })
                            session.colorPickerImages.clear()
                            conditionTarget = null
                        },
                    )
                }
            }
        }
    }
    pendingTemplateCrop?.let { cropDraft ->
        val display = session.draft?.viewport ?: viewportFor(context)
        TemplateCropEditorDialog(
            draft = cropDraft,
            displayWidthPx = display.recordedWidthPx,
            displayHeightPx = display.recordedHeightPx,
            existingNames = session.draft?.activeAssetNames().orEmpty() - cropDraft.source.existingAsset?.assetId?.let { session.draft?.assetNames?.get(it.value) }.orEmpty(),
            backgroundInUse = cropDraft.source.existingAsset?.assetId?.value?.let { session.draft?.assetUsageNumbers()?.get(it)?.background?.isNotEmpty() } == true,
            saving = isBusy,
            onDraftChange = { pendingTemplateCrop = it },
            onDismiss = { pendingTemplateCrop = null },
            onApply = { crop, rotationQuarterTurns, requestedName, strokes, replace ->
                scope.launch {
                    isWorking = true
                    statusMessage = null
                    val originalDraft = session.draft
                    try {
                        val asset = withContext(Dispatchers.Default) {
                            if (cropDraft.source.existingAsset != null) {
                                importEditedTemplate(cropDraft.source, crop, rotationQuarterTurns, strokes, replace)
                            } else {
                                importTemplateAsset(context.contentResolver, cropDraft.source.uri, crop, rotationQuarterTurns, strokes)
                            }
                        }
                        check(session.draft === originalDraft) { "Workflow changed while the image was being saved. Try again." }
                        val prefix = if (crop == FULL_TEMPLATE_CROP) "Full screen" else "Crop"
                        invalidateTemplatePreview(asset.assetId)
                        val original = cropDraft.source.existingAsset
                        val current = session.draft
                        val withImage = if (replace && original != null) current?.replaceAsset(asset, removeBackgrounds = asset.widthPx != cropDraft.source.widthPx || asset.heightPx != cropDraft.source.heightPx) else current?.addAsset(asset, if (original == null) prefix else "${cropDraft.name} copy")
                        withImage?.let { withAsset ->
                            session.update(
                                if (requestedName.isBlank() || (!replace && current?.activeAssetNames().orEmpty().any { it.equals(requestedName, true) })) withAsset else withAsset.renameAsset(asset.assetId, requestedName),
                            )
                        }
                        pendingTemplateCrop = null
                        statusMessage = if (replace) "Image replaced." else "Image added."
                    } catch (error: Exception) {
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        pendingTemplateCrop = cropDraft.copy(error = "Could not save image: ${error.userMessage()}")
                    } finally {
                        isWorking = false
                    }
                }
            },
        )
    }

    if (pendingClose) {
        UnsavedDraftDialog(
            title = "Close this workflow?",
            validation = validation,
            isBusy = isBusy,
            onSave = { session.draft?.let { saveWorkflow(it, afterSave = { discardDraft() }) } },
            onDiscard = ::discardDraft,
            onCancel = { pendingClose = false },
        )
    }
    pendingReplacement?.let { request ->
        UnsavedDraftDialog(
            title = "Replace unsaved changes?",
            validation = validation,
            isBusy = isBusy,
            onSave = { session.draft?.let { saveWorkflow(it, afterSave = { applyReplacement(request) }) } },
            onDiscard = { applyReplacement(request) },
            onCancel = { cancelReplacement(request) },
        )
    }
    pendingOrientationSave?.let { pending ->
        AlertDialog(
            onDismissRequest = { pendingOrientationSave = null },
            title = { Text("Save orientation change?") },
            text = {
                Text(
                    "This revision changes the workflow to ${pending.draft.viewport.recordedOrientation.name.lowercase()}. Existing coordinates may need review.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingOrientationSave = null
                    saveWorkflow(pending.draft, pending.afterSave, orientationConfirmed = true)
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { pendingOrientationSave = null }) { Text("Keep editing") }
            },
        )
    }
}

private data class PendingOrientationSave(
    val draft: WorkflowDraft,
    val afterSave: ((WorkflowRevisionDocument) -> Unit)?,
)

private sealed interface DraftReplacement {
    data class Revision(
        val draft: WorkflowDraft,
        val validation: DraftBuildResult,
        val revisions: List<RevisionSummary>,
        val consumeInitialBundle: Boolean,
    ) : DraftReplacement

    data class New(val viewport: com.veyarc.model.ViewportSpec, val folderId: String?) : DraftReplacement
}

@Composable
private fun UnsavedDraftDialog(
    title: String,
    validation: DraftBuildResult?,
    isBusy: Boolean,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = { Text("Save this revision, discard the changes, or keep editing.") },
        confirmButton = {
            TextButton(onClick = onSave, enabled = !isBusy && validation?.document != null) {
                Text("Save")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDiscard, enabled = !isBusy) { Text("Discard") }
                TextButton(onClick = onCancel, enabled = !isBusy) { Text("Keep editing") }
            }
        },
    )
}

@Composable
private fun EmptyWorkflowEditorScreen(
    onCreate: () -> Unit,
    statusMessage: String? = null,
    onOpenWorkflowManager: () -> Unit,
    onAskAi: (() -> Unit)?,
    onOpenGuide: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onRecord: (() -> Unit)? = null,
    onPlay: (() -> Unit)? = null,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val compact = maxHeight < 420.dp
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, top = 20.dp, end = 20.dp)
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Workflow Editor", style = MaterialTheme.typography.headlineSmall)
            }
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.height(12.dp))
                Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(if (compact) 16.dp else 24.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 16.dp)) {
                        if (!compact) Icon(Icons.Outlined.Tune, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("Build your next workflow", style = MaterialTheme.typography.titleLarge)
                        Text("Start fresh or open a saved workflow.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (onRecord != null || onPlay != null) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (onRecord != null) {
                                    TextButton(onClick = onRecord, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                                        Icon(Icons.Outlined.FiberManualRecord, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Record")
                                    }
                                }
                                if (onPlay != null) {
                                    TextButton(onClick = onPlay, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(20.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Play")
                                    }
                                }
                            }
                        }
                        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = if (compact) 2 else 1, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = onCreate, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                                Icon(Icons.Outlined.Add, null, Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("New workflow")
                            }
                            OutlinedButton(onClick = onOpenWorkflowManager, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                                Icon(Icons.Outlined.FolderOpen, null, Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Choose workflow")
                            }
                        }
                    }
                }
                if (onAskAi != null) {
                    Surface(onClick = onAskAi, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Icon(Icons.Outlined.ChatBubbleOutline, null, tint = MaterialTheme.colorScheme.primary)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Create with AI", style = MaterialTheme.typography.titleMedium)
                                Text("Describe what you want to automate.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (onOpenGuide != null) {
                    TextButton(onClick = onOpenGuide, modifier = Modifier.fillMaxWidth()) {
                        Text("Open guide")
                    }
                }
                statusMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun WorkflowDraftScreen(
    draft: WorkflowDraft,
    validation: DraftBuildResult,
    isBusy: Boolean,
    statusMessage: String?,
    session: WorkflowEditorSession,
    onDraftChange: (WorkflowDraft) -> Unit,
    onAskAi: (() -> Unit)?,
    onSave: () -> Unit,
    onRun: () -> Unit,
    onRunSequence: ((String) -> Unit)?,
    onValidate: () -> Unit,
    onEditGeometry: (StepListPath, Int) -> Unit,
    onEditCondition: (StepListPath, Int) -> Unit,
    onAddTemplate: () -> Unit,
    loadPreview: suspend (AssetId, Int) -> TemplatePreviewData?,
    revisions: List<RevisionSummary>,
    onOpenRevision: (Int) -> Unit,
    onPickApplication: () -> Unit,
    clipboardAvailable: Boolean,
    onCopyBlocks: (StepListPath, List<String>) -> Unit,
    onPasteBlocks: (StepListPath, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selection = session.blockSelection
    val selectionMode = session.blockSelectionMode
    val selectedPath = session.selectedBlockPath
    val selectedIds = session.selectedBlockIds
    BackHandler(enabled = selectionMode) { session.clearBlockSelection() }
    val clipboardActions = BlockClipboardActions(
        clipboardAvailable = clipboardAvailable && !EditorBlockClipboard.isBusy,
        revealStepId = session.pendingBlockReveal,
        revealSetupTitle = session.pendingSetupReveal,
        onRevealConsumed = {
            session.pendingBlockReveal = null
            session.pendingSetupReveal = null
        },
        onIssue = session::revealIssue,
        selectionMode = selectionMode,
        selectedIds = selectedIds,
        canCopy = !EditorBlockClipboard.isBusy && (if (selectionMode) selectedIds.isNotEmpty() else selection != null),
        canSaveRange = draft.savedBlockSources().isNotEmpty(),
        onCreateSaved = { path -> session.pendingSavedBlocks = draft.pendingSavedBlocks(path) },
        onSaveSelected = {
            val path = if (selectionMode) selectedPath else selection?.path
            val ids = if (selectionMode) selectedIds else setOfNotNull(selection?.stepId)
            if (path != null && ids.isNotEmpty()) session.pendingSavedBlocks = draft.pendingSavedBlocks(path, ids)
        },
        onEditSaved = { id, caller ->
            session.openSavedBlocks(id, caller)
        },
        onChooseSaved = { path, index -> session.savedBlockInsertion = RecordingInsertion(path, index).anchored(draft) },
        rangeSelection = session.blockRangeSelection,
        onToggleSelectionMode = session::cycleBlockSelectionMode,
        onCopy = {
            val path = if (selectionMode) selectedPath else selection?.path
            val ids = if (selectionMode) selectedIds.toList() else listOfNotNull(selection?.stepId)
            if (path != null && ids.isNotEmpty()) {
                onCopyBlocks(path, ids)
                session.clearBlockSelection()
            }
        },
        onSelect = session::selectBlock,
        onPaste = onPasteBlocks,
    )
    val scrollHeader = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    CompositionLocalProvider(LocalBlockClipboardActions provides clipboardActions) {
        Column(modifier = modifier.fillMaxSize()) {
            if (!scrollHeader) {
                WorkflowTitleEditor(
                    draft = draft,
                    onDraftChange = onDraftChange,
                    modifier = Modifier.padding(start = 20.dp, top = 20.dp, end = 20.dp),
                )
            }
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize().weight(1f),
            ) {
                val wide = maxWidth >= 840.dp
                if (wide) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        WorkflowDraftCanvas(
                            draft = draft,
                            validation = validation,
                            session = session,
                            isBusy = isBusy,
                            statusMessage = statusMessage,
                            validationState = validation.issues.isEmpty(),
                            selection = selection,
                            showInlineInspector = false,
                            onAskAi = onAskAi,
                            onSelectionChange = clipboardActions.onSelect,
                            onDraftChange = onDraftChange,
                            onSave = onSave,
                            onRun = onRun,
                            onValidate = onValidate,
                            onEditGeometry = onEditGeometry,
                            onEditCondition = onEditCondition,
                            onAddTemplate = onAddTemplate,
                            loadPreview = loadPreview,
                            revisions = revisions,
                            onOpenRevision = onOpenRevision,
                            onPickApplication = onPickApplication,
                            scrollHeader = scrollHeader,
                            modifier = Modifier.weight(0.62f),
                        )
                        VerticalDivider()
                        BlockInspector(
                            draft = draft,
                            selection = selection,
                            onDraftChange = onDraftChange,
                            onEditGeometry = onEditGeometry,
                            onEditCondition = onEditCondition,
                            modifier = Modifier.weight(0.38f),
                        )
                    }
                } else {
                    WorkflowDraftCanvas(
                        draft = draft,
                        validation = validation,
                        session = session,
                        isBusy = isBusy,
                        statusMessage = statusMessage,
                        validationState = validation.issues.isEmpty(),
                        selection = selection,
                        showInlineInspector = true,
                        onAskAi = onAskAi,
                        onSelectionChange = clipboardActions.onSelect,
                        onDraftChange = onDraftChange,
                        onSave = onSave,
                        onRun = onRun,
                        onValidate = onValidate,
                        onEditGeometry = onEditGeometry,
                        onEditCondition = onEditCondition,
                        onAddTemplate = onAddTemplate,
                        loadPreview = loadPreview,
                        revisions = revisions,
                        onOpenRevision = onOpenRevision,
                        onPickApplication = onPickApplication,
                        scrollHeader = scrollHeader,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        SaveBlocksDialog(session, draft, onDraftChange)
        SavedBlocksEditor(session, draft, validation, onDraftChange, onEditGeometry, onEditCondition, onRunSequence)
        session.savedBlockInsertion?.resolve(draft)?.let { destination ->
            val callId = remember(session.savedBlockInsertion) { WorkflowIds.newUuid() }
            val options = draft.steps.reusableSections().values.filter { section ->
                section.id !in draft.insertSteps(destination.path, destination.index, listOf(RunSection(callId, section.id))).steps.cyclicSections()
            }
            if (options.isEmpty()) {
                AlertDialog(onDismissRequest = { session.savedBlockInsertion = null }, title = { Text("Saved blocks") }, text = { Text("No saved sequence can run here without a circular reference.") }, confirmButton = { TextButton(onClick = { session.savedBlockInsertion = null }) { Text("Close") } })
            } else {
                VeyarcChoicePicker("Run saved blocks", options.map { VeyarcChoice(it.id, it.name, detail = if (it.isLinked) "Linked" else "Copy") }, onDismiss = { session.savedBlockInsertion = null }, onSelect = { choice ->
                    onDraftChange(draft.insertSteps(destination.path, destination.index, listOf(RunSection(callId, choice.id))))
                    session.savedBlockInsertion = null
                })
            }
        }
        session.savedBlockError?.let { message ->
            AlertDialog(onDismissRequest = { session.savedBlockError = null }, title = { Text("Could not save blocks") }, text = { Text(message) }, confirmButton = { TextButton(onClick = { session.savedBlockError = null }) { Text("Close") } })
        }
    }
    if (session.validationDetailsVisible) {
        AlertDialog(
            onDismissRequest = { session.validationDetailsVisible = false },
            title = { Text("Fix before saving") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    validation.issues.forEach { issue ->
                        EditorIssueRow(draft, issue) { session.revealIssue(issue) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { session.validationDetailsVisible = false }) { Text("Close") }
            },
        )
    }
    if (session.revisionPickerExpanded) {
        VeyarcChoicePicker(
            title = "Choose revision",
            options = revisions.map { VeyarcChoice(it.revision.toString(), "Revision ${it.revision}") },
            selectedId = draft.lastSavedRevision?.toString(),
            onDismiss = { session.revisionPickerExpanded = false },
            onSelect = { choice ->
                session.revisionPickerExpanded = false
                onOpenRevision(choice.id.toInt())
            },
        )
    }
    TemplateRenameDialog(session, draft.assetNames, loadPreview) { assetId, name -> onDraftChange(draft.renameAsset(assetId, name)) }
}

@Composable
private fun WorkflowTitleEditor(
    draft: WorkflowDraft,
    onDraftChange: (WorkflowDraft) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = draft.name,
            onValueChange = { onDraftChange(draft.copy(name = it)) },
            modifier = Modifier.weight(1f).testTag("workflow-title"),
            singleLine = true,
            textStyle = MaterialTheme.typography.headlineSmall.copy(color = MaterialTheme.colorScheme.onSurface),
            decorationBox = { field ->
                if (draft.name.isBlank()) {
                    Text("Workflow title", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                field()
            },
        )
    }
}

internal data class BlockSelection(val path: StepListPath, val stepId: String)

private data class PendingBlockPaste(val path: StepListPath, val index: Int, val entry: BlockClipboardEntry, val draft: WorkflowDraft)

private data class BlockClipboardActions(
    val clipboardAvailable: Boolean,
    val revealStepId: String?,
    val revealSetupTitle: String?,
    val onRevealConsumed: () -> Unit,
    val onIssue: (DraftIssue) -> Unit,
    val selectionMode: Boolean,
    val rangeSelection: Boolean,
    val selectedIds: Set<String>,
    val canCopy: Boolean,
    val canSaveRange: Boolean,
    val onCreateSaved: (StepListPath) -> Unit,
    val onSaveSelected: () -> Unit,
    val onEditSaved: (String, BlockSelection?) -> Unit,
    val onChooseSaved: (StepListPath, Int) -> Unit,
    val onToggleSelectionMode: () -> Unit,
    val onCopy: () -> Unit,
    val onSelect: (BlockSelection) -> Unit,
    val onPaste: (StepListPath, Int) -> Unit,
)

private val LocalBlockClipboardActions = compositionLocalOf<BlockClipboardActions?> { null }

internal data class StepBounds(val topInWindow: Float, val height: Int) {
    val centerInWindow: Float
        get() = topInWindow + height / 2f
}

internal data class StepLocation(val path: StepListPath, val stepId: String)

internal data class StepDragSource(
    val path: StepListPath,
    val stepId: String,
    val height: Int,
)

internal data class StepDropTarget(val path: StepListPath, val index: Int)

internal class StepDragCoordinator {
    val pipelineBounds = mutableMapOf<StepListPath, Rect>()
    val stepBounds = mutableMapOf<StepLocation, StepBounds>()
    var source by mutableStateOf<StepDragSource?>(null)
    var target by mutableStateOf<StepDropTarget?>(null)
    private var heldTopInWindow by mutableFloatStateOf(0f)
    private var sourceLayoutTopInWindow by mutableFloatStateOf(0f)
    val dragOffsetY: Float
        get() = heldTopInWindow - sourceLayoutTopInWindow
    var pointerWindowX by mutableFloatStateOf(0f)
    var pointerWindowY by mutableFloatStateOf(0f)

    fun start(path: StepListPath, stepId: String, pointer: Offset, draft: WorkflowDraft) {
        val bounds = stepBounds[StepLocation(path, stepId)] ?: return
        source = StepDragSource(path, stepId, bounds.height)
        heldTopInWindow = bounds.topInWindow
        sourceLayoutTopInWindow = bounds.topInWindow
        pointerWindowX = pointer.x
        pointerWindowY = pointer.y
        updateTarget(draft)
    }

    fun drag(delta: Offset, draft: WorkflowDraft) {
        heldTopInWindow += delta.y
        pointerWindowX += delta.x
        pointerWindowY += delta.y
        updateTarget(draft)
    }

    fun updatePipeline(path: StepListPath, bounds: Rect, draft: WorkflowDraft) {
        pipelineBounds[path] = bounds
        if (source != null) updateTarget(draft)
    }

    fun updateStep(path: StepListPath, stepId: String, bounds: StepBounds, draft: WorkflowDraft) {
        stepBounds[StepLocation(path, stepId)] = bounds
        if (source?.let { it.path == path && it.stepId == stepId } == true) {
            sourceLayoutTopInWindow = bounds.topInWindow
        }
        if (source != null) updateTarget(draft)
    }

    fun removeStep(path: StepListPath, stepId: String) {
        stepBounds.remove(StepLocation(path, stepId))
    }

    fun removePipeline(path: StepListPath) {
        pipelineBounds.remove(path)
        stepBounds.keys.filter { it.path == path }.forEach(stepBounds::remove)
        if (target?.path == path) target = null
    }

    fun end() {
        source = null
        target = null
        heldTopInWindow = 0f
        sourceLayoutTopInWindow = 0f
        pointerWindowX = 0f
        pointerWindowY = 0f
    }

    private fun updateTarget(draft: WorkflowDraft) {
        val active = source ?: return
        val pointer = Offset(pointerWindowX, pointerWindowY)
        val heldStep = draft.stepsAt(active.path).firstOrNull { it.id == active.stepId }
        val destinationPath = pipelineBounds.entries
            .asSequence()
            .filter { (_, bounds) -> bounds.contains(pointer) }
            .filterNot { (path, _) -> path.segments.any { it.parentId == active.stepId } }
            .filterNot { (path, _) -> heldStep is ReusableSection && path.segments.isNotEmpty() }
            .sortedWith(
                compareByDescending<Map.Entry<StepListPath, Rect>> { it.key.segments.size }
                    .thenBy { it.value.height },
            )
            .firstOrNull()
            ?.key
            ?: active.path
        val candidates = draft.stepsAt(destinationPath).filterNot { step ->
            destinationPath == active.path && step.id == active.stepId
        }
        // Offscreen lazy items have no bounds. Keep their actual indices when locating an insertion.
        val measured = candidates.mapIndexedNotNull { index, step ->
            stepBounds[StepLocation(destinationPath, step.id)]?.let { index to it.centerInWindow }
        }
        val index = measured.firstOrNull { (_, center) -> center >= pointerWindowY }?.first
            ?: measured.lastOrNull()?.let { it.first + 1 }
            ?: if (destinationPath == active.path) {
                draft.stepsAt(active.path).indexOfFirst { it.id == active.stepId }
            } else {
                candidates.size
            }
        target = StepDropTarget(destinationPath, index.coerceIn(0, candidates.size))
    }
}

@Composable
private fun WorkflowDraftCanvas(
    draft: WorkflowDraft,
    validation: DraftBuildResult,
    session: WorkflowEditorSession,
    isBusy: Boolean,
    statusMessage: String?,
    validationState: Boolean?,
    selection: BlockSelection?,
    showInlineInspector: Boolean,
    onAskAi: (() -> Unit)?,
    onSelectionChange: (BlockSelection) -> Unit,
    onDraftChange: (WorkflowDraft) -> Unit,
    onSave: () -> Unit,
    onRun: () -> Unit,
    onValidate: () -> Unit,
    onEditGeometry: (StepListPath, Int) -> Unit,
    onEditCondition: (StepListPath, Int) -> Unit,
    onAddTemplate: () -> Unit,
    loadPreview: suspend (AssetId, Int) -> TemplatePreviewData?,
    revisions: List<RevisionSummary>,
    onOpenRevision: (Int) -> Unit,
    onPickApplication: () -> Unit,
    scrollHeader: Boolean,
    modifier: Modifier = Modifier,
) {
    val scrollState = session.canvasScrollState
    val scope = rememberCoroutineScope()
    val canScrollUp by remember(scrollState) { derivedStateOf { scrollState.canScrollBackward } }
    val canScrollDown by remember(scrollState) { derivedStateOf { scrollState.canScrollForward } }
    val density = LocalDensity.current
    var toolbarHeight by remember(density) { mutableIntStateOf(with(density) { 140.dp.roundToPx() }) }
    val stepDragCoordinator = remember(draft.workflowId) { StepDragCoordinator() }
    LaunchedEffect(session.pendingBlockReveal, draft.workflowId) {
        val id = session.pendingBlockReveal ?: return@LaunchedEffect
        val location = draft.blockLocations().firstOrNull { it.step.id == id } ?: return@LaunchedEffect
        if (location.path.sectionId == null) {
            val rootId = location.path.segments.firstOrNull()?.parentId ?: id
            val index = draft.steps.filterNot { it is ReusableSection }.indexOfFirst { it.id == rootId }
            if (index >= 0) scrollState.scrollToItem(index + 1, if (scrollHeader) 0 else -toolbarHeight)
        }
    }
    LaunchedEffect(session.pendingSetupReveal) {
        if (session.pendingSetupReveal != null) {
            scrollState.scrollToItem(0)
            if (session.pendingSetupReveal !in setOf("Allowed apps", "Variables", "Image templates", "Saved blocks")) session.pendingSetupReveal = null
        }
    }
    val root = remember { StepListPath() }
    DisposableEffect(stepDragCoordinator) {
        onDispose {
            stepDragCoordinator.end()
            stepDragCoordinator.removePipeline(root)
        }
    }
    LaunchedEffect(stepDragCoordinator.source?.stepId, stepDragCoordinator.pointerWindowY) {
        while (stepDragCoordinator.source != null) {
            val bounds = stepDragCoordinator.pipelineBounds[root] ?: break
            val margin = bounds.height * 0.16f
            val scrollDelta = when {
                stepDragCoordinator.pointerWindowY < bounds.top + margin -> -20f
                stepDragCoordinator.pointerWindowY > bounds.bottom - margin -> 20f
                else -> break
            }
            withFrameNanos { }
            if (scrollState.scrollBy(scrollDelta) == 0f) break
        }
    }
    val horizontalPadding = 20.dp
    val verticalPadding = 12.dp
    val itemSpacing = 12.dp
    var canvasHeight by remember { mutableIntStateOf(0) }
    var canvasTop by remember { mutableFloatStateOf(0f) }
    var toolbarBottom by remember { mutableFloatStateOf(0f) }
    Box(modifier = modifier.onSizeChanged { canvasHeight = it.height }.onGloballyPositioned { canvasTop = it.positionInWindow().y }) {
        LazyColumn(
            state = scrollState,
            modifier = Modifier.fillMaxSize().onGloballyPositioned {
                val bounds = it.boundsInWindow()
                // The floating toolbar covers the top of the list; drag scrolling uses the visible area.
                val visible = if (scrollHeader) bounds else bounds.copy(top = minOf(bounds.bottom, bounds.top + toolbarHeight))
                stepDragCoordinator.updatePipeline(root, visible, draft)
            }.testTag("workflow-block-list"),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = horizontalPadding,
                end = horizontalPadding,
                top = if (scrollHeader) 0.dp else with(density) { toolbarHeight.toDp() },
                bottom = verticalPadding,
            ),
            verticalArrangement = Arrangement.spacedBy(itemSpacing),
        ) {
            item(key = "editor-header", contentType = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(itemSpacing)) {
                    if (scrollHeader) {
                        DisposableEffect(Unit) { onDispose { toolbarBottom = 0f } }
                        WorkflowTitleEditor(
                            draft = draft,
                            onDraftChange = onDraftChange,
                            modifier = Modifier.padding(top = 20.dp),
                        )
                        EditorToolbar(
                            draft = draft,
                            session = session,
                            validation = validation,
                            validationState = validationState,
                            isBusy = isBusy,
                            onDraftChange = onDraftChange,
                            onSave = onSave,
                            onRun = onRun,
                            onValidate = onValidate,
                            revisions = revisions,
                            onOpenRevision = onOpenRevision,
                            modifier = Modifier.onGloballyPositioned { toolbarBottom = it.boundsInWindow().bottom },
                        )
                    }
                    AllowedApplications(
                        session = session,
                        packages = draft.allowedPackagesText,
                        onPickApplication = onPickApplication,
                        onReorderApplications = { onDraftChange(draft.copy(allowedPackagesText = it.joinToString(", "))) },
                        onRemoveApplication = { packageName ->
                            onDraftChange(
                                draft.copy(
                                    allowedPackagesText = draft.allowedPackagesText.packageNames()
                                        .filterNot { it == packageName }
                                        .joinToString(", "),
                                ),
                            )
                        },
                    )
                    VariableSection(session, draft, onDraftChange)
                    SavedBlocksSection(session, draft, validation, onDraftChange) { session.pendingSavedBlocks = draft.pendingSavedBlocks() }
                    TemplateAssetSection(
                        session = session,
                        assets = draft.assetDescriptors,
                        assetNames = draft.assetNames,
                        referencedAssetIds = remember(draft.steps) { draft.referencedAssetIds() },
                        usageNumbers = remember(draft.steps) { draft.assetUsageNumbers() },
                        onAddTemplate = onAddTemplate,
                        loadPreview = loadPreview,
                        onRemoveTemplate = { assetId ->
                            invalidateTemplatePreview(assetId)
                            onDraftChange(draft.removeAsset(assetId))
                        },
                    )
                    if (session.blockSelectionMode) {
                        Text(
                            if (session.blockRangeSelection) {
                                if (session.blockRangeAnchor == null) "Select the first and last block" else "Select the last block"
                            } else {
                                "Select blocks · Tap select again for a range"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (session.blockRangeSelection) blockRangeColor() else MaterialTheme.colorScheme.primary,
                        )
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Execution", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        Text("${draft.steps.count { it !is ReusableSection && it !is StageBoundary }} blocks", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (draft.steps.none { it !is ReusableSection }) {
                item(key = "empty-blocks") { Text("No blocks yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            itemsIndexed(draft.steps.mapIndexed { index, step -> index to step }.filterNot { it.second is ReusableSection }, key = { _, item -> item.second.id }, contentType = { _, item -> item.second::class }) { _, item ->
                val (index, step) = item
                StepEditorItem(
                    draft = draft,
                    path = root,
                    index = index,
                    step = step,
                    validation = validation,
                    selection = selection,
                    showInlineInspector = showInlineInspector,
                    onSelectionChange = onSelectionChange,
                    onDraftChange = onDraftChange,
                    onEditGeometry = onEditGeometry,
                    onEditCondition = onEditCondition,
                    dragCoordinator = stepDragCoordinator,
                )
            }
            item(key = "add-block", contentType = "footer") {
                StepListFooter(draft, root, onDraftChange, stepDragCoordinator)
            }
            item(key = "editor-status", contentType = "footer") {
                statusMessage?.let { message -> Text(message, color = MaterialTheme.colorScheme.primary) }
            }
        }
        if (!scrollHeader) {
            EditorToolbar(
                draft = draft,
                session = session,
                validation = validation,
                validationState = validationState,
                isBusy = isBusy,
                onDraftChange = onDraftChange,
                onSave = onSave,
                onRun = onRun,
                onValidate = onValidate,
                revisions = revisions,
                onOpenRevision = onOpenRevision,
                modifier = Modifier.align(Alignment.TopCenter).onSizeChanged { toolbarHeight = it.height }.onGloballyPositioned { toolbarBottom = it.boundsInWindow().bottom }
                    .padding(horizontal = horizontalPadding, vertical = verticalPadding),
            )
        }
        val controlGap = with(density) { 8.dp.toPx() }
        val fullControlHeight = with(density) { 148.dp.toPx() }
        val chatHeight = with(density) { 52.dp.toPx() }
        val controlsFit by remember(chatHeight, controlGap) { derivedStateOf { canvasHeight - (toolbarBottom - canvasTop + controlGap).coerceAtLeast(0f) >= chatHeight } }
        val showScrollArrows by remember(fullControlHeight, controlGap) { derivedStateOf { canvasHeight - (toolbarBottom - canvasTop + controlGap).coerceAtLeast(0f) >= fullControlHeight } }
        if (onAskAi != null && controlsFit) {
            val topInset by animateDpAsState(if (showScrollArrows && !canScrollUp) 48.dp else 0.dp, tween(160), label = "scroll-control-top")
            val bottomInset by animateDpAsState(if (showScrollArrows && !canScrollDown) 48.dp else 0.dp, tween(160), label = "scroll-control-bottom")
            val controlHeight = if (showScrollArrows) 148.dp else 52.dp
            val controlHeightPx = if (showScrollArrows) fullControlHeight else chatHeight
            val travel = (canvasHeight - controlHeightPx).coerceAtLeast(0f)
            Box(
                Modifier.align(Alignment.CenterEnd).padding(end = horizontalPadding).size(52.dp, controlHeight)
                    .offset { androidx.compose.ui.unit.IntOffset(0, editorControlOffset(canvasHeight, toolbarBottom - canvasTop + controlGap, controlHeightPx, session.chatVerticalPosition)) }
                    .testTag("workflow-scroll-controls"),
            ) {
                Surface(Modifier.fillMaxSize().padding(top = topInset, bottom = bottomInset), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 4.dp) { }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (showScrollArrows) {
                        Box(Modifier.size(52.dp, 48.dp), contentAlignment = Alignment.BottomCenter) {
                            androidx.compose.animation.AnimatedVisibility(canScrollUp, enter = expandVertically(tween(160), expandFrom = Alignment.Bottom) + fadeIn(tween(110)), exit = shrinkVertically(tween(140), shrinkTowards = Alignment.Bottom) + fadeOut(tween(90))) {
                                IconButton(onClick = { scope.launch { scrollState.animateScrollToBoundary(towardTop = true) } }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Outlined.KeyboardArrowUp, "Scroll to top")
                                }
                            }
                        }
                    }
                    IconButton(
                        onClick = onAskAi,
                        modifier = Modifier.size(52.dp).testTag("workflow-ai-chat-button")
                            .semantics {
                                customActions = listOf(
                                    CustomAccessibilityAction("Move chat up") {
                                        session.chatVerticalPosition = (session.chatVerticalPosition - 0.15f).coerceAtLeast(0f)
                                        true
                                    },
                                    CustomAccessibilityAction("Move chat down") {
                                        session.chatVerticalPosition = (session.chatVerticalPosition + 0.15f).coerceAtMost(1f)
                                        true
                                    },
                                )
                            }
                            .pointerInput(travel) {
                                detectDragGesturesAfterLongPress { change, drag ->
                                    change.consume()
                                    if (travel > 0f) {
                                        val top = (toolbarBottom - canvasTop + controlGap).coerceIn(0f, travel)
                                        val current = (session.chatVerticalPosition * travel).coerceAtLeast(top)
                                        session.chatVerticalPosition = ((current + drag.y).coerceIn(top, travel) / travel)
                                    }
                                }
                            },
                    ) {
                        Icon(Icons.Outlined.ChatBubbleOutline, "Ask AI", tint = MaterialTheme.colorScheme.primary)
                    }
                    if (showScrollArrows) {
                        Box(Modifier.size(52.dp, 48.dp), contentAlignment = Alignment.TopCenter) {
                            androidx.compose.animation.AnimatedVisibility(canScrollDown, enter = expandVertically(tween(160), expandFrom = Alignment.Top) + fadeIn(tween(110)), exit = shrinkVertically(tween(140), shrinkTowards = Alignment.Top) + fadeOut(tween(90))) {
                                IconButton(onClick = { scope.launch { scrollState.animateScrollToBoundary(towardTop = false) } }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Outlined.KeyboardArrowDown, "Scroll to bottom")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun editorControlOffset(canvasHeight: Int, toolbarBottom: Float, controlHeight: Float, position: Float): Int {
    val travel = (canvasHeight - controlHeight).coerceAtLeast(0f)
    val top = toolbarBottom.coerceIn(0f, travel)
    return ((position.coerceIn(0f, 1f) * travel).coerceAtLeast(top) - travel / 2f).roundToInt()
}

// Scroll measured pixels each frame so distant items never trigger lazy-list seeking jumps.
private suspend fun LazyListState.animateScrollToBoundary(towardTop: Boolean) {
    val durationScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    if (durationScale == 0f) {
        if (layoutInfo.totalItemsCount > 0) {
            scrollToItem(if (towardTop) 0 else layoutInfo.totalItemsCount - 1)
            if (!towardTop) scrollBy(layoutInfo.viewportSize.height.toFloat())
        }
        return
    }
    scroll {
        val maximumSpeed = layoutInfo.viewportSize.height.coerceAtLeast(1) * 8f / durationScale
        val acceleration = maximumSpeed * 5f
        var speed = 0f
        var previousFrame = withFrameNanos { it }
        while (if (towardTop) canScrollBackward else canScrollForward) {
            val frame = withFrameNanos { it }
            val seconds = ((frame - previousFrame) / 1_000_000_000f).coerceIn(0f, 0.032f)
            previousFrame = frame
            val layout = layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull() ?: break
            val averageSize = layout.visibleItemsInfo.sumOf { it.size }.toFloat() / layout.visibleItemsInfo.size
            // Unmeasured rows only estimate braking distance; scrolling always ends at the actual boundary.
            val remaining = if (towardTop) {
                firstVisibleItemIndex * averageSize + firstVisibleItemScrollOffset
            } else {
                (layout.totalItemsCount - last.index - 1) * averageSize + last.offset + last.size + layout.afterContentPadding - layout.viewportEndOffset
            }.coerceAtLeast(0f)
            speed = minOf(maximumSpeed, speed + acceleration * seconds, sqrt(2f * acceleration * remaining))
            val delta = (speed * seconds).coerceAtLeast(1f) * if (towardTop) -1f else 1f
            if (scrollBy(delta) == 0f) break
        }
    }
}

@Composable
private fun EditorToolbar(
    draft: WorkflowDraft,
    session: WorkflowEditorSession,
    validation: DraftBuildResult,
    validationState: Boolean?,
    isBusy: Boolean,
    onDraftChange: (WorkflowDraft) -> Unit,
    onSave: () -> Unit,
    onRun: () -> Unit,
    onValidate: () -> Unit,
    revisions: List<RevisionSummary>,
    onOpenRevision: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val recording = LocalRecordingEditorControls.current
    val clipboard = LocalBlockClipboardActions.current
    if (recording?.onClose != null) {
        Surface(modifier, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Recording paused", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                IconButton(session::undo, enabled = session.canUndo && !isBusy) { Icon(Icons.AutoMirrored.Outlined.Undo, "Undo") }
                IconButton(session::redo, enabled = session.canRedo && !isBusy) { Icon(Icons.AutoMirrored.Outlined.Redo, "Redo") }
                IconButton(recording.onClose, enabled = !isBusy) { Icon(Icons.Outlined.CheckCircle, "Back to recording") }
            }
        }
        return
    }
    Surface(modifier = modifier.testTag("workflow-toolbar"), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.92f), tonalElevation = 0.dp) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    modifier = Modifier.height(48.dp),
                    onClick = {
                        val viewport = draft.viewport
                        val orientation = if (viewport.recordedOrientation == DisplayOrientation.PORTRAIT) {
                            DisplayOrientation.LANDSCAPE
                        } else {
                            DisplayOrientation.PORTRAIT
                        }
                        onDraftChange(
                            draft.copy(
                                viewport = viewport.copy(
                                    recordedWidthPx = viewport.recordedHeightPx,
                                    recordedHeightPx = viewport.recordedWidthPx,
                                    recordedOrientation = orientation,
                                ),
                            ),
                        )
                    },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.Outlined.ScreenRotation,
                            contentDescription = "Switch workflow orientation",
                            modifier = Modifier.size(24.dp),
                        )
                        Text(
                            if (draft.viewport.recordedOrientation == DisplayOrientation.PORTRAIT) "Portrait" else "Landscape",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                RevisionSelector(
                    session = session,
                    currentRevision = draft.lastSavedRevision,
                    dirty = session.isDirty,
                    revisions = revisions,
                    onOpenRevision = onOpenRevision,
                    modifier = Modifier.weight(1f).height(48.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                    IconButton(onClick = session::undo, enabled = session.canUndo && !isBusy) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo")
                    }
                    if (clipboard?.selectionMode == true) {
                        IconButton(onClick = clipboard.onSaveSelected, enabled = clipboard.canCopy && !isBusy) { Icon(Icons.Outlined.BookmarkAdd, "Save selected blocks") }
                    } else {
                        IconButton(onClick = session::redo, enabled = session.canRedo && !isBusy) {
                            Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo")
                        }
                    }
                    IconButton(
                        onClick = { clipboard?.onToggleSelectionMode?.invoke() },
                        enabled = !isBusy,
                    ) {
                        Icon(
                            Icons.Outlined.SelectAll,
                            contentDescription = when {
                                clipboard?.rangeSelection == true -> "Finish range selection"
                                clipboard?.selectionMode == true -> "Select a range of blocks"
                                else -> "Select blocks to copy"
                            },
                            tint = when {
                                clipboard?.rangeSelection == true -> blockRangeColor()
                                clipboard?.selectionMode == true -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                    IconButton(
                        onClick = { clipboard?.onCopy?.invoke() },
                        enabled = !isBusy && clipboard?.canCopy == true,
                    ) { Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy selected blocks") }
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .combinedClickable(
                            enabled = !isBusy,
                            onClick = onValidate,
                            onLongClick = {
                                if (validation.issues.isNotEmpty()) session.validationDetailsVisible = true
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.CheckCircle,
                        contentDescription = "Validate workflow. Long press for failure details",
                        tint = when (validationState) {
                            true -> MaterialTheme.colorScheme.primary
                            false -> MaterialTheme.colorScheme.error
                            null -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                IconButton(
                    onClick = onRun,
                    enabled = !isBusy && validation.document != null,
                ) { Icon(Icons.Outlined.PlayArrow, contentDescription = "Run workflow") }
                IconButton(
                    onClick = onSave,
                    enabled = !isBusy && validation.document != null && (session.isDirty || session.requiresRevisionSave),
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.Save, contentDescription = "Save revision ${draft.nextRevision}")
                    }
                }
            }
        }
    }
}

private fun DraftIssue.displayMessage(draft: WorkflowDraft): String = draft.issueDisplay(this).let { "${it.title}: ${it.message}" }

@Composable
private fun RevisionSelector(
    session: WorkflowEditorSession,
    currentRevision: Int?,
    dirty: Boolean,
    revisions: List<RevisionSummary>,
    onOpenRevision: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by session::revisionPickerExpanded
    Box(modifier) {
        Surface(
            onClick = { expanded = !expanded },
            enabled = revisions.isNotEmpty(),
            modifier = Modifier.fillMaxSize().semantics { contentDescription = "Choose workflow revision" },
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Box(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                Text(
                    currentRevision?.let { "Revision $it" + if (dirty) " •" else "" } ?: "Unsaved",
                )
            }
        }
    }
}

@Composable
private fun AllowedApplications(
    session: WorkflowEditorSession,
    packages: String,
    onPickApplication: () -> Unit,
    onRemoveApplication: (String) -> Unit,
    onReorderApplications: (List<String>) -> Unit,
) {
    val packageNames = remember(packages) { packages.packageNames() }
    var expanded by session::allowedAppsExpanded
    EditorSetupSection("Allowed apps", Icons.Outlined.Apps, expanded, { expanded = !expanded }, onPickApplication, "Add allowed app") {
        if (packageNames.isEmpty()) {
            Text("No apps added.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            AllowedApplicationRow(packageNames, onRemoveApplication, onReorderApplications)
        }
    }
}

@Composable
private fun BlockInspector(
    draft: WorkflowDraft,
    selection: BlockSelection?,
    onDraftChange: (WorkflowDraft) -> Unit,
    onEditGeometry: (StepListPath, Int) -> Unit,
    onEditCondition: (StepListPath, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val index = selection?.let { selected -> draft.stepsAt(selected.path).indexOfFirst { it.id == selected.stepId } } ?: -1
    val step = selection?.let { draft.stepsAt(it.path).getOrNull(index) }
    Column(
        modifier = modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Block inspector", style = MaterialTheme.typography.titleLarge)
        if (selection == null || step == null) {
            Text("Select a block to edit its fields.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(step.displayName(), style = MaterialTheme.typography.titleMedium)
            EditableStepSummary(draft, selection.path, index, step, onDraftChange)
            StepEditorFields(
                draft = draft,
                path = selection.path,
                index = index,
                step = step,
                onDraftChange = onDraftChange,
                onEditGeometry = onEditGeometry,
                onEditCondition = onEditCondition,
            )
        }
    }
}

@Composable
private fun TemplateAssetSection(
    session: WorkflowEditorSession,
    assets: List<com.veyarc.data.storage.WorkflowAssetDescriptor>,
    assetNames: Map<String, String>,
    referencedAssetIds: Set<String>,
    usageNumbers: Map<String, TemplateUsageNumbers>,
    onAddTemplate: () -> Unit,
    loadPreview: suspend (AssetId, Int) -> TemplatePreviewData?,
    onRemoveTemplate: (com.veyarc.model.AssetId) -> Unit,
) {
    val context = LocalContext.current
    var expanded by session::templatesExpanded
    var renameTarget by session::renameTemplateTarget
    val templateScroll = session.templateScrollState
    val edgeScroll = remember(templateScroll) { TemplateListScroll(templateScroll) }
    EditorSetupSection("Image templates", Icons.Outlined.Image, expanded, { expanded = !expanded }, onAddTemplate, "Add image template") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (assets.isEmpty()) {
                Text("No templates added.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 288.dp).nestedScroll(edgeScroll).pointerInput(edgeScroll) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            edgeScroll.startGesture()
                        }
                    }.testTag("workflow-template-list"),
                    state = templateScroll,
                    overscrollEffect = null,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(assets, key = { _, asset -> asset.assetId.value }) { index, asset ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                session.renameTemplateName = assetNames[asset.assetId.value].orEmpty()
                                renameTarget = asset.assetId
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    assetNames[asset.assetId.value] ?: "Template ${index + 1}",
                                    color = if (asset.assetId.value in referencedAssetIds) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.82f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                                Text(
                                    listOfNotNull(
                                        asset.addedAtMs?.let { java.text.SimpleDateFormat("dd/MM/yy HH:mm", java.util.Locale.ROOT).format(java.util.Date(it)) },
                                        asset.byteCount?.let { android.text.format.Formatter.formatShortFileSize(context, it) },
                                        usageNumbers[asset.assetId.value]?.subtitle()?.takeIf { it.isNotEmpty() },
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { session.editTemplateTarget = asset.assetId }) {
                                Icon(Icons.Outlined.Edit, contentDescription = "Edit image template")
                            }
                            IconButton(onClick = { onRemoveTemplate(asset.assetId) }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Remove image template")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun EditorSetupSection(
    title: String,
    icon: ImageVector,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAdd: () -> Unit,
    addDescription: String,
    content: @Composable () -> Unit,
) {
    val navigation = LocalBlockClipboardActions.current
    val revealRequester = remember(title) { BringIntoViewRequester() }
    LaunchedEffect(navigation?.revealSetupTitle) {
        if (navigation?.revealSetupTitle == title) {
            withFrameNanos { }
            revealRequester.bringIntoView()
            navigation.onRevealConsumed()
        }
    }
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            Row(Modifier.bringIntoViewRequester(revealRequester), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(interactionSource = null, indication = null, onClick = onToggle), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                }
                IconButton(onClick = onAdd) { Icon(Icons.Outlined.Add, addDescription, tint = MaterialTheme.colorScheme.primary) }
            }
            AnimatedVisibility(expanded, enter = fadeIn(tween(120)) + expandVertically(tween(120)), exit = fadeOut(tween(100)) + shrinkVertically(tween(100))) {
                Box(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 12.dp)) { content() }
            }
            ExpansionScrollAnchor(expanded)
        }
    }
}

@Composable
internal fun StepListEditor(
    draft: WorkflowDraft,
    path: StepListPath,
    heading: String,
    validation: DraftBuildResult,
    selection: BlockSelection?,
    showInlineInspector: Boolean,
    onSelectionChange: (BlockSelection) -> Unit,
    onDraftChange: (WorkflowDraft) -> Unit,
    onEditGeometry: (StepListPath, Int) -> Unit,
    onEditCondition: (StepListPath, Int) -> Unit,
    dragCoordinator: StepDragCoordinator,
) {
    DisposableEffect(path) {
        onDispose { dragCoordinator.removePipeline(path) }
    }
    Column(
        modifier = Modifier.onGloballyPositioned { coordinates ->
            dragCoordinator.updatePipeline(path, coordinates.boundsInWindow(), draft)
        },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(heading, style = MaterialTheme.typography.titleMedium)
        val steps = draft.stepsAt(path)
        if (steps.isEmpty()) Text("No blocks in this branch yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        steps.forEachIndexed { index, step ->
            key(step.id) {
                StepEditorItem(
                    draft, path, index, step, validation, selection, showInlineInspector,
                    onSelectionChange, onDraftChange, onEditGeometry, onEditCondition, dragCoordinator,
                )
            }
        }
        StepListFooter(draft, path, onDraftChange, dragCoordinator)
    }
}

@Composable
private fun StepEditorItem(
    draft: WorkflowDraft,
    path: StepListPath,
    index: Int,
    step: WorkflowStep,
    validation: DraftBuildResult,
    selection: BlockSelection?,
    showInlineInspector: Boolean,
    onSelectionChange: (BlockSelection) -> Unit,
    onDraftChange: (WorkflowDraft) -> Unit,
    onEditGeometry: (StepListPath, Int) -> Unit,
    onEditCondition: (StepListPath, Int) -> Unit,
    dragCoordinator: StepDragCoordinator,
) {
    val steps = draft.stepsAt(path)
    val savedActions = LocalBlockClipboardActions.current
    val revealRequester = remember(step.id) { BringIntoViewRequester() }
    LaunchedEffect(savedActions?.revealStepId) {
        if (savedActions?.revealStepId == step.id) {
            withFrameNanos { }
            revealRequester.bringIntoView()
            savedActions.onRevealConsumed()
        }
    }
    val liveRecording = LocalRecordingEditorControls.current?.onClose != null
    val activeDrag = dragCoordinator.source
    val dropTarget = dragCoordinator.target
    val sourceIndex = if (activeDrag?.path == path) steps.indexOfFirst { it.id == activeDrag.stepId } else -1
    val targetIndex = if (dropTarget?.path == path) dropTarget.index else -1
    val density = androidx.compose.ui.platform.LocalDensity.current
    val shiftDistance = (activeDrag?.height ?: 0) + with(density) { (if (path.segments.isEmpty()) 12.dp else 8.dp).toPx() }
    val container = LocalPinnableContainer.current
    val holdsDrag = activeDrag?.stepId == step.id || activeDrag?.path?.segments?.any { it.parentId == step.id } == true
    DisposableEffect(container, holdsDrag) {
        val handle = if (holdsDrag) container?.pin() else null
        onDispose { handle?.release() }
    }
    DisposableEffect(path, step.id) {
        onDispose { dragCoordinator.removeStep(path, step.id) }
    }
    val issuePrefix = draft.modelPath(path, index)
    val neighborShift = when {
        activeDrag == null -> 0f

        activeDrag.path == path && dropTarget?.path == path &&
            sourceIndex < targetIndex && index in (sourceIndex + 1)..targetIndex -> -shiftDistance

        activeDrag.path == path && dropTarget?.path == path &&
            sourceIndex > targetIndex && index in targetIndex until sourceIndex -> shiftDistance

        activeDrag.path == path && dropTarget?.path != path && index > sourceIndex -> -shiftDistance

        activeDrag.path != path && dropTarget?.path == path && index >= targetIndex -> shiftDistance

        else -> 0f
    }
    val animatedShift by animateFloatAsState(neighborShift, tween(100), label = "block insertion")
    CompositionLocalProvider(LocalRippleConfiguration provides null) {
        Box(Modifier.bringIntoViewRequester(revealRequester).testTag("workflow-block-${step.id}")) {
            StepCard(
                draft = draft,
                path = path,
                index = index,
                step = step,
                validation = validation,
                issues = validation.issues.filter { issue ->
                    issue.path == issuePrefix || issue.path.startsWith("$issuePrefix/")
                },
                selection = selection,
                showInlineInspector = showInlineInspector,
                onSelectionChange = onSelectionChange,
                onDraftChange = onDraftChange,
                onEditGeometry = onEditGeometry,
                onEditCondition = onEditCondition,
                dragCoordinator = dragCoordinator,
                translationY = when {
                    step.id == activeDrag?.stepId -> dragCoordinator.dragOffsetY
                    activeDrag != null -> animatedShift
                    else -> 0f
                },
                dragging = step.id == activeDrag?.stepId,
                onMeasured = { dragCoordinator.updateStep(path, step.id, it, draft) },
                onDragStart = { initialPointerY ->
                    onSelectionChange(BlockSelection(path, step.id))
                    dragCoordinator.start(path, step.id, initialPointerY, draft)
                },
                onDrag = { delta ->
                    dragCoordinator.drag(delta, draft)
                },
                onDragFinished = { commit ->
                    val source = dragCoordinator.source
                    val target = dragCoordinator.target
                    if (commit && source != null && target != null) {
                        val from = draft.stepsAt(source.path).indexOfFirst { it.id == source.stepId }
                        if (from >= 0) {
                            val moved = draft.moveStepTo(source.path, from, target.path, target.index)
                            if (moved != draft) {
                                onDraftChange(moved)
                                onSelectionChange(BlockSelection(target.path, source.stepId))
                            }
                        }
                    }
                    dragCoordinator.end()
                },
                onInsertAfter = { kind ->
                    when (kind) {
                        WorkflowStepKind.SECTION -> savedActions?.onCreateSaved?.invoke(path)

                        WorkflowStepKind.RUN_SECTION -> savedActions?.onChooseSaved?.invoke(path, index + 1)

                        else -> {
                            val added = draft.insertStep(path, index + 1, kind, draft.allowedPackagesText.firstPackageOrDefault())
                            onDraftChange(if (liveRecording) added.updateStep(path, index + 1) { it.emptyRecordingBody() } else added)
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun StepListFooter(
    draft: WorkflowDraft,
    path: StepListPath,
    onDraftChange: (WorkflowDraft) -> Unit,
    dragCoordinator: StepDragCoordinator,
) {
    val clipboard = LocalBlockClipboardActions.current
    val liveRecording = LocalRecordingEditorControls.current?.onClose != null
    val density = androidx.compose.ui.platform.LocalDensity.current
    val steps = draft.stepsAt(path)
    val activeDrag = dragCoordinator.source
    val dropTarget = dragCoordinator.target
    val targetIndex = if (dropTarget?.path == path) dropTarget.index else -1
    val shiftDistance = (activeDrag?.height ?: 0) + with(density) { (if (path.segments.isEmpty()) 12.dp else 8.dp).toPx() }
    val bottomGap by animateDpAsState(
        targetValue = if (
            activeDrag != null &&
            steps.isNotEmpty() &&
            activeDrag.path != path &&
            dropTarget?.path == path &&
            targetIndex == steps.size
        ) {
            with(density) { shiftDistance.toDp() }
        } else {
            0.dp
        },
        animationSpec = tween(100),
        label = "nested block insertion gap",
    )
    Column(Modifier.fillMaxWidth()) {
        if (bottomGap > 0.dp) Spacer(Modifier.height(bottomGap))
        val recording = LocalRecordingEditorControls.current
        Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
            AddBlockMenu(
                canAddVariable = draft.variables.isNotEmpty(),
                canAddSection = clipboard?.canSaveRange == true,
                canRunSection = draft.steps.reusableSections().isNotEmpty(),
                canExitLoop = path.canExitLoop,
                canFinishSequence = path.sectionId != null,
                compact = true,
                canAddJump = steps.any { it !is ReusableSection } || path.segments.isNotEmpty(),
                modifier = Modifier,
                onRecord = recording?.let { { it.onRecord(path, steps.size) } },
                onAdd = { kind ->
                    when (kind) {
                        WorkflowStepKind.SECTION -> clipboard?.onCreateSaved?.invoke(path)

                        WorkflowStepKind.RUN_SECTION -> clipboard?.onChooseSaved?.invoke(path, steps.size)

                        else -> {
                            val added = draft.addStep(path, kind, draft.allowedPackagesText.firstPackageOrDefault())
                            onDraftChange(if (liveRecording) added.updateStep(path, steps.size) { it.emptyRecordingBody() } else added)
                        }
                    }
                },
                onPaste = { clipboard?.onPaste?.invoke(path, steps.size) },
            )
            recording?.let {
                TextButton(onClick = { it.onRecord(path, steps.size) }, enabled = !it.preparing, modifier = Modifier.testTag("record-here-${path.segments.lastOrNull()?.branch ?: "workflow"}")) {
                    if (it.preparing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(if (it.preparing) "Preparing…" else "Record here")
                }
            }
        }
    }
}

@Composable
private fun StepCard(
    draft: WorkflowDraft,
    path: StepListPath,
    index: Int,
    step: WorkflowStep,
    validation: DraftBuildResult,
    issues: List<DraftIssue>,
    selection: BlockSelection?,
    showInlineInspector: Boolean,
    onSelectionChange: (BlockSelection) -> Unit,
    onDraftChange: (WorkflowDraft) -> Unit,
    onEditGeometry: (StepListPath, Int) -> Unit,
    onEditCondition: (StepListPath, Int) -> Unit,
    dragCoordinator: StepDragCoordinator,
    translationY: Float,
    dragging: Boolean,
    onMeasured: (StepBounds) -> Unit,
    onDragStart: (Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragFinished: (Boolean) -> Unit,
    onInsertAfter: (WorkflowStepKind) -> Unit,
) {
    val clipboard = LocalBlockClipboardActions.current
    var positionInWindow by remember(step.id) { mutableStateOf(Offset.Zero) }
    var dragHandlePositionInWindow by remember(step.id) { mutableStateOf(Offset.Zero) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val liftScale by animateFloatAsState(if (dragging) 1.025f else 1f, tween(100), label = "block lift")
    val currentDragStart by rememberUpdatedState(onDragStart)
    val currentDrag by rememberUpdatedState(onDrag)
    val currentDragFinished by rememberUpdatedState(onDragFinished)
    val deleteZoneWidthPx = with(density) { 48.dp.toPx() }
    var overDelete by remember(step.id) { mutableStateOf(false) }
    val currentOverDelete by rememberUpdatedState(overDelete)
    val currentDelete by rememberUpdatedState { onDraftChange(draft.removeStep(path, index)) }
    val expanded = step !is RunSection && step.id !in draft.collapsedStepIds
    val category = step.blockCategory()
    val accent = category.accent()
    val selected = if (clipboard?.selectionMode == true) step.id in clipboard.selectedIds else selection?.stepId == step.id
    val containsDraggedBlock = dragCoordinator.source?.path?.segments?.any { it.parentId == step.id } == true
    if (step is StageBoundary) {
        StageBoundaryRow(
            draft = draft,
            path = path,
            index = index,
            translationY = translationY,
            dragging = dragging,
            onSelectionChange = onSelectionChange,
            onDraftChange = onDraftChange,
            onMeasured = onMeasured,
            onDragStart = onDragStart,
            onDrag = onDrag,
            onDragFinished = onDragFinished,
            onInsertAfter = onInsertAfter,
        )
        return
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (dragging || containsDraggedBlock) 2f else 0f)
            .onGloballyPositioned {
                positionInWindow = it.positionInWindow()
                onMeasured(StepBounds(positionInWindow.y, it.size.height))
            }
            .graphicsLayer {
                this.translationY = translationY
                scaleX = liftScale
                scaleY = liftScale
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 22.dp)
                .background(category.containerColor(selected), category.shape())
                .clickable {
                    onSelectionChange(BlockSelection(path, step.id))
                    if (clipboard?.selectionMode != true) {
                        if (step is RunSection) {
                            clipboard?.onEditSaved?.invoke(step.sectionId, BlockSelection(path, step.id))
                        } else {
                            onDraftChange(draft.toggleCollapsed(step.id))
                        }
                    }
                },
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { dragHandlePositionInWindow = it.positionInWindow() }
                        .pointerInput(step.id) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    overDelete = false
                                    currentDragStart(dragHandlePositionInWindow + it)
                                },
                                onDragEnd = {
                                    if (currentOverDelete) {
                                        currentDragFinished(false)
                                        currentDelete()
                                    } else {
                                        currentDragFinished(true)
                                    }
                                    overDelete = false
                                },
                                onDragCancel = {
                                    overDelete = false
                                    currentDragFinished(false)
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    overDelete = isOverDeleteTarget(change.position.x, size.width, deleteZoneWidthPx)
                                    currentDrag(amount)
                                },
                            )
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(category.icon, contentDescription = null, tint = accent)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${executionNumberAt(draft.stepsAt(path), index)}. ${if (step is RunSection) draft.steps.reusableSections()[step.sectionId]?.name ?: "Choose saved blocks" else step.displayName()}",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (issues.isNotEmpty()) Text("Needs attention", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }
                    if (step is RunSection) draft.steps.reusableSections()[step.sectionId]?.let { SavedBlockMode(it) }
                    if (step.hasEditableGeometry()) {
                        IconButton(onClick = { onEditGeometry(path, index) }) {
                            Icon(Icons.Outlined.Edit, contentDescription = if (step is com.veyarc.model.CaptureImage) "Edit capture area" else "Edit touch geometry")
                        }
                    }
                    if (step.conditionOrNull() != null) {
                        IconButton(onClick = { onEditCondition(path, index) }) {
                            Icon(Icons.Outlined.Tune, contentDescription = "Edit condition")
                        }
                    }
                    Box(
                        modifier = Modifier.background(
                            if (dragging && overDelete) MaterialTheme.colorScheme.errorContainer else Color.Transparent,
                            CircleShape,
                        ),
                    ) {
                        IconButton(onClick = { onDraftChange(draft.removeStep(path, index)) }) {
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = "Remove block",
                                tint = if (dragging && overDelete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                AnimatedVisibility(expanded, enter = expandVertically(tween(140)) + fadeIn(tween(90)), exit = shrinkVertically(tween(120)) + fadeOut(tween(70))) {
                    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        EditableStepSummary(draft, path, index, step, onDraftChange)
                        issues.forEach { issue ->
                            EditorIssueRow(draft, issue, showTitle = false) { clipboard?.onIssue?.invoke(issue) }
                        }
                        if (showInlineInspector) {
                            StepEditorFields(
                                draft = draft,
                                path = path,
                                index = index,
                                step = step,
                                onDraftChange = onDraftChange,
                                onEditGeometry = onEditGeometry,
                                onEditCondition = onEditCondition,
                            )
                        }
                        NestedStepLists(
                            draft = draft,
                            path = path,
                            step = step,
                            validation = validation,
                            selection = selection,
                            showInlineInspector = showInlineInspector,
                            onSelectionChange = onSelectionChange,
                            onDraftChange = onDraftChange,
                            onEditGeometry = onEditGeometry,
                            onEditCondition = onEditCondition,
                            dragCoordinator = dragCoordinator,
                        )
                    }
                }
                ExpansionScrollAnchor(expanded)
            }
        }
        Box(modifier = Modifier.matchParentSize()) {
            ExecutionRail(
                accent = accent,
                terminal = step is Stop,
                modifier = Modifier.align(Alignment.TopStart).width(22.dp).fillMaxHeight(),
            )
            if (draft.stepsAt(path).drop(index + 1).any { it !is ReusableSection } && !dragging) {
                AddBlockMenu(
                    canAddVariable = draft.variables.isNotEmpty(),
                    canAddSection = clipboard?.canSaveRange == true,
                    canRunSection = draft.steps.reusableSections().isNotEmpty(),
                    canExitLoop = path.canExitLoop,
                    canFinishSequence = path.sectionId != null,
                    compact = true,
                    subdued = true,
                    canAddJump = draft.stepsAt(path).size > 1 || path.segments.isNotEmpty() || step !is Jump,
                    modifier = Modifier.align(Alignment.BottomStart).offset(x = 2.dp, y = 24.dp).zIndex(3f),
                    onAdd = onInsertAfter,
                    onPaste = { clipboard?.onPaste?.invoke(path, index + 1) },
                    onRecord = LocalRecordingEditorControls.current?.let { recording -> { recording.onRecord(path, index + 1) } },
                )
            }
        }
    }
}

@Composable
private fun StageBoundaryRow(
    draft: WorkflowDraft,
    path: StepListPath,
    index: Int,
    translationY: Float,
    dragging: Boolean,
    onSelectionChange: (BlockSelection) -> Unit,
    onDraftChange: (WorkflowDraft) -> Unit,
    onMeasured: (StepBounds) -> Unit,
    onDragStart: (Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragFinished: (Boolean) -> Unit,
    onInsertAfter: (WorkflowStepKind) -> Unit,
) {
    val clipboard = LocalBlockClipboardActions.current
    val step = draft.stepsAt(path)[index] as StageBoundary
    val density = androidx.compose.ui.platform.LocalDensity.current
    var positionInWindow by remember(step.id) { mutableStateOf(Offset.Zero) }
    val stageNumber = draft.stepsAt(path).take(index + 1).count { it is StageBoundary }
    val liftScale by animateFloatAsState(if (dragging) 1.025f else 1f, tween(100), label = "boundary lift")
    val currentDragStart by rememberUpdatedState(onDragStart)
    val currentDrag by rememberUpdatedState(onDrag)
    val currentDragFinished by rememberUpdatedState(onDragFinished)
    val deleteZoneWidthPx = with(density) { 48.dp.toPx() }
    var overDelete by remember(step.id) { mutableStateOf(false) }
    val currentOverDelete by rememberUpdatedState(overDelete)
    val currentDelete by rememberUpdatedState { onDraftChange(draft.removeStep(path, index)) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (dragging) 2f else 0f)
            .onGloballyPositioned {
                positionInWindow = it.positionInWindow()
                onMeasured(StepBounds(positionInWindow.y, it.size.height))
            }
            .graphicsLayer {
                this.translationY = translationY
                scaleX = liftScale
                scaleY = liftScale
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (clipboard?.selectionMode == true && step.id in clipboard.selectedIds) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent,
                    MaterialTheme.shapes.small,
                )
                .clickable { onSelectionChange(BlockSelection(path, step.id)) }
                .pointerInput(step.id) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            overDelete = false
                            currentDragStart(positionInWindow + it)
                        },
                        onDragEnd = {
                            if (currentOverDelete) {
                                currentDragFinished(false)
                                currentDelete()
                            } else {
                                currentDragFinished(true)
                            }
                            overDelete = false
                        },
                        onDragCancel = {
                            overDelete = false
                            currentDragFinished(false)
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            overDelete = isOverDeleteTarget(change.position.x, size.width, deleteZoneWidthPx)
                            currentDrag(amount)
                        },
                    )
                }
                .padding(start = 12.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HorizontalDivider(Modifier.weight(1f))
            Text("Stage $stageNumber", style = MaterialTheme.typography.labelLarge)
            HorizontalDivider(Modifier.weight(1f))
            if (dragging) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .background(
                            if (overDelete) MaterialTheme.colorScheme.errorContainer else Color.Transparent,
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.Delete,
                        contentDescription = "Drop here to remove stage boundary",
                        tint = if (overDelete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (draft.stepsAt(path).drop(index + 1).any { it !is ReusableSection } && !dragging) {
            AddBlockMenu(
                canAddVariable = draft.variables.isNotEmpty(),
                canAddSection = clipboard?.canSaveRange == true,
                canRunSection = draft.steps.reusableSections().isNotEmpty(),
                canExitLoop = path.canExitLoop,
                canFinishSequence = path.sectionId != null,
                compact = true,
                subdued = true,
                canAddJump = true,
                modifier = Modifier.align(Alignment.BottomStart).offset(x = 2.dp, y = 24.dp).zIndex(3f),
                onAdd = onInsertAfter,
                onPaste = { clipboard?.onPaste?.invoke(path, index + 1) },
                onRecord = LocalRecordingEditorControls.current?.let { recording -> { recording.onRecord(path, index + 1) } },
            )
        }
    }
}

internal fun executionNumberAt(steps: List<WorkflowStep>, index: Int): Int = steps.take(index + 1).count { it !is StageBoundary && it !is ReusableSection }

internal fun isOverDeleteTarget(pointerX: Float, widthPx: Int, targetWidthPx: Float): Boolean = pointerX >= widthPx - targetWidthPx

@Composable
private fun ExecutionRail(accent: Color, terminal: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(11.dp).background(accent, CircleShape))
        Box(Modifier.width(2.dp).weight(1f).background(accent))
        if (!terminal) Box(Modifier.size(11.dp).background(accent, CircleShape))
    }
}

@Composable
private fun NestedStepLists(
    draft: WorkflowDraft,
    path: StepListPath,
    step: WorkflowStep,
    validation: DraftBuildResult,
    selection: BlockSelection?,
    showInlineInspector: Boolean,
    onSelectionChange: (BlockSelection) -> Unit,
    onDraftChange: (WorkflowDraft) -> Unit,
    onEditGeometry: (StepListPath, Int) -> Unit,
    onEditCondition: (StepListPath, Int) -> Unit,
    dragCoordinator: StepDragCoordinator,
) {
    when (step) {
        is ReusableSection -> BranchTray(
            draft = draft,
            path = path.child(step.id, NestedBranch.SECTION_BODY),
            heading = "Section actions",
            validation = validation,
            selection = selection,
            showInlineInspector = showInlineInspector,
            onSelectionChange = onSelectionChange,
            onDraftChange = onDraftChange,
            onEditGeometry = onEditGeometry,
            onEditCondition = onEditCondition,
            dragCoordinator = dragCoordinator,
        )

        is Repeat -> BranchTray(
            draft = draft,
            path = path.child(step.id, NestedBranch.REPEAT_BODY),
            heading = "Repeat body",
            validation = validation,
            selection = selection,
            showInlineInspector = showInlineInspector,
            onSelectionChange = onSelectionChange,
            onDraftChange = onDraftChange,
            onEditGeometry = onEditGeometry,
            onEditCondition = onEditCondition,
            dragCoordinator = dragCoordinator,
        )

        is WhileStep -> BranchTray(
            draft = draft,
            path = path.child(step.id, NestedBranch.WHILE_BODY),
            heading = "While body",
            validation = validation,
            selection = selection,
            showInlineInspector = showInlineInspector,
            onSelectionChange = onSelectionChange,
            onDraftChange = onDraftChange,
            onEditGeometry = onEditGeometry,
            onEditCondition = onEditCondition,
            dragCoordinator = dragCoordinator,
        )

        is IfElse -> {
            BranchTray(
                draft = draft,
                path = path.child(step.id, NestedBranch.IF_THEN),
                heading = "Then",
                validation = validation,
                selection = selection,
                showInlineInspector = showInlineInspector,
                onSelectionChange = onSelectionChange,
                onDraftChange = onDraftChange,
                onEditGeometry = onEditGeometry,
                onEditCondition = onEditCondition,
                dragCoordinator = dragCoordinator,
            )
            BranchTray(
                draft = draft,
                path = path.child(step.id, NestedBranch.IF_ELSE),
                heading = "Else",
                validation = validation,
                selection = selection,
                showInlineInspector = showInlineInspector,
                onSelectionChange = onSelectionChange,
                onDraftChange = onDraftChange,
                onEditGeometry = onEditGeometry,
                onEditCondition = onEditCondition,
                dragCoordinator = dragCoordinator,
            )
        }

        else -> Unit
    }
}

@Composable
private fun BranchTray(
    draft: WorkflowDraft,
    path: StepListPath,
    heading: String,
    validation: DraftBuildResult,
    selection: BlockSelection?,
    showInlineInspector: Boolean,
    onSelectionChange: (BlockSelection) -> Unit,
    onDraftChange: (WorkflowDraft) -> Unit,
    onEditGeometry: (StepListPath, Int) -> Unit,
    onEditCondition: (StepListPath, Int) -> Unit,
    dragCoordinator: StepDragCoordinator,
) {
    Box(
        modifier = Modifier.background(
            MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
            MaterialTheme.shapes.medium,
        ),
    ) {
        Box(modifier = Modifier.padding(10.dp)) {
            StepListEditor(
                draft = draft,
                path = path,
                heading = heading,
                validation = validation,
                selection = selection,
                showInlineInspector = showInlineInspector,
                onSelectionChange = onSelectionChange,
                onDraftChange = onDraftChange,
                onEditGeometry = onEditGeometry,
                onEditCondition = onEditCondition,
                dragCoordinator = dragCoordinator,
            )
        }
    }
}

private enum class BlockCategory(val label: String, val icon: ImageVector) {
    ACTION("Action", Icons.Outlined.TouchApp),
    TIMING("Timing", Icons.Outlined.Schedule),
    CONDITION("Condition", Icons.AutoMirrored.Outlined.HelpOutline),
    BRANCH("Branch", Icons.AutoMirrored.Outlined.CallSplit),
    LOOP("Loop", Icons.Outlined.Loop),
    JUMP("Go to", Icons.AutoMirrored.Outlined.Redo),
    APP("App", Icons.Outlined.Apps),
    VARIABLE("Variable", Icons.Outlined.Tune),
    STOP("Stop", Icons.Outlined.StopCircle),
}

private fun WorkflowStep.blockCategory(): BlockCategory = when (this) {
    is TapPoint, is TapRegion, is LongPress, is SwipePath -> BlockCategory.ACTION
    is Wait -> BlockCategory.TIMING
    is WaitUntil -> BlockCategory.CONDITION
    is IfElse -> BlockCategory.BRANCH
    is Repeat, is WhileStep -> BlockCategory.LOOP
    is ReusableSection, is RunSection -> BlockCategory.BRANCH
    is Jump -> BlockCategory.JUMP
    is com.veyarc.model.FindImage, is com.veyarc.model.CaptureImage -> BlockCategory.CONDITION
    is com.veyarc.model.SetVariable -> BlockCategory.VARIABLE
    is LaunchApp -> BlockCategory.APP
    is BreakLoop, is ContinueLoop, is ReturnSection, is Stop -> BlockCategory.STOP
    else -> BlockCategory.ACTION
}

// Keep the original block palette independent of navigation and selection accents.
private val DarkBlockColors = darkColorScheme(primary = Color(0xFFD5B9FF), secondary = Color(0xFFC1C8FF), error = Color(0xFFFFB4AB))
private val LightBlockColors = lightColorScheme(primary = Color(0xFF713AA7), secondary = Color(0xFF535C91), error = Color(0xFFBA1A1A))

@Composable
private fun BlockCategory.accent(): Color {
    val colors = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) DarkBlockColors else LightBlockColors
    return when (this) {
        BlockCategory.ACTION, BlockCategory.BRANCH, BlockCategory.JUMP -> colors.primary
        BlockCategory.TIMING, BlockCategory.LOOP -> colors.tertiary
        BlockCategory.CONDITION, BlockCategory.APP, BlockCategory.VARIABLE -> colors.secondary
        BlockCategory.STOP -> colors.error
    }
}

@Composable
private fun blockRangeColor(): Color = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFFF078A9) else Color(0xFFB6205F)

@Composable
private fun BlockCategory.containerColor(selected: Boolean): Color = accent().copy(alpha = if (selected) 0.28f else 0.14f)

private fun BlockCategory.shape(): Shape = when (this) {
    BlockCategory.CONDITION, BlockCategory.BRANCH -> CutCornerShape(topStart = 18.dp, bottomStart = 18.dp)
    BlockCategory.LOOP -> RoundedCornerShape(22.dp)
    BlockCategory.STOP -> RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
    else -> RoundedCornerShape(14.dp)
}

internal fun WorkflowDraft.modelPath(path: StepListPath, index: Int): String {
    var current = steps
    var prefix = "/steps"
    path.segments.forEach { segment ->
        val parentIndex = current.indexOfFirst { it.id == segment.parentId }
        if (parentIndex < 0) return "$prefix/$index"
        val parent = current[parentIndex]
        val childName = when (segment.branch) {
            NestedBranch.SECTION_BODY, NestedBranch.REPEAT_BODY, NestedBranch.WHILE_BODY -> "bodySteps"
            NestedBranch.IF_THEN -> "thenSteps"
            NestedBranch.IF_ELSE -> "elseSteps"
        }
        prefix = "$prefix/$parentIndex/$childName"
        current = parent.childrenForEditor(segment.branch)
    }
    return "$prefix/$index"
}

private fun WorkflowStep.childrenForEditor(branch: NestedBranch): List<WorkflowStep> = when (branch) {
    NestedBranch.SECTION_BODY -> (this as? ReusableSection)?.bodySteps.orEmpty()
    NestedBranch.REPEAT_BODY -> (this as? Repeat)?.bodySteps.orEmpty()
    NestedBranch.WHILE_BODY -> (this as? WhileStep)?.bodySteps.orEmpty()
    NestedBranch.IF_THEN -> (this as? IfElse)?.thenSteps.orEmpty()
    NestedBranch.IF_ELSE -> (this as? IfElse)?.elseSteps.orEmpty()
}

@Composable
private fun EditableStepSummary(
    draft: WorkflowDraft,
    path: StepListPath,
    index: Int,
    step: WorkflowStep,
    onDraftChange: (WorkflowDraft) -> Unit,
) {
    val appNames = if (step is IfElse || step is WaitUntil || step is WhileStep) rememberApplicationNames(draft.allowedPackagesText.packageNames()) else emptyMap()
    when (step) {
        is ReusableSection -> {
            ReusableSectionName(step.name, draft.steps.reusableSections().values.filterNot { it.id == step.id }.map { it.name }) { name ->
                onDraftChange(draft.updateStep(path, index) { step.copy(name = name) })
            }
            return
        }

        is RunSection -> {
            SectionCallPicker(draft.steps.reusableSections().values.filter { target -> target.id !in draft.updateStep(path, index) { step.copy(sectionId = target.id) }.steps.cyclicSections() }, step.sectionId) { sectionId ->
                onDraftChange(draft.updateStep(path, index) { step.copy(sectionId = sectionId) })
            }
            return
        }

        is TapPoint -> {
            Text(step.imagePosition?.let { "Tap ${it.name.value} at its center" } ?: step.summary(draft.assetNames, appNames), style = MaterialTheme.typography.bodyMedium)
            return
        }

        is LongPress -> {
            Text(step.imagePosition?.let { "Hold ${it.name.value} at its center for ${step.durationVariable?.value ?: step.durationMs.value} ms" } ?: step.summary(draft.assetNames, appNames), style = MaterialTheme.typography.bodyMedium)
            return
        }

        is com.veyarc.model.FindImage -> {
            RunValueNameFields(step.name, "Save result as") { name -> onDraftChange(draft.renameImageSearch(step.name, name, path.sectionId)) }
            return
        }

        is com.veyarc.model.CaptureImage -> {
            CaptureImageFields(step) { name -> onDraftChange(draft.renameCapturedImage(step.name, name, path.sectionId)) }
            return
        }

        is com.veyarc.model.SetVariable -> {
            SetVariableFields(step, draft.variables, remember(draft.steps, step.id) { draft.steps.imageSearchesByStep()[step.id].orEmpty().keys }) { updated -> onDraftChange(draft.updateStep(path, index) { updated }) }
            return
        }

        is Jump -> {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Continue from", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    JumpTargetPicker(draft.jumpTargetLists(path), step.targetStepId, step.id) { targetId ->
                        onDraftChange(draft.updateStep(path, index) { step.copy(targetStepId = targetId) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Repeat up to", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    InlineLongField(step.maxVisits.toLong(), 1, draft.runLimits.maxLoopIterations.toLong(), draft.lastSavedRevision) { value ->
                        onDraftChange(draft.updateStep(path, index) { step.copy(maxVisits = value.toInt()) })
                    }
                    Text("times", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            return
        }

        is LaunchApp -> {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Open", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LaunchApplicationPicker(step.packageName.value, draft.allowedPackagesText.packageNames()) { selected ->
                        onDraftChange(draft.updateStep(path, index) { step.copy(packageName = com.veyarc.model.PackageName(selected)) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Wait up to", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    InlineLongField(step.foregroundTimeoutMs.value, 1, resetKey = draft.lastSavedRevision) { value ->
                        onDraftChange(draft.updateStep(path, index) { step.copy(foregroundTimeoutMs = com.veyarc.model.DurationMillis(value)) })
                    }
                    Text("ms", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            return
        }

        is Wait -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Wait", style = MaterialTheme.typography.bodyMedium)
                NumberValueControl("Wait time", step.durationVariable, draft.variables, { variable -> onDraftChange(draft.updateStep(path, index) { step.copy(durationVariable = variable) }) }) {
                    InlineLongField(step.durationMs.value, 0, resetKey = draft.lastSavedRevision) { value -> onDraftChange(draft.updateStep(path, index) { step.copy(durationMs = com.veyarc.model.DurationMillis(value)) }) }
                }
                Text("ms", style = MaterialTheme.typography.bodyMedium)
            }
            return
        }

        is Repeat -> {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NumberValueControl("Repeat count", step.countVariable, draft.variables, { variable -> onDraftChange(draft.updateStep(path, index) { step.copy(countVariable = variable) }) }) {
                    InlineLongField(step.count.toLong(), 0, Int.MAX_VALUE.toLong(), draft.lastSavedRevision) { value -> onDraftChange(draft.updateStep(path, index) { step.copy(count = value.toInt()) }) }
                }
                Text("iterations, ${step.bodySteps.size} nested blocks", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }
            return
        }

        else -> Unit
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when (step) {
            is Wait -> Unit

            is WaitUntil -> {
                Text("Wait until ${step.condition.summary(draft.assetNames, appNames)} · timeout", style = MaterialTheme.typography.bodyMedium)
                InlineLongField(step.timeoutMs.value, 0, resetKey = draft.lastSavedRevision) { value ->
                    onDraftChange(draft.updateStep(path, index) { step.copy(timeoutMs = com.veyarc.model.DurationMillis(value)) })
                }
                Text("ms, poll every", style = MaterialTheme.typography.bodyMedium)
                InlineLongField(step.pollIntervalMs.value, 1, resetKey = draft.lastSavedRevision) { value ->
                    onDraftChange(draft.updateStep(path, index) { step.copy(pollIntervalMs = com.veyarc.model.DurationMillis(value)) })
                }
                Text("ms", style = MaterialTheme.typography.bodyMedium)
            }

            is Repeat -> Unit

            is WhileStep -> {
                Text("While ${step.condition.summary(draft.assetNames, appNames)} · up to", style = MaterialTheme.typography.bodyMedium)
                InlineLongField(step.maxIterations.toLong(), 1, Int.MAX_VALUE.toLong(), draft.lastSavedRevision) { value ->
                    onDraftChange(draft.updateStep(path, index) { step.copy(maxIterations = value.toInt()) })
                }
                Text("iterations, ${step.bodySteps.size} nested blocks", style = MaterialTheme.typography.bodyMedium)
            }

            is LaunchApp -> Unit

            is Jump -> Unit

            is com.veyarc.model.FindImage, is com.veyarc.model.CaptureImage, is com.veyarc.model.SetVariable -> Unit

            else -> Text(step.summary(draft.assetNames, appNames), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun JumpTargetPicker(
    targetLists: List<List<WorkflowStep>>,
    selectedId: String,
    excludedId: String,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val options = remember(targetLists, excludedId) {
        targetLists.flatMapIndexed { depth, steps ->
            var stageNumber = 0
            var blockNumber = 0
            steps.mapNotNull { step ->
                val label = if (step is StageBoundary) "Stage ${++stageNumber}" else "${++blockNumber}. ${step.displayName()}"
                if (step.id == excludedId) null else VeyarcChoice(step.id, label, group = depth)
            }
        }
    }
    val selected = options.firstOrNull { it.id == selectedId }
    Box(modifier) {
        Text(selected?.label ?: "Choose a destination", Modifier.clickable(indication = null, interactionSource = null) { expanded = true }.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (expanded) {
            VeyarcChoicePicker(
                title = "Go to",
                options = options,
                selectedId = selectedId,
                onDismiss = { expanded = false },
                onSelect = { choice ->
                    expanded = false
                    onSelect(choice.id)
                },
            )
        }
    }
}

@Composable
internal fun InlineLongField(
    value: Long,
    minimum: Long,
    maximum: Long = Long.MAX_VALUE,
    resetKey: Int?,
    label: String? = null,
    onValidityChange: (Boolean) -> Unit = {},
    onValueChange: (Long) -> Unit,
) {
    var text by rememberNumericEditorText(value.toString(), resetKey)
    Box(Modifier.widthIn(min = 16.dp, max = 96.dp)) {
        Text(
            text.ifEmpty { "0" },
            color = Color.Transparent,
            style = MaterialTheme.typography.bodyMedium,
        )
        BasicTextField(
            value = text,
            onValueChange = { candidate ->
                if ((if (minimum < 0) candidate.removePrefix("-") else candidate).all(Char::isDigit)) {
                    text = candidate
                    val parsed = candidate.toLongOrNull()?.takeIf { it in minimum..maximum }
                    onValidityChange(parsed != null)
                    parsed?.let(onValueChange)
                }
            },
            modifier = Modifier.matchParentSize().semantics { label?.let { contentDescription = it } },
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.primary,
            ),
            keyboardOptions = KeyboardOptions(keyboardType = if (minimum < 0) KeyboardType.Decimal else KeyboardType.Number),
            singleLine = true,
        )
    }
}

@Composable
private fun StepEditorFields(
    draft: WorkflowDraft,
    path: StepListPath,
    index: Int,
    step: WorkflowStep,
    onDraftChange: (WorkflowDraft) -> Unit,
    onEditGeometry: (StepListPath, Int) -> Unit,
    onEditCondition: (StepListPath, Int) -> Unit,
) {
    when (step) {
        is ReusableSection, is RunSection, is com.veyarc.model.FindImage, is com.veyarc.model.CaptureImage, is com.veyarc.model.SetVariable -> Unit

        is Wait,
        is StageBoundary,
        is Jump,
        is Repeat,
        is WhileStep,
        is IfElse,
        is TapPoint,
        is TapRegion,
        is LongPress,
        is SwipePath,
        is WaitUntil,
        is LaunchApp,
        is BreakLoop, is ContinueLoop, is ReturnSection, is Stop,
        -> Unit

        else -> {
            Text(
                "This block is available in the workflow contract but does not have a dedicated editor yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun LongEditorField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
    )
}

@Composable
private fun AddBlockMenu(
    onAdd: (WorkflowStepKind) -> Unit,
    onPaste: () -> Unit,
    compact: Boolean = false,
    subdued: Boolean = false,
    canAddJump: Boolean = true,
    canAddVariable: Boolean = true,
    canAddSection: Boolean = true,
    canRunSection: Boolean = false,
    canExitLoop: Boolean = false,
    canFinishSequence: Boolean = false,
    modifier: Modifier = Modifier,
    onRecord: (() -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val clipboard = LocalBlockClipboardActions.current
    Box(modifier) {
        if (compact) {
            IconButton(onClick = { expanded = true }, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Outlined.Add,
                    contentDescription = "Add block here",
                    modifier = Modifier.size(16.dp),
                    tint = if (subdued) {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
        } else {
            OutlinedButton(onClick = { expanded = true }) { Text("Add block") }
        }
        if (expanded) {
            VeyarcChoicePicker(
                title = "Add block",
                options = buildList {
                    if (onRecord != null) add(VeyarcChoice("record", "Record here", highlighted = true, groupTitle = "Quick actions", icon = Icons.Outlined.FiberManualRecord))
                    if (clipboard?.clipboardAvailable == true) add(VeyarcChoice("paste", "Paste blocks", highlighted = true, groupTitle = "Quick actions", icon = Icons.Outlined.ContentPaste))
                    if (canAddSection) add(VeyarcChoice(WorkflowStepKind.SECTION.name, "Save block range", highlighted = true, groupTitle = "Quick actions", icon = Icons.Outlined.BookmarkAdd))
                    WorkflowStepKind.entries.filter { it != WorkflowStepKind.SECTION && (it !in setOf(WorkflowStepKind.BREAK_LOOP, WorkflowStepKind.CONTINUE_LOOP) || canExitLoop) && (it != WorkflowStepKind.RETURN_SECTION || canFinishSequence) && (it != WorkflowStepKind.JUMP || canAddJump) && (it != WorkflowStepKind.SET_VARIABLE || canAddVariable) && (it != WorkflowStepKind.SECTION || canAddSection) && (it != WorkflowStepKind.RUN_SECTION || canRunSection) }.sortedBy { it.optionGroup() }.forEach { add(VeyarcChoice(it.name, it.displayName(), group = it.optionGroup(), groupTitle = it.optionGroupTitle(), icon = it.optionIcon(), iconTint = it.blockCategory().accent())) }
                },
                onDismiss = { expanded = false },
                onSelect = { choice ->
                    expanded = false
                    when (choice.id) {
                        "record" -> onRecord?.invoke()
                        "paste" -> onPaste()
                        else -> onAdd(WorkflowStepKind.entries.first { it.name == choice.id })
                    }
                },
            )
        }
    }
}

private fun String.firstPackageOrDefault(): String = split(',', ' ', '\n', '\t')
    .map(String::trim)
    .firstOrNull { it.isNotEmpty() }
    ?: "com.veyarc.app"

private fun String.packageNames(): List<String> = split(',', ' ', '\n', '\t')
    .map(String::trim)
    .filter(String::isNotEmpty)
    .distinct()

internal fun WorkflowStep.conditionOrNull(): Condition? = when (this) {
    is com.veyarc.model.FindImage -> condition
    is WaitUntil -> condition
    is IfElse -> condition
    is WhileStep -> condition
    else -> null
}

internal fun WorkflowStep.hasEditableGeometry(): Boolean = this is com.veyarc.model.CaptureImage || this is TapPoint || this is TapRegion || this is LongPress || this is SwipePath

private fun viewportFor(context: Context): com.veyarc.model.ViewportSpec {
    val metrics = context.resources.displayMetrics
    val orientation = if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        DisplayOrientation.LANDSCAPE
    } else {
        DisplayOrientation.PORTRAIT
    }
    return com.veyarc.model.ViewportSpec(
        recordedWidthPx = metrics.widthPixels.coerceAtLeast(1),
        recordedHeightPx = metrics.heightPixels.coerceAtLeast(1),
        recordedDensityDpi = metrics.densityDpi.coerceAtLeast(1),
        recordedOrientation = orientation,
    )
}

private fun Throwable.userMessage(): String = when (this) {
    is WorkflowStorageException -> message ?: "storage operation failed"
    else -> message ?: "unexpected error"
}

@Composable
private fun TemplateRenameDialog(
    session: WorkflowEditorSession,
    assetNames: Map<String, String>,
    loadPreview: suspend (AssetId, Int) -> TemplatePreviewData?,
    onRenameTemplate: (AssetId, String) -> Unit,
) {
    var renameTarget by session::renameTemplateTarget
    renameTarget?.let { assetId ->
        var name by session::renameTemplateName
        val preview by produceState(cachedTemplatePreview(assetId, PREVIEW_MAX_DIMENSION), assetId) {
            value = cachedTemplatePreview(assetId, PREVIEW_MAX_DIMENSION) ?: loadPreview(assetId, PREVIEW_MAX_DIMENSION)
        }
        val valid = name.trim().let { candidate ->
            candidate.isNotEmpty() && candidate.length <= 64 &&
                assetNames.none { (id, existing) -> id != assetId.value && existing.equals(candidate, ignoreCase = true) }
        }
        val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        val renameButton: @Composable () -> Unit = {
            TextButton(enabled = valid, onClick = {
                onRenameTemplate(assetId, name.trim())
                renameTarget = null
            }) { Text("Rename") }
        }
        val cancelButton: @Composable () -> Unit = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            modifier = if (landscape) Modifier.widthIn(min = 560.dp, max = 760.dp) else Modifier,
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = !landscape),
            title = { Text("Rename template") },
            text = {
                val nameField: @Composable () -> Unit = {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        modifier = Modifier.fillMaxWidth().testTag("rename-template-name"),
                        singleLine = true,
                        label = { Text("Template name") },
                        supportingText = if (valid) null else ({ Text("Use a unique name with 1 to 64 characters.") }),
                    )
                }
                val imagePreview: @Composable (Modifier) -> Unit = { modifier ->
                    Box(modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                        val image = preview
                        if (image != null) {
                            Image(image.image, "Image template preview", Modifier.fillMaxSize().testTag("rename-template-preview"), contentScale = ContentScale.Fit)
                        } else {
                            Icon(Icons.Outlined.Image, "Image template preview", Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (landscape) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                            imagePreview(Modifier.weight(1f).heightIn(min = 140.dp, max = 220.dp).height(LocalConfiguration.current.screenHeightDp.dp * 0.42f))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                nameField()
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    cancelButton()
                                    renameButton()
                                }
                            }
                        }
                    } else {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val previewHeight = minOf(maxWidth, LocalConfiguration.current.screenHeightDp.dp * 0.35f)
                            imagePreview(Modifier.fillMaxWidth().height(previewHeight))
                        }
                        nameField()
                    }
                }
            },
            confirmButton = { if (!landscape) renameButton() },
            dismissButton = { if (!landscape) cancelButton() },
        )
    }
}

private fun WorkflowStepKind.blockCategory(): BlockCategory = when (this) {
    WorkflowStepKind.TAP_POINT, WorkflowStepKind.TAP_REGION, WorkflowStepKind.LONG_PRESS, WorkflowStepKind.SWIPE_PATH -> BlockCategory.ACTION
    WorkflowStepKind.WAIT -> BlockCategory.TIMING
    WorkflowStepKind.WAIT_UNTIL, WorkflowStepKind.CAPTURE_IMAGE, WorkflowStepKind.FIND_IMAGE -> BlockCategory.CONDITION
    WorkflowStepKind.IF_ELSE, WorkflowStepKind.SECTION, WorkflowStepKind.RUN_SECTION -> BlockCategory.BRANCH
    WorkflowStepKind.REPEAT, WorkflowStepKind.WHILE -> BlockCategory.LOOP
    WorkflowStepKind.JUMP -> BlockCategory.JUMP
    WorkflowStepKind.LAUNCH_APP -> BlockCategory.APP
    WorkflowStepKind.SET_VARIABLE -> BlockCategory.VARIABLE
    WorkflowStepKind.BREAK_LOOP, WorkflowStepKind.CONTINUE_LOOP, WorkflowStepKind.RETURN_SECTION, WorkflowStepKind.STOP -> BlockCategory.STOP
    WorkflowStepKind.STAGE_BOUNDARY -> BlockCategory.TIMING
}

private fun WorkflowStepKind.optionIcon(): ImageVector? = when (this) {
    WorkflowStepKind.TAP_POINT, WorkflowStepKind.TAP_REGION, WorkflowStepKind.LONG_PRESS, WorkflowStepKind.SWIPE_PATH -> Icons.Outlined.TouchApp
    WorkflowStepKind.WAIT, WorkflowStepKind.WAIT_UNTIL -> Icons.Outlined.Schedule
    WorkflowStepKind.SECTION, WorkflowStepKind.RUN_SECTION, WorkflowStepKind.IF_ELSE -> Icons.AutoMirrored.Outlined.CallSplit
    WorkflowStepKind.REPEAT, WorkflowStepKind.WHILE -> Icons.Outlined.Loop
    WorkflowStepKind.LAUNCH_APP -> Icons.Outlined.Apps
    WorkflowStepKind.CAPTURE_IMAGE, WorkflowStepKind.FIND_IMAGE -> Icons.Outlined.Image
    WorkflowStepKind.SET_VARIABLE -> Icons.Outlined.DataObject
    WorkflowStepKind.JUMP -> Icons.AutoMirrored.Outlined.Redo
    WorkflowStepKind.BREAK_LOOP, WorkflowStepKind.RETURN_SECTION, WorkflowStepKind.STOP -> Icons.Outlined.StopCircle
    WorkflowStepKind.CONTINUE_LOOP -> Icons.AutoMirrored.Outlined.Redo
    WorkflowStepKind.STAGE_BOUNDARY -> null
}
