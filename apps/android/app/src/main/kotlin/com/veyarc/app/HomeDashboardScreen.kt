package com.veyarc.app

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.veyarc.data.storage.RunDashboardSummary
import com.veyarc.data.storage.StoredRunRecord
import com.veyarc.data.storage.StoredRunStatus
import com.veyarc.data.storage.WorkflowRepository
import com.veyarc.data.storage.WorkflowSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

@Composable
fun HomeDashboardScreen(
    repository: WorkflowRepository,
    refreshGeneration: Int,
    onRecord: () -> Unit,
    onPlayWorkflow: (WorkflowSummary) -> Unit,
    pageState: HomeDashboardState = remember { HomeDashboardState() },
    usageRepository: com.veyarc.data.storage.AssistantUsageRepository? = null,
    onOpenGuide: (() -> Unit)? = null,
    onOpenLatchSettings: (() -> Unit)? = null,
) {
    var dashboard by pageState.dashboard
    var workflows by pageState.workflows
    var aiUsage by pageState.aiUsage
    var aiDailyUsage by pageState.aiDailyUsage
    var error by remember { mutableStateOf<String?>(null) }

    val pageActive = LocalMainPageActive.current
    LaunchedEffect(usageRepository, pageActive) {
        if (usageRepository == null || !pageActive) return@LaunchedEffect
        try {
            usageRepository.observe().collect { aiUsage = it }
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            error = "AI usage could not be loaded."
        }
    }
    LaunchedEffect(usageRepository, pageActive, refreshGeneration) {
        if (usageRepository == null || !pageActive) return@LaunchedEffect
        val since = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
            add(java.util.Calendar.DAY_OF_YEAR, -29)
        }.timeInMillis
        try {
            usageRepository.observeDaily(since).collect { aiDailyUsage = it }
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            error = "AI activity could not be loaded."
        }
    }
    LaunchedEffect(repository, refreshGeneration, pageActive) {
        if (!pageActive) return@LaunchedEffect
        error = null
        runCatching {
            withContext(Dispatchers.IO) {
                val storedWorkflows = repository.listWorkflowSummaries()
                Pair(
                    repository.loadRunDashboard(recentLimit = 20),
                    storedWorkflows,
                )
            }
        }.onSuccess { (loadedDashboard, loadedWorkflows) ->
            dashboard = loadedDashboard
            workflows = loadedWorkflows
        }.onFailure {
            if (it is CancellationException) throw it

            error = "Dashboard data could not be loaded."
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("home-dashboard"),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Stats", style = MaterialTheme.typography.headlineSmall)
                if (dashboard != null) Text("${workflows.size} ${if (workflows.size == 1) "workflow" else "workflows"}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (aiUsage.isNotEmpty()) item(key = "ai-usage") { AssistantUsageCard(aiUsage, aiDailyUsage) }

        error?.let { message ->
            item { Text(message, color = MaterialTheme.colorScheme.error) }
        }

        val loaded = dashboard
        if (loaded == null && error == null) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().height(160.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator()
                }
            }
        } else if (loaded != null) {
            if (workflows.isEmpty() && loaded.totalRuns == 0L && aiUsage.isEmpty() && onOpenGuide != null) {
                item(key = "guide") {
                    TextButton(onClick = onOpenGuide, modifier = Modifier.fillMaxWidth()) {
                        Text("Open guide")
                    }
                }
            }
            item(key = "metrics") { DashboardMetrics(loaded) }
            item(key = "most-played") { WorkflowUsageCard(loaded.workflowUsage) }
            val names = workflows.associate { it.workflowId to it.name }
            val loadEarlier: suspend (Int) -> Int = { count ->
                val expected = dashboard ?: throw CancellationException()
                val oldest = expected.recentRuns.lastOrNull() ?: throw CancellationException()
                val earlier = withContext(Dispatchers.IO) { repository.listEarlierRunSummaries(oldest, count) }
                if (dashboard !== expected) throw CancellationException()
                dashboard = expected.copy(recentRuns = expected.recentRuns + earlier)
                earlier.size
            }
            item(key = "activity") {
                BoxWithConstraints {
                    if (maxWidth >= 720.dp) {
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            RunOutcomeChart(loaded.recentRuns, names, Modifier.weight(1.3f), loaded.recentRuns.size < loaded.totalRuns, loadEarlier)
                            StatusDistribution(loaded, Modifier.weight(1f))
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            RunOutcomeChart(loaded.recentRuns, names, hasEarlier = loaded.recentRuns.size < loaded.totalRuns, onLoadEarlier = loadEarlier)
                            StatusDistribution(loaded)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DashboardMetrics(dashboard: RunDashboardSummary) {
    val metrics = listOf(
        "Total runs" to dashboard.totalRuns.toString(),
        "Completion rate" to "${(dashboard.completionRate * 100).roundToInt()}%",
        "Failed" to dashboard.statusCounts.getOrDefault(StoredRunStatus.FAILED, 0L).toString(),
        "Average duration" to formatDuration(dashboard.averageFinishedRunDurationMs),
    )
    StatsSection("Workflow totals") {
        BoxWithConstraints {
            val columns = if (maxWidth >= 600.dp) 4 else 2
            Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                metrics.chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        row.forEach { (label, value) ->
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(value, style = MaterialTheme.typography.headlineSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RunOutcomeChart(
    runs: List<StoredRunRecord>,
    workflowNames: Map<String, String>,
    modifier: Modifier = Modifier,
    hasEarlier: Boolean = false,
    onLoadEarlier: suspend (Int) -> Int = { 0 },
) {
    val scope = rememberCoroutineScope()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var pageStart by remember(runs.firstOrNull()?.runId) { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var exhausted by remember(runs.firstOrNull()?.runId) { mutableStateOf(false) }
    var pageError by remember { mutableStateOf(false) }
    StatsSection("Recent run duration", modifier) {
        BoxWithConstraints {
            val pageSize = (maxWidth / 42.dp).toInt().coerceIn(1, 20)
            val shownStart = (pageStart / pageSize).coerceAtMost((runs.size - 1).coerceAtLeast(0) / pageSize) * pageSize
            val plottedRuns = remember(runs, shownStart, pageSize) { runs.subList(shownStart, minOf(shownStart + pageSize, runs.size)).reversed() }
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${plottedRuns.size} recent runs", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(formatDuration(plottedRuns.sumOf(::runDuration)), style = MaterialTheme.typography.headlineMedium)
                    }
                    IconButton(enabled = !loading && runs.isNotEmpty() && (shownStart + pageSize < runs.size || (hasEarlier && !exhausted)), onClick = {
                        val nextStart = shownStart + pageSize
                        pageError = false
                        if (nextStart + pageSize <= runs.size || !hasEarlier || exhausted) {
                            pageStart = nextStart
                        } else {
                            loading = true
                            scope.launch {
                                try {
                                    val count = onLoadEarlier(pageSize)
                                    exhausted = count < pageSize
                                    if (nextStart < runs.size + count) pageStart = nextStart
                                } catch (error: Exception) {
                                    if (error is CancellationException) throw error
                                    pageError = true
                                } finally {
                                    loading = false
                                }
                            }
                        }
                    }, modifier = Modifier.semantics { contentDescription = "Show earlier runs" }) {
                        if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Outlined.ChevronLeft, null)
                    }
                    IconButton(enabled = !loading && shownStart > 0, onClick = {
                        pageError = false
                        pageStart = (shownStart - pageSize).coerceAtLeast(0)
                    }) {
                        Icon(Icons.Outlined.ChevronRight, "Show newer runs")
                    }
                }
                if (pageError) Text("Earlier runs could not be loaded. Try again.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                StatsColumnChart(
                    plottedRuns.map { run -> StatsColumn(formatRunTime(run.startedAtMs), runDuration(run).toDouble(), "${workflowNames[run.workflowId] ?: "Deleted workflow"} · ${run.status.displayName()} · ${formatDuration(runDuration(run))}") },
                    Modifier.testTag("recent-run-bars"),
                    emptyText = "Run a workflow to start the chart.",
                )
            }
        }
    }
}

@Composable
internal fun StatusDistribution(dashboard: RunDashboardSummary, modifier: Modifier = Modifier) {
    val counts = remember(dashboard.statusCounts) { dashboard.statusCounts.entries.filter { it.value > 0 }.sortedByDescending { it.value } }
    StatsSection("Run status", modifier) {
        if (dashboard.totalRuns == 0L) Text("No run history yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        counts.forEach { (status, count) ->
            StatsShareRow(status.displayName(), count.toString(), count.toFloat() / dashboard.totalRuns, "${(count * 100.0 / dashboard.totalRuns).roundToInt()}% of runs")
        }
    }
}

private fun runDuration(run: StoredRunRecord): Long = ((run.finishedAtMs ?: run.startedAtMs) - run.startedAtMs).coerceAtLeast(0L)

private fun StoredRunStatus.displayName(): String = name.lowercase().replaceFirstChar(Char::uppercase)

private fun formatRunTime(timestampMs: Long): String = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(timestampMs))

internal fun formatDuration(durationMs: Long?): String {
    if (durationMs == null) return "—"
    val seconds = durationMs / 1000
    return if (seconds < 60) "${seconds}s" else "${seconds / 60}m ${seconds % 60}s"
}
