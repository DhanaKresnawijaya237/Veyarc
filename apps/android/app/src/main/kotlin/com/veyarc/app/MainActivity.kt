package com.veyarc.app

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import com.veyarc.app.ui.theme.VeyarcTheme
import com.veyarc.automation.android.AndroidDeviceSafety
import com.veyarc.automation.android.ReplayControllerWorkflow
import com.veyarc.automation.android.ReplayFloatingController
import com.veyarc.automation.android.ReplayWorkflowCatalog
import com.veyarc.data.storage.StoredRunRecord
import com.veyarc.data.storage.WorkflowRepository
import com.veyarc.data.storage.WorkflowRevisionDocument
import com.veyarc.data.storage.WorkflowSummary
import com.veyarc.feature.assistant.AssistantPreviewHost
import com.veyarc.feature.assistant.AssistantPreviewState
import com.veyarc.feature.editor.DraftIssue
import com.veyarc.feature.editor.WorkflowEditorScreen
import com.veyarc.feature.editor.WorkflowEditorSession
import com.veyarc.feature.editor.saveRevision
import com.veyarc.feature.recorder.CoordinateRecorderScreen
import com.veyarc.feature.recorder.CoordinateRecordingRuntime
import com.veyarc.feature.runner.WorkflowRunController
import com.veyarc.feature.runner.WorkflowRunScreen
import com.veyarc.model.bundle.WorkflowBundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable

