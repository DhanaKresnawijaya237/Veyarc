package com.veyarc.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.veyarc.data.storage.WorkflowUsageSummary

private enum class WorkflowUsageMetric(val label: String) {
    DURATION("Duration"),
    PLAYS("Times played"),
    STEPS("Steps finished"),
    ;

    fun value(row: WorkflowUsageSummary): Long = when (this) {
        DURATION -> row.durationMs
        PLAYS -> row.runCount
        STEPS -> row.completedSteps
    }
}

@Composable
internal fun WorkflowUsageCard(usage: List<WorkflowUsageSummary>) {
    var metric by rememberSaveable { mutableStateOf(WorkflowUsageMetric.DURATION) }
    val ranked = remember(usage, metric) {
        usage.sortedWith(compareByDescending<WorkflowUsageSummary> { metric.value(it) }.thenBy { it.workflowName.lowercase() }.thenBy { it.workflowId }).take(5)
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Most played workflows", Modifier.padding(horizontal = 14.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StatsTabs(WorkflowUsageMetric.entries.map { it.label }, metric.ordinal) { metric = WorkflowUsageMetric.entries[it] }
        StatsCard {
            if (ranked.isEmpty()) Text("No runs yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val total = usage.sumOf(metric::value).coerceAtLeast(1L)
            ranked.forEach { row ->
                StatsShareRow(
                    row.workflowName,
                    when (metric) {
                        WorkflowUsageMetric.DURATION -> formatDuration(row.durationMs)
                        WorkflowUsageMetric.PLAYS -> "${row.runCount} ${if (row.runCount == 1L) "play" else "plays"}"
                        WorkflowUsageMetric.STEPS -> "${row.completedSteps} ${if (row.completedSteps == 1L) "step" else "steps"}"
                    },
                    metric.value(row).toFloat() / total,
                )
            }
        }
    }
}
