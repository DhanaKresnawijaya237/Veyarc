package com.veyarc.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun StatsSection(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, Modifier.padding(horizontal = 14.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StatsCard(content = content)
    }
}

@Composable
internal fun StatsCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp), content = content)
    }
}

@Composable
internal fun StatsTabs(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    val position by animateFloatAsState(selectedIndex.toFloat(), tween(160), label = "stats selection")
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(3.dp)) {
        val segmentWidth = maxWidth / options.size
        Box(Modifier.matchParentSize()) {
            Box(Modifier.offset(x = segmentWidth * position).width(segmentWidth).fillMaxHeight().clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.secondaryContainer))
        }
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            options.forEachIndexed { index, label ->
                Box(
                    Modifier.weight(1f).heightIn(min = 42.dp).selectable(selectedIndex == index, role = Role.Tab, interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(index) }.padding(horizontal = 6.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = if (selectedIndex == index) FontWeight.Bold else FontWeight.Medium, textAlign = TextAlign.Center, color = if (selectedIndex == index) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun StatsShareRow(label: String, value: String, fraction: Float, detail: String? = null, onClick: (() -> Unit)? = null) {
    val progress by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(160), label = "stats share")
    Column(
        if (onClick == null) Modifier else Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            Box(Modifier.fillMaxWidth(progress).height(6.dp).background(MaterialTheme.colorScheme.primary))
        }
        detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

internal data class StatsColumn(val label: String, val value: Double?, val detail: String)

@Composable
internal fun StatsColumnChart(columns: List<StatsColumn>, modifier: Modifier = Modifier, emptyText: String = "No activity yet.") {
    var selected by remember(columns) { mutableStateOf<Int?>(null) }
    val maximum = columns.mapNotNull { it.value }.maxOrNull()?.coerceAtLeast(0.000001) ?: 1.0
    val primary = MaterialTheme.colorScheme.primary
    val low = primary.copy(alpha = 0.55f)
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val reveal by animateFloatAsState(if (columns.any { (it.value ?: 0.0) > 0 }) 1f else 0f, tween(180), label = "stats bars")
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().height(166.dp), contentAlignment = Alignment.Center) {
            if (columns.none { (it.value ?: 0.0) > 0 }) {
                Text(emptyText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Canvas(
                    Modifier.matchParentSize().pointerInput(columns) {
                        detectTapGestures(onTap = { point -> selected = (point.x / size.width * columns.size).toInt().coerceIn(columns.indices) })
                    }.semantics { contentDescription = columns.joinToString("; ") { it.detail } },
                ) {
                    drawLine(track, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                    val slot = size.width / columns.size
                    val gap = minOf(3.dp.toPx(), slot * 0.16f)
                    columns.forEachIndexed { index, column ->
                        val height = ((column.value ?: 0.0) / maximum * (size.height - 4.dp.toPx()) * reveal).toFloat()
                        if (height > 0f) {
                            drawRoundRect(
                                brush = Brush.verticalGradient(listOf(if (selected == null || selected == index) primary else low, low)),
                                topLeft = Offset(index * slot + gap / 2, size.height - height),
                                size = Size(slot - gap, height),
                                cornerRadius = CornerRadius(minOf(4.dp.toPx(), (slot - gap) / 2)),
                            )
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(columns.firstOrNull()?.label.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(columns.lastOrNull()?.label.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(selected?.let { columns[it].detail }.orEmpty(), Modifier.heightIn(min = 20.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