class MainActivity : ComponentActivity() {
    private var resumeGeneration by mutableIntStateOf(0)
    private var selectedDestination by mutableStateOf(VeyarcDestination.HOME)
    private var fullScreenDestination by mutableStateOf<FullScreenDestination?>(null)
    private var workflowToRun by mutableStateOf<WorkflowBundle?>(null)
    private var workflowToEdit by mutableStateOf<WorkflowBundle?>(null)
    private var storedWorkflowToEdit by mutableStateOf<Pair<String, Int>?>(null)
    private var editorReturnToManager = false
    private var recordedJournalFileName by mutableStateOf<String?>(null)
    private var newWorkflowRequestId by mutableIntStateOf(0)
    private var newWorkflowFolderId by mutableStateOf<String?>(null)
    private var recordingFolderId by mutableStateOf<String?>(null)
    private var managerSelectionBar by mutableStateOf<ManagerSelectionBarState?>(null)
    private var preparingRecording by mutableStateOf(false)
    private val runSession: MainRunSession by lazy {
        ViewModelProvider(this)[MainRunSession::class.java]
    }
    private val workflowRepository: WorkflowRepository
        get() = runSession.repository
    private val recordingSession: MainRecordingSession by lazy {
        ViewModelProvider(this)[MainRecordingSession::class.java]
    }
    private val editorSession: MainEditorSession by lazy {
        ViewModelProvider(this)[MainEditorSession::class.java]
    }
    private val pageState: MainPageState by lazy {
        ViewModelProvider(this)[MainPageState::class.java]
    }
    private val catalogScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var settingsSectionRequest by mutableStateOf<String?>(null)
    private var runSettingsSection by mutableStateOf<String?>(null)
    private var runReadinessObserver: Closeable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selectedDestination =
            savedInstanceState
                ?.getString(SELECTED_DESTINATION_KEY)
                ?.let { saved -> VeyarcDestination.entries.firstOrNull { it.name == saved } }
                ?: VeyarcDestination.HOME
        fullScreenDestination =
            savedInstanceState
                ?.getString(FULL_SCREEN_DESTINATION_KEY)
                ?.let { saved -> FullScreenDestination.entries.firstOrNull { it.name == saved } }
        if (savedInstanceState?.getString(FULL_SCREEN_DESTINATION_KEY) == "ACCESSIBILITY") selectedDestination = VeyarcDestination.SETTINGS
        recordingFolderId = savedInstanceState?.getString(RECORDING_FOLDER_ID_KEY)
        editorReturnToManager = savedInstanceState?.getBoolean(EDITOR_RETURN_TO_MANAGER_KEY) ?: false
        runSettingsSection = savedInstanceState?.getString(RUN_SETTINGS_SECTION_KEY)?.takeIf { runSession.bundle != null }
        // Register the process-owned recording actions before the user leaves Veyarc. This lets
        // the fixed service-owned control center start a recording from a third-party app instead
        // of requiring the recorder screen to have been opened first.
        recordingSession.controller
        workflowToRun = runSession.bundle
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (fullScreenDestination == FullScreenDestination.RECORDER) {
                        recordingSession.controller.stop()
                        fullScreenDestination = null
                    } else if (runSettingsSection != null) {
                        returnToRunReview()
                    } else if (workflowToRun != null) {
                        leaveRunScreen()
                    } else if (selectedDestination != VeyarcDestination.HOME) {
                        managerSelectionBar = null
                        selectedDestination = VeyarcDestination.HOME
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            },
        )
        setContent {
            val recoveryState by runSession.recoveryState.collectAsState()
            val preferencesFlow = androidx.compose.runtime.remember {
                AppPreferences.observe(this@MainActivity)
            }
            // Wait for saved appearance preferences before allocating the particle field.
            val uiPreferences by preferencesFlow.collectAsState(initial = AppUiPreferences(particlesEnabled = false))
            var appearancePreview by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<com.veyarc.app.ui.theme.ThemeSettings?>(null) }
            androidx.compose.runtime.LaunchedEffect(uiPreferences.appearance) {
                if (appearancePreview == uiPreferences.appearance) appearancePreview = null
            }
            val appearance = appearancePreview ?: uiPreferences.appearance
            val systemDark = isSystemInDarkTheme()
            VeyarcTheme(
                particlesEnabled = uiPreferences.particlesEnabled,
                appearance = appearance,
                darkTheme = when (uiPreferences.theme) {
                    ThemePreference.SYSTEM -> systemDark
                    ThemePreference.LIGHT -> false
                    ThemePreference.DARK -> true
                },
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    com.veyarc.ui.VeyarcParticles(
                        interactive = false,
                        modifier = Modifier.fillMaxSize(),
                        enabled = !(selectedDestination == VeyarcDestination.EDITOR && editorSession.assistant.isOpen && fullScreenDestination == null && workflowToRun == null),
                    ) {
                        BackHandler(enabled = runSettingsSection != null, onBack = ::returnToRunReview)
                        val bundle = workflowToRun.takeIf { runSettingsSection == null }
                        when (fullScreenDestination) {
                            FullScreenDestination.RECORDER -> CoordinateRecorderScreen(
                                controller = recordingSession.controller,
                                onBack = {
                                    recordingFolderId = null
                                    fullScreenDestination = null
                                },
                                onEditWorkflow = { bundle, journalFileName ->
                                    if (recordingSession.controller.sourceDraft === editorSession.state.draft) editorSession.state.open(bundle, journalFileName)
                                    editorReturnToManager = false
                                    workflowToEdit = bundle
                                    storedWorkflowToEdit = null
                                    recordedJournalFileName = journalFileName
                                    recordingFolderId = null
                                    selectedDestination = VeyarcDestination.EDITOR
                                    fullScreenDestination = null
                                },
                                onEditDraft = { draft ->
                                    if (recordingSession.controller.sourceDraft === editorSession.state.draft || !editorSession.state.isDirty) {
                                        editorSession.state.openRecordingDraft(draft)
                                    } else {
                                        editorSession.pendingRecordingDraft = draft
                                    }
                                    workflowToEdit = null
                                    storedWorkflowToEdit = null
                                    recordingFolderId = null
                                    selectedDestination = VeyarcDestination.EDITOR
                                    fullScreenDestination = null
                                },
                                destinationFolderId = recordingFolderId,
                            )

                            null ->
                                if (bundle != null) {
                                    val controller = requireNotNull(runSession.controller) {
                                        "A workflow run screen requires an active run controller"
                                    }
                                    key(controller) {
                                        WorkflowRunScreen(
                                            bundle = bundle,
                                            controller = controller,
                                            canStart = recoveryState == RunRecoveryState.READY,
                                            startBlockMessage = recoveryState.message,
                                            autoStartRequested = runSession.autoStartRequested,
                                            onAutoStartConsumed = runSession::consumeAutoStart,
                                            onStart = ::startRunAndRemember,
                                            onBack = ::leaveRunScreen,
                                            onOpenConnectionSettings = { openRunSettings("connections") },
                                            onOpenLatchSettings = { openRunSettings("latch") },
                                            onOpenEditor = { stepId, issue ->
                                                leaveRunScreen()
                                                editRunDocument(bundle.document.id, bundle.document.revision, stepId, issue)
                                            },
                                        )
                                    }
                                } else {
                                    VeyarcAppShell(
                                        selectedDestination = if (runSettingsSection == null) selectedDestination else VeyarcDestination.SETTINGS,
                                        onDestinationSelected = {
                                            if (runSettingsSection == null || it != VeyarcDestination.SETTINGS) {
                                                if (runSettingsSection != null) leaveRunScreen()
                                                managerSelectionBar = null
                                                selectedDestination = it
                                            }
                                        },
                                        selectionBar = managerSelectionBar,
                                        showNavigation = runSettingsSection != null || !(selectedDestination == VeyarcDestination.EDITOR && editorSession.assistant.isOpen),
                                    ) { destination ->
                                        when (destination) {
                                            VeyarcDestination.HOME -> HomeDashboardScreen(
                                                pageState = pageState.home,
                                                usageRepository = (application as VeyarcApplication).assistantUsage,
                                                repository = workflowRepository,
                                                refreshGeneration = resumeGeneration,
                                                onRecord = {
                                                    recordingSession.controller.dismissReview()
                                                    recordingFolderId = null
                                                    fullScreenDestination = FullScreenDestination.RECORDER
                                                },
                                                onPlayWorkflow = ::playWorkflow,
                                                onOpenGuide = ::openGuideSettings,
                                                onOpenLatchSettings = { openSettingsSection("latch") },
                                            )

                                            VeyarcDestination.WORKFLOWS -> WorkflowManagerScreen(
                                                pageState = pageState.workflows,
                                                repository = workflowRepository,
                                                refreshGeneration = resumeGeneration,
                                                onEditWorkflow = ::editWorkflow,
                                                onPlayWorkflow = ::playWorkflow,
                                                onSelectionBarChange = { if (selectedDestination == VeyarcDestination.WORKFLOWS) managerSelectionBar = it },
                                                onWorkflowDeleted = ::workflowDeleted,
                                            )

                                            VeyarcDestination.EDITOR -> AssistantPreviewHost(
                                                enabled = true,
                                                state = editorSession.assistant,
                                                context = editorSession.state.assistantContext(),
                                                onOpenSettings = { openSettingsSection("assistant") },
                                            ) { onAskAi ->
                                                WorkflowEditorScreen(
                                                    repository = workflowRepository,
                                                    session = editorSession.state,
                                                    recordingControls = com.veyarc.feature.editor.RecordingEditorControls(onRecord = ::recordIntoWorkflow, preparing = preparingRecording, onStart = ::startRecordingFromEditor, onPlay = ::playConfiguredWorkflow),
                                                    onAskAi = onAskAi?.let { { editorSession.assistant.open(editorSession.state.assistantContext()) } },
                                                    onRunWorkflow = ::openStoredRunScreen,
                                                    onRunSequence = { revision, id -> openStoredRunScreen(revision, sectionId = id) },
                                                    onOpenWorkflowManager = {
                                                        selectedDestination = VeyarcDestination.WORKFLOWS
                                                    },
                                                    onOpenGuide = ::openGuideSettings,
                                                    onWorkflowClosed = {
                                                        workflowToEdit = null
                                                        storedWorkflowToEdit = null
                                                        recordedJournalFileName = null
                                                        if (editorReturnToManager) selectedDestination = VeyarcDestination.WORKFLOWS
                                                        editorReturnToManager = false
                                                    },
                                                    initialBundle = workflowToEdit,
                                                    initialRecordingDraft = editorSession.pendingRecordingDraft,
                                                    initialStoredWorkflowId = storedWorkflowToEdit?.first,
                                                    initialStoredRevision = storedWorkflowToEdit?.second,
                                                    initialRecordingJournalFileName = recordedJournalFileName,
                                                    onInitialBundleConsumed = {
                                                        editorSession.pendingRecordingDraft = null
                                                        workflowToEdit = null
                                                        storedWorkflowToEdit = null
                                                        recordedJournalFileName = null
                                                    },
                                                    newWorkflowRequestId = newWorkflowRequestId,
                                                    newWorkflowFolderId = newWorkflowFolderId,
                                                    onNewWorkflowRequestConsumed = {
                                                        newWorkflowRequestId = 0
                                                        newWorkflowFolderId = null
                                                    },
                                                )
                                            }

                                            VeyarcDestination.RUNS -> RunManagerScreen(
                                                pageState = pageState.runs,
                                                repository = workflowRepository,
                                                refreshGeneration = resumeGeneration,
                                                onOpenWorkflowRevision = ::editRunWorkflowRevision,
                                                onOpenBlock = { record, stepId -> editRunDocument(record.workflowId, record.revision, stepId) },
                                                onSelectionBarChange = { if (selectedDestination == VeyarcDestination.RUNS) managerSelectionBar = it },
                                            )

                                            VeyarcDestination.SETTINGS -> SettingsScreen(
                                                storageState = pageState.settings,
                                                requestedSection = runSettingsSection ?: settingsSectionRequest,
                                                onSectionRequestConsumed = { settingsSectionRequest = null },
                                                assistant = editorSession.assistant,
                                                onOpenHome = {
                                                    if (runSettingsSection != null) leaveRunScreen()
                                                    selectedDestination = VeyarcDestination.HOME
                                                },
                                                repository = workflowRepository,
                                                refreshGeneration = resumeGeneration,
                                                themePreference = uiPreferences.theme,
                                                appearance = appearance,
                                                onAppearancePreview = { appearancePreview = it },
                                                onAppearanceSave = { value ->
                                                    appearancePreview = value
                                                    catalogScope.launch { AppPreferences.setAppearance(this@MainActivity, value) }
                                                },
                                                particlesEnabled = uiPreferences.particlesEnabled,
                                                onParticlesEnabledChange = { enabled ->
                                                    catalogScope.launch { AppPreferences.setParticlesEnabled(this@MainActivity, enabled) }
                                                },
                                                onThemePreferenceChange = { preference ->
                                                    catalogScope.launch {
                                                        AppPreferences.setTheme(this@MainActivity, preference)
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                        }
                    }
                }
            }
        }
        if (shouldHandleControllerRequest(intent?.action)) {
            handleControllerIntent(intent)
        }
    }

    override fun onStart() {
        super.onStart()
        runReadinessObserver = AndroidDeviceSafety.observeWindowChanges { runSession.controller?.refreshReview() }
    }

    override fun onStop() {
        runReadinessObserver?.close()
        runReadinessObserver = null
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        resumeGeneration += 1
        runSession.controller?.refreshReview()
        refreshReplayWorkflowCatalog()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // onResume can run before Android has dismissed its screen-capture dialog.
        if (hasFocus) runSession.controller?.refreshReview()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleControllerIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(SELECTED_DESTINATION_KEY, selectedDestination.name)
        fullScreenDestination?.let { outState.putString(FULL_SCREEN_DESTINATION_KEY, it.name) }
        recordingFolderId?.let { outState.putString(RECORDING_FOLDER_ID_KEY, it) }
        outState.putBoolean(EDITOR_RETURN_TO_MANAGER_KEY, editorReturnToManager)
        runSettingsSection?.let { outState.putString(RUN_SETTINGS_SECTION_KEY, it) }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        catalogScope.cancel()
        super.onDestroy()
    }

    private fun openRunScreen(bundle: WorkflowBundle, autoStart: Boolean = false) {
        runSession.open(bundle, autoStart)
        workflowToRun = bundle
    }

    private fun openGuideSettings() {
        openSettingsSection("guide")
    }

    private fun openSettingsSection(section: String) {
        settingsSectionRequest = section
        selectedDestination = VeyarcDestination.SETTINGS
    }

    private fun openStoredRunScreen(revision: WorkflowRevisionDocument, autoStart: Boolean = false, sectionId: String? = null) {
        val metadataOnlyBundle = WorkflowBundle(revision.document, emptyList(), revision.producerVersion)
        runSession.openStored(metadataOnlyBundle, sectionId, autoStart)
        workflowToRun = metadataOnlyBundle
    }

    private fun startRecordingFromEditor() {
        if (!ReplayFloatingController.isEnabled(this)) {
            android.widget.Toast.makeText(this, "Turn on the edge latch to record.", android.widget.Toast.LENGTH_SHORT).show()
            openSettingsSection("latch")
            return
        }
        recordingSession.controller.dismissReview()
        recordingFolderId = null
        fullScreenDestination = FullScreenDestination.RECORDER
    }

    private fun playConfiguredWorkflow() {
        val target = ReplayWorkflowCatalog.selected(ReplayFloatingController.playTarget(this))
        if (target == null) {
            startActivity(Intent(this, WorkflowPlayPickerActivity::class.java))
        } else {
            handleControllerIntent(
                Intent(ReplayFloatingController.ACTION_OPEN_WORKFLOW)
                    .putExtra(ReplayFloatingController.EXTRA_WORKFLOW_ID, target.workflowId)
                    .putExtra(ReplayFloatingController.EXTRA_WORKFLOW_REVISION, target.revision)
                    .putExtra(ReplayFloatingController.EXTRA_AUTO_START, true),
            )
        }
    }

    private fun playWorkflow(workflow: WorkflowSummary) {
        catalogScope.launch {
            val revision = runCatching {
                withContext(Dispatchers.IO) {
                    workflowRepository.loadRevisionDocument(workflow.workflowId, workflow.latestRevision)
                }
            }.getOrNull() ?: return@launch
            openStoredRunScreen(revision, autoStart = true)
        }
    }

    private fun workflowDeleted(workflowId: String) {
        if (workflowToEdit?.document?.id == workflowId) workflowToEdit = null
        if (storedWorkflowToEdit?.first == workflowId) storedWorkflowToEdit = null
        if (editorSession.assistant.context.workflowId == workflowId) {
            editorSession.assistant.stop()
            editorSession.assistant.close()
        }
        if (editorSession.state.draft?.workflowId != workflowId) return
        editorSession.state.close()
        recordedJournalFileName = null
        editorReturnToManager = false
    }

    private fun editWorkflow(workflow: WorkflowSummary) {
        editorReturnToManager = true
        workflowToEdit = null
        storedWorkflowToEdit = workflow.workflowId to workflow.latestRevision
        recordedJournalFileName = null
        selectedDestination = VeyarcDestination.EDITOR
    }

    private fun editRunWorkflowRevision(run: StoredRunRecord) = editRunDocument(run.workflowId, run.revision)

    private fun editRunDocument(workflowId: String, revision: Int, stepId: String? = null, issue: DraftIssue? = null) {
        editorSession.state.requestNavigation(workflowId, revision, stepId, issue)
        editorReturnToManager = false
        workflowToEdit = null
        storedWorkflowToEdit = workflowId to revision
        recordedJournalFileName = null
        selectedDestination = VeyarcDestination.EDITOR
    }

    private fun startRunAndRemember() {
        val document = workflowToRun?.document ?: return
        if (runSession.controller?.entrySectionId == null) {
            ReplayWorkflowCatalog.markPlayed(
                applicationContext,
                ReplayControllerWorkflow(document.id, document.revision, document.name),
            )
        }
        runSession.startRun()
    }

    private fun leaveRunScreen() {
        runSession.leave()
        workflowToRun = null
        runSettingsSection = null
    }

    private fun openRunSettings(section: String) {
        runSettingsSection = section
        managerSelectionBar = null
    }

    private fun returnToRunReview() {
        runSession.controller?.refreshReview()
        runSettingsSection = null
    }

    private fun refreshReplayWorkflowCatalog() {
        catalogScope.launch {
            val catalog = runCatching {
                withContext(Dispatchers.IO) {
                    val summaries = workflowRepository.listWorkflowSummaries()
                    val workflows = summaries.map { summary ->
                        ReplayControllerWorkflow(
                            workflowId = summary.workflowId,
                            revision = summary.latestRevision,
                            name = summary.name,
                            updatedAtMs = summary.updatedAtMs,
                            isFavorite = summary.isFavorite,
                        )
                    }
                    val names = summaries.associateBy(WorkflowSummary::workflowId)
                    val lastPlayed = workflowRepository.listRunSummaries(limit = 1).firstOrNull()?.let { run ->
                        ReplayControllerWorkflow(
                            workflowId = run.workflowId,
                            revision = run.revision,
                            name = names[run.workflowId]?.name ?: run.name ?: "Workflow",
                        )
                    }
                    workflows to lastPlayed
                }
            }.getOrElse { emptyList<ReplayControllerWorkflow>() to null }
            ReplayWorkflowCatalog.replace(applicationContext, catalog.first, catalog.second)
        }
    }

    private fun handleControllerIntent(intent: Intent?) {
        if (intent?.action == AssistantReplyService.OPEN_CHAT) {
            intent.action = null
            if (fullScreenDestination == null && workflowToRun == null) {
                selectedDestination = VeyarcDestination.EDITOR
                editorSession.assistant.open(editorSession.assistant.context)
            }
            return
        }
        if (intent?.action == com.veyarc.feature.recorder.CoordinateRecordingController.ACTION_OPEN_RECORDING) {
            intent.action = null
            if (recordingSession.controller.isSessionActive() || recordingSession.controller.builder.value.confirmRestart) fullScreenDestination = FullScreenDestination.RECORDER
            return
        }
        if (intent?.action != ReplayFloatingController.ACTION_OPEN_WORKFLOW) return
        intent.action = null
        val workflowId = intent.getStringExtra(ReplayFloatingController.EXTRA_WORKFLOW_ID)
            ?.takeIf { it.isNotBlank() }
        val revision = intent.getIntExtra(ReplayFloatingController.EXTRA_WORKFLOW_REVISION, -1)
        val autoStart = intent.getBooleanExtra(ReplayFloatingController.EXTRA_AUTO_START, false)
        if (workflowId == null || revision <= 0) {
            // The library action is intentionally separate from Replay-latest. CLEAR_TOP/
            // SINGLE_TOP can deliver it to an existing run screen, so explicitly return to the
            // editor when the user asks for the library.
            if (fullScreenDestination == FullScreenDestination.RECORDER) {
                recordingSession.controller.stop()
            }
            fullScreenDestination = null
            leaveRunScreen()
            selectedDestination = VeyarcDestination.WORKFLOWS
            return
        }
        catalogScope.launch {
            val revisionDocument = runCatching {
                withContext(Dispatchers.IO) {
                    workflowRepository.loadRevisionDocument(workflowId, revision)
                }
            }.getOrNull() ?: return@launch
            openStoredRunScreen(revisionDocument, autoStart = autoStart)
        }
    }

    private fun recordIntoWorkflow(path: com.veyarc.feature.editor.StepListPath, index: Int) {
        if (preparingRecording) return
        if (recordingSession.controller.isSessionActive()) {
            android.widget.Toast.makeText(this, "Finish the current recording first.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val draft = editorSession.state.draft ?: return
        preparingRecording = true
        catalogScope.launch {
            try {
                val assets = withContext(Dispatchers.IO) {
                    draft.assetDescriptors.map { descriptor ->
                        draft.assets.firstOrNull { it.assetId == descriptor.assetId }
                            ?: workflowRepository.loadRevisionAsset(draft.workflowId, requireNotNull(draft.lastSavedRevision), descriptor.assetId)
                    }
                }
                if (editorSession.state.draft !== draft) return@launch
                if (recordingSession.controller.startInWorkflow(draft, com.veyarc.feature.editor.RecordingInsertion(path, index), assets)) {
                    fullScreenDestination = FullScreenDestination.RECORDER
                }
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                android.widget.Toast.makeText(this@MainActivity, failure.message ?: "Could not start recording here.", android.widget.Toast.LENGTH_LONG).show()
            } finally {
                preparingRecording = false
            }
        }
    }

    private companion object {
        const val SELECTED_DESTINATION_KEY = "selected_destination"
        const val FULL_SCREEN_DESTINATION_KEY = "full_screen_destination"
        const val RECORDING_FOLDER_ID_KEY = "recording_folder_id"
        const val EDITOR_RETURN_TO_MANAGER_KEY = "editor_return_to_manager"
        const val RUN_SETTINGS_SECTION_KEY = "run_settings_section"
    }
}

internal fun shouldHandleControllerRequest(action: String?): Boolean = action == ReplayFloatingController.ACTION_OPEN_WORKFLOW

private enum class FullScreenDestination {
    RECORDER,
}

enum class RunRecoveryState(val message: String?) {
    RECOVERING("Recovering unfinished runs before a new run can start…"),
    READY(null),
    FAILED("Previous-run recovery failed. Restart Veyarc before starting a new run."),
}

class MainRunSession(application: Application) : AndroidViewModel(application) {
    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _recoveryState = MutableStateFlow(RunRecoveryState.RECOVERING)

    val repository = WorkflowRepository(application)
    val recoveryState: StateFlow<RunRecoveryState> = _recoveryState.asStateFlow()
    var bundle: WorkflowBundle? = null
        private set
    var controller by mutableStateOf<WorkflowRunController?>(null)
        private set
    var autoStartRequested by mutableStateOf(false)
        private set

    init {
        sessionScope.launch {
            val recovered = try {
                repository.recoverInterruptedRuns()
                _recoveryState.value = RunRecoveryState.READY
                true
            } catch (_: Exception) {
                Log.e(TAG, "Could not recover unfinished workflow runs")
                _recoveryState.value = RunRecoveryState.FAILED
                false
            }
            if (recovered) {
                runCatching { repository.reconcileStorage() }
                    .onFailure { Log.w(TAG, "Workflow asset maintenance did not complete", it) }
            }
        }
    }

    fun open(bundle: WorkflowBundle, autoStart: Boolean = false) {
        controller?.close("a different workflow was opened")
        controller = WorkflowRunController(getApplication(), repository, bundle.document, bundle.assets)
        this.bundle = bundle
        autoStartRequested = autoStart
    }

    fun openStored(bundle: WorkflowBundle, sectionId: String? = null, autoStart: Boolean = false) {
        controller?.close("a different workflow was opened")
        controller = WorkflowRunController(getApplication(), repository, bundle.document, entrySectionId = sectionId)
        this.bundle = bundle
        autoStartRequested = autoStart
    }

    fun consumeAutoStart() {
        autoStartRequested = false
    }

    fun leave() {
        autoStartRequested = false
        controller?.close("you left the run screen")
        controller = null
        bundle = null
    }

    fun startRun() {
        if (_recoveryState.value == RunRecoveryState.READY) {
            controller?.start()
        }
    }

    override fun onCleared() {
        controller?.close("the activity was finished")
        sessionScope.cancel()
        repository.close()
        super.onCleared()
    }

    private companion object {
        const val TAG = "Veyarc.RunSession"
    }
}

class MainRecordingSession(application: Application) : AndroidViewModel(application) {
    // The controller is process-owned so destroying/recreating MainActivity does not stop a
    // recording that is intentionally running in another app.
    val controller = CoordinateRecordingRuntime.controller(application)

    override fun onCleared() {
        CoordinateRecordingRuntime.close()
        super.onCleared()
    }
}

class MainEditorSession(application: Application) : AndroidViewModel(application) {
    private val owner = (application as VeyarcApplication).editor
    val state = owner.state
    val assistant = owner.assistant
    var pendingRecordingDraft by mutableStateOf<com.veyarc.feature.editor.WorkflowDraft?>(null)
}

/** Keeps the active chat and its draft binding alive independently of activity/navigation lifetime. */
internal class EditorSessionOwner(application: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val state = WorkflowEditorSession()
    private val chatRepository = com.veyarc.data.storage.ChatRepository(application)
    private val workflowRepository = WorkflowRepository(application)
    private val assistantDraft = AssistantDraftBridge(state) { expected, candidate ->
        val stored = state.saveRevision(workflowRepository, expected, candidate)
        runCatching {
            ReplayWorkflowCatalog.addOrReplace(
                application,
                ReplayControllerWorkflow(
                    workflowId = stored.revision.document.id,
                    revision = stored.revision.document.revision,
                    name = stored.revision.document.name,
                ),
            )
        }
        stored.revision.document.revision
    }
    private val assistantConnections = com.veyarc.data.storage.AssistantConnectionStore(application)
    private val assistantAttachments = com.veyarc.feature.assistant.AssistantAttachmentImporter(application)
    val assistant = AssistantPreviewState(
        chatRepository,
        scope,
        usageRepository = (application as VeyarcApplication).assistantUsage,
        compileCandidate = ::assistantCompilationIssues,
        applyCandidate = assistantDraft::apply,
        contextSource = assistantDraft::capture,
        imageCheck = { binding, base, call, sources -> assistantDraft.testImage(binding, base, call, sources, workflowRepository, assistantAttachments) },
        attachments = assistantAttachments,
        applyImageCandidate = { binding, base, candidate, additions, sources -> assistantDraft.applyImages(binding, base, candidate, additions, sources, assistantAttachments.store) },
        providerCall = { request ->
            val key = withContext(Dispatchers.IO) {
                runCatching { com.veyarc.data.storage.AssistantKeyStore(application, request.connection.id).readForRequest() }.getOrNull()
                    ?: throw com.veyarc.feature.assistant.DeepSeekException(com.veyarc.feature.assistant.DeepSeekFailure.KEY_REQUIRED)
            }
            com.veyarc.feature.assistant.AssistantClient(request.connection, request.modelId).await(request, key)
        },
        onRequestStarted = { token -> AssistantReplyService.start(application, token) },
        onConnectionsChanged = { value -> withContext(Dispatchers.IO) { assistantConnections.save(value) } },
        modelDiscovery = { profile ->
            val key = withContext(Dispatchers.IO) {
                runCatching { com.veyarc.data.storage.AssistantKeyStore(application, profile.id).readForRequest() }.getOrNull()
                    ?: throw com.veyarc.feature.assistant.DeepSeekException(com.veyarc.feature.assistant.DeepSeekFailure.KEY_REQUIRED)
            }
            val models = com.veyarc.feature.assistant.AssistantClient(profile).discoverModels(key)
            withContext(Dispatchers.IO) { com.veyarc.data.storage.AssistantProviderCatalog.saveModels(application, profile, models) }
            models
        },
    )

    init {
        scope.launch {
            val preferences = AppPreferences.observe(application).first()
            try {
                val connections = withContext(Dispatchers.IO) {
                    com.veyarc.data.storage.AssistantProviderCatalog.loadCached(application)
                    assistantConnections.loadOrMigrate(preferences.assistantModel.apiId, preferences.assistantEffort.name)
                }
                assistant.restoreConnections(connections)
                scope.launch(Dispatchers.IO) { com.veyarc.feature.assistant.AssistantCatalogUpdater.refresh(application) }
            } catch (_: Exception) {
                assistant.connectionStorageFailed()
            }
        }
    }
}
