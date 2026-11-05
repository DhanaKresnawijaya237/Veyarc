@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.veyarc.app

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.SettingsBrightness
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.veyarc.automation.android.AccessibilityGestureDispatcher
import com.veyarc.automation.android.EdgeLatchPlayTarget
import com.veyarc.automation.android.ReplayFloatingController
import com.veyarc.automation.android.ShizukuTouchProbe
import com.veyarc.data.storage.StoredRunRecord
import com.veyarc.data.storage.StoredRunStatus
import com.veyarc.data.storage.WorkflowRepository
import com.veyarc.data.storage.WorkflowSummary
import com.veyarc.feature.assistant.AssistantPanel
import com.veyarc.feature.assistant.SettingsChoiceTile
import com.veyarc.model.bundle.BundleLimits
import com.veyarc.model.bundle.VeyarcBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    assistant: com.veyarc.feature.assistant.AssistantPreviewState? = null,
    repository: WorkflowRepository,
    refreshGeneration: Int,
    themePreference: ThemePreference,
    onThemePreferenceChange: (ThemePreference) -> Unit,
    modifier: Modifier = Modifier,
    storageState: SettingsStorageState = remember { SettingsStorageState() },
    requestedSection: String? = null,
    onSectionRequestConsumed: () -> Unit = {},
    onOpenHome: () -> Unit = {},
    particlesEnabled: Boolean = true,
    onParticlesEnabledChange: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val assistantKeys = remember(context) { com.veyarc.data.storage.AssistantKeyStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val shizukuProbe = remember(context) { ShizukuTouchProbe(context) }
    var shizuku by remember { mutableStateOf(shizukuProbe.snapshot()) }
    var accessibilityEnabled by remember { mutableStateOf(false) }
    var accessibilityConnected by remember { mutableStateOf(false) }
    var notificationsEnabled by remember { mutableStateOf(true) }
    var latchEnabled by remember { mutableStateOf(ReplayFloatingController.isEnabled(context)) }
    var latchPlayTarget by remember { mutableStateOf(ReplayFloatingController.playTarget(context)) }
    var workflows by storageState.workflows
    var runCount by storageState.runCount
    var workflowFolderCount by storageState.workflowFolderCount
    var runFolderCount by storageState.runFolderCount
    var storageOperation by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var chooseExportWorkflow by remember { mutableStateOf(false) }
    var pendingExportWorkflow by remember { mutableStateOf<WorkflowSummary?>(null) }
    var chooseExportRun by remember { mutableStateOf(false) }
    var exportRuns by remember { mutableStateOf<List<StoredRunRecord>>(emptyList()) }
    var loadingExportRuns by remember { mutableStateOf(false) }
    var moreExportRuns by remember { mutableStateOf(true) }
    var exportRunRequest by remember { mutableIntStateOf(0) }
    var exportRunOffset by remember { mutableIntStateOf(0) }
    var pendingExportRun by remember { mutableStateOf<StoredRunRecord?>(null) }
    var expandedSection by rememberSaveable { mutableStateOf<String?>(null) }
    val sectionStates = rememberSaveableStateHolder()
    fun openSection(section: String) {
        if (SettingsSection.entries.any { it.id == section }) expandedSection = section
    }
    LaunchedEffect(requestedSection) {
        if (requestedSection != null) {
            openSection(requestedSection)
            onSectionRequestConsumed()
        }
    }
    var confirmShizukuDownload by remember { mutableStateOf(false) }
    var chooseShizukuSource by remember { mutableStateOf(false) }
    var openGuide by rememberSaveable { mutableStateOf<GuideCategory?>(null) }

    fun loadExportRuns(reset: Boolean) {
        val request = ++exportRunRequest
        val offset = if (reset) 0 else exportRunOffset
        if (reset) exportRuns = emptyList()
        loadingExportRuns = true
        scope.launch {
            try {
                val page = withContext(Dispatchers.IO) { repository.listRunSummaries(100, offset) }
                if (request == exportRunRequest) {
                    exportRuns = if (reset) page else (exportRuns + page).distinctBy(StoredRunRecord::runId)
                    exportRunOffset = offset + page.size
                    moreExportRuns = page.size == 100
                }
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                if (request == exportRunRequest) {
                    message = "Run history could not be loaded."
                    chooseExportRun = false
                }
            } finally {
                if (request == exportRunRequest) loadingExportRuns = false
            }
        }
    }

    fun refreshCapabilities() {
        accessibilityEnabled = AccessibilityGestureDispatcher.isEnabled(context)
        accessibilityConnected = AccessibilityGestureDispatcher.isConnected
        notificationsEnabled =
            context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true &&
            (
                Build.VERSION.SDK_INT < 33 ||
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                )
        latchEnabled = ReplayFloatingController.isEnabled(context)
        shizukuProbe.refresh()
    }

    fun refreshStorage() {
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val storedWorkflows = repository.listWorkflowSummaries()
                    StorageSnapshot(
                        workflows = storedWorkflows,
                        runCount = repository.countRuns(),
                        workflowFolderCount = repository.listWorkflowFolders().size,
                        runFolderCount = repository.listRunFolders().size,
                    )
                }
            }.onSuccess { snapshot ->
                workflows = snapshot.workflows
                runCount = snapshot.runCount
                workflowFolderCount = snapshot.workflowFolderCount
                runFolderCount = snapshot.runFolderCount
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                message = "Local data could not be loaded."
            }
        }
    }

    val importBundle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            storageOperation = "Importing workflow…"
            runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = requireNotNull(context.contentResolver.openInputStream(uri)) { "Could not open the selected file" }
                        .use { it.readAtMost(BundleLimits().maxBundleBytes) }
                    repository.saveRevision(VeyarcBundle.import(bytes))
                }
            }.onSuccess {
                message = "Workflow imported."
                refreshStorage()
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                message = "Import failed: ${error.message ?: error.javaClass.simpleName}"
            }
            storageOperation = null
        }
    }
    val exportBundle = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val workflow = pendingExportWorkflow
        if (uri == null || workflow == null) {
            pendingExportWorkflow = null
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            storageOperation = "Exporting workflow…"
            runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = repository.exportRevision(workflow.workflowId, workflow.latestRevision)
                    requireNotNull(context.contentResolver.openOutputStream(uri)) { "Could not open the destination" }
                        .use { it.write(bytes) }
                }
            }.onSuccess { message = "${workflow.name} exported." }
                .onFailure { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    message = "Export failed: ${error.message ?: error.javaClass.simpleName}"
                }
            storageOperation = null
            pendingExportWorkflow = null
        }
    }

    val importRun = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            storageOperation = "Importing run…"
            try {
                val imported = withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openInputStream(uri)) { "Could not open the selected file" }.use(repository::importRun)
                }
                message = if (imported) "Run imported." else "This run is already stored."
                refreshStorage()
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                message = "Import failed: ${error.message ?: error.javaClass.simpleName}"
            } finally {
                storageOperation = null
            }
        }
    }
    val exportRun = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val run = pendingExportRun
        pendingExportRun = null
        if (uri == null || run == null) return@rememberLauncherForActivityResult
        scope.launch {
            storageOperation = "Exporting run…"
            try {
                withContext(Dispatchers.IO) {
                    val bytes = repository.exportRun(run.runId)
                    requireNotNull(context.contentResolver.openOutputStream(uri)) { "Could not open the destination" }.use { it.write(bytes) }
                }
                message = "Run exported."
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                message = "Export failed: ${error.message ?: error.javaClass.simpleName}"
            } finally {
                storageOperation = null
            }
        }
    }

    val exportStatistics = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            storageOperation = "Exporting statistics…"
            try {
                withContext(Dispatchers.IO) {
                    val statistics = repository.loadAggregateStatistics()
                    val prices = com.veyarc.data.storage.AssistantUsagePrices(context)
                    requireNotNull(context.contentResolver.openOutputStream(uri)) { "Could not open the destination" }.bufferedWriter(Charsets.UTF_8).use { statistics.writeCsv(it, prices::price) }
                }
                message = "Statistics exported."
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                message = "Export failed: ${error.message ?: error.javaClass.simpleName}"
            } finally {
                storageOperation = null
            }
        }
    }

    DisposableEffect(shizukuProbe) {
        shizukuProbe.setCallback { shizuku = it }
        val stopLatchObservation = ReplayFloatingController.observeEnabled(context) { latchEnabled = it }
        onDispose {
            stopLatchObservation()
            shizukuProbe.close()
        }
    }
    val pageActive = LocalMainPageActive.current
    LaunchedEffect(refreshGeneration, pageActive) {
        if (!pageActive) return@LaunchedEffect
        refreshCapabilities()
        refreshStorage()
    }

    val latchControls: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { ReplayFloatingController.resetPosition(context) }) { Icon(Icons.Outlined.RestartAlt, "Reset latch position") }
            SettingsEnableSwitch("Enable edge latch", checked = latchEnabled, modifier = Modifier.testTag("latch-enable"), onCheckedChange = { enabled -> ReplayFloatingController.setEnabled(context, enabled) })
        }
    }
    AssistantConnectionSettings(assistantKeys, assistant) { aiControls, aiConnections ->
        CompositionLocalProvider(LocalRippleConfiguration provides null) {
            AnimatedContent(
                targetState = expandedSection,
                modifier = modifier.fillMaxSize(),
                transitionSpec = {
                    val direction = if (targetState != null) 1 else -1
                    (
                        slideInHorizontally(tween(190)) { it * direction } togetherWith
                            slideOutHorizontally(tween(190)) { -it * direction }
                        )
                        .using(SizeTransform(clip = true))
                },
                label = "settings-page",
            ) { section ->
                sectionStates.SaveableStateProvider(section ?: "root") {
                    BackHandler(enabled = pageActive && section != null && expandedSection != null && openGuide == null) { expandedSection = null }
                    if (section == null) {
                        val packageInfo = remember { context.packageManager.getPackageInfo(context.packageName, 0) }
                        SettingsRoot(
                            onOpen = ::openSection,
                            aiControls = aiControls,
                            latchControls = latchControls,
                            ready = accessibilityEnabled && accessibilityConnected && shizuku.binderAvailable && shizuku.permissionGranted && notificationsEnabled,
                            theme = themePreference.name.lowercase().replaceFirstChar(Char::uppercase),
                            dataSummary = "${workflows.size} workflows · $runCount runs",
                            version = packageInfo.versionName,
                        )
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            SettingsPageHeader(
                                SettingsSection.entries.first { it.id == section }.title,
                                controls = when (section) {
                                    "assistant" -> aiControls
                                    "latch" -> latchControls
                                    else -> null
                                },
                            ) { expandedSection = null }
                            LazyColumn(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                state = rememberLazyListState(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
                            ) {
                                item {
                                    if (section == "assistant") Box(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(bottom = 14.dp)) { aiConnections() }
                                }
                                item {
                                    SettingsSectionBody(section == "connections") {
                                        StatusRow(
                                            "Accessibility",
                                            if (accessibilityEnabled) "Enabled" else "Disabled",
                                            accessibilityEnabled,
                                            onClick = { AccessibilityGestureDispatcher.openAccessibilitySettings(context) },
                                        )
                                        StatusRow("Service", if (accessibilityConnected) "Ready" else "Not connected", accessibilityConnected)
                                    }
                                }
                                item {
                                    SettingsSectionBody(section == "connections") {
                                        StatusRow(
                                            "Shizuku",
                                            if (shizuku.binderAvailable) "Running" else "Not running",
                                            shizuku.binderAvailable,
                                            onClick = {
                                                val launchIntent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
                                                if (launchIntent == null) {
                                                    confirmShizukuDownload = true
                                                } else {
                                                    runCatching { context.startActivity(launchIntent) }
                                                        .onFailure { message = "Shizuku could not be opened." }
                                                }
                                            },
                                        )
                                        StatusRow("Permission", if (shizuku.permissionGranted) "Granted" else "Not granted", shizuku.permissionGranted)
                                        shizuku.serverUid?.let { StatusRow("Server identity", "UID $it") }
                                        if (shizuku.binderAvailable && !shizuku.permissionGranted) {
                                            Button(onClick = shizukuProbe::requestPermission) { Text("Request permission") }
                                        }
                                    }
                                }
                                item {
                                    SettingsSectionBody(section == "connections") {
                                        StatusRow(
                                            "Notifications",
                                            if (notificationsEnabled) "Ready" else "Permission required",
                                            notificationsEnabled,
                                            onClick = {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                                                    )
                                                }.onFailure { message = "Android notification settings are unavailable on this device." }
                                            },
                                        )
                                    }
                                }
                                item {
                                    SettingsSectionBody(section == "appearance") {
                                        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            ThemePreference.entries.forEach { option ->
                                                SettingsChoiceTile(
                                                    label = option.name.lowercase().replaceFirstChar(Char::uppercase),
                                                    icon = when (option) {
                                                        ThemePreference.SYSTEM -> Icons.Outlined.SettingsBrightness
                                                        ThemePreference.LIGHT -> Icons.Outlined.LightMode
                                                        ThemePreference.DARK -> Icons.Outlined.DarkMode
                                                    },
                                                    selected = themePreference == option,
                                                    onClick = { onThemePreferenceChange(option) },
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                        }
                                    }
                                }
                                item {
                                    SettingsSectionBody(section == "appearance") {
                                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text("Particles", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                            SettingsEnableSwitch("Particles", checked = particlesEnabled, modifier = Modifier.testTag("particles-enable"), onCheckedChange = onParticlesEnabledChange)
                                        }
                                    }
                                }
                                item {
                                    SettingsSectionBody(section == "latch") {
                                        Text("Play button", style = MaterialTheme.typography.titleMedium)
                                        EdgeLatchPlayTarget.entries.chunked(2).forEach { row ->
                                            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                row.forEach { option ->
                                                    SettingsChoiceTile(
                                                        label = when (option) {
                                                            EdgeLatchPlayTarget.MOST_RECENTLY_PLAYED -> "Last played"
                                                            EdgeLatchPlayTarget.LAST_SAVED -> "Last saved"
                                                            EdgeLatchPlayTarget.LATEST_FAVORITED -> "Favorite"
                                                            EdgeLatchPlayTarget.PICK_DIRECTLY -> "Pick directly"
                                                        },
                                                        icon = when (option) {
                                                            EdgeLatchPlayTarget.MOST_RECENTLY_PLAYED -> Icons.Outlined.History
                                                            EdgeLatchPlayTarget.LAST_SAVED -> Icons.Outlined.Save
                                                            EdgeLatchPlayTarget.LATEST_FAVORITED -> Icons.Outlined.StarOutline
                                                            EdgeLatchPlayTarget.PICK_DIRECTLY -> Icons.Outlined.AccountTree
                                                        },
                                                        selected = latchPlayTarget == option,
                                                        onClick = {
                                                            latchPlayTarget = option
                                                            ReplayFloatingController.setPlayTarget(context, option)
                                                        },
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                item {
                                    SettingsSectionBody(section == "data") {
                                        Text(
                                            "Transfer workflows and runs, or export usage and statistics.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        storageOperation?.let { operation ->
                                            androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                                            Text(operation, style = MaterialTheme.typography.bodySmall)
                                        }
                                        LocalDataTransferRow(
                                            "Workflows", "${workflows.size} saved · $workflowFolderCount folders", Icons.Outlined.AccountTree,
                                            "Import workflow", "Export workflow", storageOperation == null, workflows.isNotEmpty(),
                                            { importBundle.launch(arrayOf("application/zip", "application/octet-stream")) }, { chooseExportWorkflow = true },
                                        )
                                        LocalDataTransferRow(
                                            "Runs", "$runCount saved · $runFolderCount folders", Icons.Outlined.History,
                                            "Import run", "Export run", storageOperation == null, runCount > 0,
                                            { importRun.launch(arrayOf("application/zip", "application/octet-stream")) }, {
                                                chooseExportRun = true
                                                loadExportRuns(reset = true)
                                            },
                                        )
                                        TextButton(modifier = Modifier.align(Alignment.CenterHorizontally), enabled = storageOperation == null, onClick = { exportStatistics.launch("Veyarc statistics.csv") }) { Text("Export statistics (CSV)") }
                                        TextButton(modifier = Modifier.align(Alignment.CenterHorizontally), enabled = runCount > 0 && storageOperation == null, onClick = { confirmClearHistory = true }) {
                                            Icon(Icons.Outlined.RestartAlt, null, Modifier.padding(end = 8.dp).size(18.dp), tint = MaterialTheme.colorScheme.error)
                                            Text("Clear finished run history", color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                                item {
                                    SettingsSectionBody(section == "guide") {
                                        SettingsGuideLinks(onOpen = { openGuide = it })
                                    }
                                }
                                item {
                                    val packageInfo = remember { context.packageManager.getPackageInfo(context.packageName, 0) }
                                    SettingsSectionBody(section == "about") {
                                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                                                Image(painterResource(R.drawable.veyarc_logo), null, Modifier.size(72.dp).padding(12.dp).testTag("about-logo"))
                                            }
                                            Text("Veyarc", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                                            Text("Record, edit, and run workflows.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                                            @Suppress("DEPRECATION")
                                            Text("${packageInfo.versionName} · Build ${packageInfo.versionCode}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                                        }
                                        StatusRow("Android", "${Build.VERSION.RELEASE} • API ${Build.VERSION.SDK_INT}")
                                        StatusRow("Device", "${Build.MANUFACTURER} ${Build.MODEL}")
                                    }
                                }
                                message?.let { status -> item { Text(status, color = MaterialTheme.colorScheme.primary) } }
                            }
                        }
                    }
                }
            }

            if (confirmClearHistory) {
                AlertDialog(
                    onDismissRequest = { confirmClearHistory = false },
                    title = { Text("Clear finished run history?") },
                    text = { Text("Permanently deletes $runCount finished run records. Keeps active runs.") },
                    confirmButton = {
                        Button(onClick = {
                            confirmClearHistory = false
                            scope.launch {
                                runCatching { withContext(Dispatchers.IO) { repository.clearRunHistory() } }
                                    .onSuccess { deleted ->
                                        message = "$deleted run records deleted."
                                        refreshStorage()
                                    }
                                    .onFailure { error -> message = "Could not clear history: ${error.message ?: error.javaClass.simpleName}" }
                            }
                        }) { Text("Clear history") }
                    },
                    dismissButton = { TextButton(onClick = { confirmClearHistory = false }) { Text("Cancel") } },
                )
            }
            if (chooseExportWorkflow) {
                val exportList = rememberLazyListState()
                AssistantPanel("Export workflow", onDismiss = { chooseExportWorkflow = false }, scrollBody = false, bodyState = exportList) {
                    LazyColumn(state = exportList, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(workflows, key = WorkflowSummary::workflowId) { workflow ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                onClick = {
                                    chooseExportWorkflow = false
                                    pendingExportWorkflow = workflow
                                    exportBundle.launch("${workflow.name.safeFileName()}.veyarc")
                                },
                            ) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(workflow.name, style = MaterialTheme.typography.titleSmall)
                                    Text("Revision ${workflow.latestRevision}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
            if (chooseExportRun) {
                val exportList = rememberLazyListState()
                AssistantPanel("Export run", onDismiss = { chooseExportRun = false }, scrollBody = false, bodyState = exportList) {
                    val finishedRuns = exportRuns.filter { it.status != StoredRunStatus.RUNNING }
                    if (loadingExportRuns && exportRuns.isEmpty()) {
                        androidx.compose.material3.CircularProgressIndicator()
                    } else {
                        LazyColumn(state = exportList, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (finishedRuns.isEmpty()) item { Text("No finished runs yet.") }
                            items(finishedRuns, key = StoredRunRecord::runId) { run ->
                                val name = run.name ?: workflows.firstOrNull { it.workflowId == run.workflowId }?.name ?: "Workflow run"
                                Surface(onClick = {
                                    chooseExportRun = false
                                    pendingExportRun = run
                                    val time = SimpleDateFormat("yyyy-MM-dd HH-mm", Locale.ROOT).format(Date(run.startedAtMs))
                                    exportRun.launch("${name.safeFileName()} $time.veyarc-run")
                                }, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(name, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(run.startedAtMs))} · ${run.status.name.lowercase().replaceFirstChar(Char::uppercase)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            if (loadingExportRuns) {
                                item { androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth()) }
                            } else if (moreExportRuns) {
                                item {
                                    TextButton(onClick = { loadExportRuns(reset = false) }, modifier = Modifier.fillMaxWidth()) { Text("Load older runs") }
                                }
                            }
                        }
                    }
                }
            }
            if (confirmShizukuDownload) {
                AlertDialog(
                    onDismissRequest = { confirmShizukuDownload = false },
                    title = { Text("Install Shizuku?") },
                    text = { Text("Shizuku is not installed. Choose a download source?") },
                    confirmButton = {
                        TextButton(onClick = {
                            confirmShizukuDownload = false
                            chooseShizukuSource = true
                        }) { Text("Choose source") }
                    },
                    dismissButton = { TextButton(onClick = { confirmShizukuDownload = false }) { Text("Cancel") } },
                )
            }
            if (chooseShizukuSource) {
                AlertDialog(
                    onDismissRequest = { chooseShizukuSource = false },
                    title = { Text("Download Shizuku") },
                    text = {
                        Column {
                            SHIZUKU_DOWNLOAD_SOURCES.forEach { source ->
                                TextButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        chooseShizukuSource = false
                                        openUrl(context, source.url)
                                    },
                                ) { Text(source.label, modifier = Modifier.fillMaxWidth()) }
                            }
                        }
                    },
                    confirmButton = {},
                    dismissButton = { TextButton(onClick = { chooseShizukuSource = false }) { Text("Cancel") } },
                )
            }
            openGuide?.let { category ->
                SettingsGuide(
                    category,
                    onDismiss = { openGuide = null },
                    onShizukuSetup = { openUrl(context, "https://shizuku.rikka.app/guide/setup/") },
                    onNavigate = { target ->
                        openGuide = null
                        if (target == "home") onOpenHome() else openSection(target)
                    },
                )
            }
        }
    }
}

@Composable
private fun LocalDataTransferRow(
    title: String,
    detail: String,
    icon: ImageVector,
    importLabel: String,
    exportLabel: String,
    enabled: Boolean,
    exportAvailable: Boolean,
    onImport: () -> Unit,
    onExport: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onImport, enabled = enabled, modifier = Modifier.weight(1f)) {
                    Text(importLabel, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
                }
                TextButton(onClick = onExport, enabled = enabled && exportAvailable, modifier = Modifier.weight(1f)) {
                    Text(exportLabel, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionBody(visible: Boolean, content: @Composable ColumnScope.() -> Unit) {
    if (!visible) return
    Surface(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(bottom = 14.dp), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
private fun StatusRow(
    label: String,
    value: String,
    active: Boolean? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick), color = if (onClick == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary)
        Text(
            value,
            color = when (active) {
                true -> Color(0xFF2E7D32)
                false -> MaterialTheme.colorScheme.error
                null -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

private data class StorageSnapshot(
    val workflows: List<WorkflowSummary>,
    val runCount: Long,
    val workflowFolderCount: Int,
    val runFolderCount: Int,
)

internal fun String.safeFileName(): String = replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").trim().trimEnd(' ', '.').ifBlank { "workflow" }

private fun java.io.InputStream.readAtMost(maxBytes: Long): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (true) {
        val read = read(buffer)
        if (read < 0) return output.toByteArray()
        check(output.size().toLong() + read <= maxBytes) { "Workflow bundle is larger than ${maxBytes / 1024 / 1024} MB" }
        output.write(buffer, 0, read)
    }
}

private fun openUrl(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

private data class DownloadSource(val label: String, val url: String)

private val COMMONMARK_LICENSE = """
    Copyright (c) 2015, Atlassian Pty Ltd
    All rights reserved.

    Redistribution and use in source and binary forms, with or without
    modification, are permitted provided that the following conditions are met:

    * Redistributions of source code must retain the above copyright notice, this
      list of conditions and the following disclaimer.

    * Redistributions in binary form must reproduce the above copyright notice,
      this list of conditions and the following disclaimer in the documentation
      and/or other materials provided with the distribution.

    THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
    AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
    IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
    DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
    FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
    DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
    SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
    CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
    OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
    OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
""".trimIndent()

private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
private val SHIZUKU_DOWNLOAD_SOURCES = listOf(
    DownloadSource("Google Play", "https://play.google.com/store/apps/details?id=$SHIZUKU_PACKAGE"),
    DownloadSource("GitHub releases", "https://github.com/RikkaApps/Shizuku/releases"),
    DownloadSource("IzzyOnDroid", "https://apt.izzysoft.de/fdroid/index/apk/$SHIZUKU_PACKAGE"),
)
