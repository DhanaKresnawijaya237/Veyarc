package com.veyarc.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Most played workflows", style = MaterialTheme.typography.titleMedium)
            Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().padding(4.dp).selectableGroup()) {
                    WorkflowUsageMetric.entries.forEach { option ->
                        Surface(
                            onClick = { metric = option },
                            modifier = Modifier.weight(1f).semantics { selected = metric == option },
                            shape = RoundedCornerShape(20.dp),
                            color = if (metric == option) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        ) {
                            Text(option.label, Modifier.heightIn(min = 40.dp).padding(horizontal = 6.dp, vertical = 10.dp), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            if (ranked.isEmpty()) Text("No runs yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            val maximum = ranked.maxOfOrNull(metric::value)?.coerceAtLeast(1L) ?: 1L
            ranked.forEachIndexed { index, row ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("${index + 1}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(row.workflowName, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            when (metric) {
                                WorkflowUsageMetric.DURATION -> formatDuration(row.durationMs)
                                WorkflowUsageMetric.PLAYS -> "${row.runCount} ${if (row.runCount == 1L) "play" else "plays"}"
                                WorkflowUsageMetric.STEPS -> "${row.completedSteps} ${if (row.completedSteps == 1L) "step" else "steps"}"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    LinearProgressIndicator(progress = { (metric.value(row).toDouble() / maximum).toFloat() }, modifier = Modifier.fillMaxWidth().height(4.dp), trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
                }
            }
        }
    }
}
