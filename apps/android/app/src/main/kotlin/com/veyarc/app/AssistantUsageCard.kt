package com.veyarc.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.veyarc.data.storage.AssistantModelPrice
import com.veyarc.data.storage.AssistantUsagePrices
import com.veyarc.data.storage.AssistantUsageSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale

@Composable
internal fun AssistantUsageCard(rows: List<AssistantUsageSummary>, daily: List<AssistantUsageSummary> = emptyList()) {
    if (rows.isEmpty()) return
    val context = LocalContext.current
    val prices = remember(context) { AssistantUsagePrices(context) }
    var priceVersion by remember { mutableIntStateOf(0) }
    var rates by remember { mutableStateOf<Map<String, AssistantModelPrice?>>(emptyMap()) }
    var ratesReady by remember { mutableStateOf(false) }
    LaunchedEffect(rows, daily, priceVersion) {
        ratesReady = false
        rates = withContext(Dispatchers.IO) { rows.associate { it.key to prices.price(it.key) } }
        ratesReady = true
    }
    var mode by rememberSaveable { mutableStateOf("Tokens") }
    var editing by remember { mutableStateOf<AssistantUsageSummary?>(null) }
    val modes = listOf("Tokens", "Cost", "Replies")
    fun metric(row: AssistantUsageSummary): Double? = when (mode) {
        "Cost" -> row.estimate(rates[row.key])?.second
        "Replies" -> row.replies.toDouble()
        else -> row.totalTokens?.toDouble()
    }
    fun total(items: List<AssistantUsageSummary>): Double? = items.mapNotNull(::metric).takeIf { it.isNotEmpty() }?.sum()
    fun formatted(value: Double?): String = when {
        value == null -> "Unavailable"
        mode == "Cost" -> usageCost(value to value)
        else -> usageNumber(value.toLong())
    }
    fun formattedItems(items: List<AssistantUsageSummary>): String {
        if (items.isEmpty()) return formatted(0.0)
        if (mode != "Cost") return formatted(total(items))
        if (!ratesReady) return "Loading…"
        val estimates = items.mapNotNull { it.estimate(rates[it.key]) }
        return if (estimates.isEmpty()) "Unavailable" else usageCost(estimates.sumOf { it.first } to estimates.sumOf { it.second })
    }
    val dayFormat = remember { java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT) }
    val dateLabel = remember { java.text.SimpleDateFormat("MMM d", Locale.getDefault()) }
    val groupedDays = daily.groupBy { dayFormat.format(java.util.Date(it.firstUsedAtMs)) }
    val columns = (29 downTo 0).map { offset ->
        val day = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, -offset) }.time
        val items = groupedDays[dayFormat.format(day)].orEmpty()
        val value = if (items.isEmpty()) 0.0 else total(items)
        val label = dateLabel.format(day)
        StatsColumn(label, value, "$label · ${formattedItems(items)}")
    }
    Column(Modifier.testTag("ai-usage-card"), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text("AI usage", Modifier.padding(horizontal = 14.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StatsTabs(modes, modes.indexOf(mode)) { mode = modes[it] }
        StatsCard {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    when (mode) {
                        "Cost" -> "Estimated API cost"
                        "Replies" -> "Completed replies"
                        else -> "Processed tokens"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(formattedItems(daily), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                Text("Last 30 days" + if (mode == "Cost" && daily.any { metric(it) == null }) " · Priced usage only" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StatsColumnChart(
                columns,
                emptyText = when (mode) {
                    "Cost" -> "No cost data to chart."
                    "Tokens" -> "No token data to chart."
                    else -> "No replies to chart."
                },
            )
        }
        StatsSection("Providers · All time") {
            val sum = total(rows)?.coerceAtLeast(0.000001) ?: 1.0
            rows.groupBy { it.providerId }.forEach { (_, models) ->
                val name = models.first().providerName
                val amount = total(models)
                StatsShareRow(name, formattedItems(models), ((amount ?: 0.0) / sum).toFloat(), if (mode == "Cost" && models.any { metric(it) == null }) "Priced usage only" else null)
            }
        }
        StatsSection("AI totals · All time") {
            val values = listOf(
                "Input tokens" to rows.mapNotNull { it.input }.takeIf { it.isNotEmpty() }?.sum()?.let(::usageNumber),
                "Output tokens" to rows.mapNotNull { it.output }.takeIf { it.isNotEmpty() }?.sum()?.let(::usageNumber),
                "Cached input" to rows.mapNotNull { it.cached }.takeIf { it.isNotEmpty() }?.sum()?.let(::usageNumber),
                "Replies" to usageNumber(rows.sumOf { it.replies }),
            )
            Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                values.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        pair.forEach { (label, value) ->
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(value ?: "—", style = MaterialTheme.typography.headlineSmall)
                            }
                        }
                    }
                }
            }
        }
        StatsSection("Models · All time") {
            val sum = total(rows)?.coerceAtLeast(0.000001) ?: 1.0
            rows.forEach { row ->
                val amount = metric(row)
                val coverage = if (row.measuredReplies == row.replies) "${usageNumber(row.replies)} replies" else "${usageNumber(row.measuredReplies)}/${usageNumber(row.replies)} replies"
                StatsShareRow(
                    if (row.modelName.startsWith(row.providerName, ignoreCase = true)) row.modelName else "${row.providerName} ${row.modelName}",
                    if (mode == "Cost" && ratesReady && amount == null) "Set rates" else formattedItems(listOf(row)),
                    ((amount ?: 0.0) / sum).toFloat(),
                    "${row.input?.let(::usageNumber) ?: "—"} in · ${row.output?.let(::usageNumber) ?: "—"} out" + if (mode == "Tokens") " · $coverage" else "",
                    onClick = if (mode == "Cost" && ratesReady) ({ editing = row }) else null,
                )
            }
        }
    }
    editing?.let { row ->
        UsagePriceDialog(row, rates[row.key], prices, onDismiss = { editing = null }, onSaved = {
            priceVersion++
            editing = null
        })
    }
}

@Composable
private fun UsagePriceDialog(row: AssistantUsageSummary, current: AssistantModelPrice?, prices: AssistantUsagePrices, onDismiss: () -> Unit, onSaved: () -> Unit) {
    var input by remember { mutableStateOf(current?.input?.toString().orEmpty()) }
    var output by remember { mutableStateOf(current?.output?.toString().orEmpty()) }
    var cached by remember { mutableStateOf(current?.cached?.toString().orEmpty()) }
    var written by remember { mutableStateOf(current?.cacheWrite?.toString().orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun rate(text: String) = text.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
    val valid = listOf(input, output, cached, written).all { rate(it) != null }
    fun save(reset: Boolean) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (reset) prices.reset(row.key) else prices.save(row.key, AssistantModelPrice(rate(input)!!, rate(output)!!, rate(cached)!!, rate(written)!!))
                }
                onSaved()
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                error = failure.message ?: "Rates could not be saved."
            } finally {
                saving = false
            }
        }
    }
    AlertDialog(onDismissRequest = { if (!saving) onDismiss() }, title = { Text(row.modelName) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("USD per 1M tokens", style = MaterialTheme.typography.bodySmall)
            current?.let { Text(it.source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            listOf(Triple("Input", input) { next: String -> input = next }, Triple("Output", output) { next: String -> output = next }, Triple("Cached input", cached) { next: String -> cached = next }, Triple("Cache writes", written) { next: String -> written = next }).forEach { (label, value, change) ->
                OutlinedTextField(value, change, label = { Text(label) }, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, enabled = !saving)
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = { TextButton(enabled = valid && !saving, onClick = { save(false) }) { Text("Save") } }, dismissButton = {
        Row {
            TextButton(enabled = !saving, onClick = { save(true) }) { Text("Reset") }
            TextButton(enabled = !saving, onClick = onDismiss) { Text("Cancel") }
        }
    })
}

internal fun usageNumber(value: Long): String = NumberFormat.getIntegerInstance().format(value)
internal fun usageCost(value: Pair<Double, Double>): String {
    fun amount(number: Double) = if (number > 0 && number < 0.0001) "< $0.0001" else String.format(Locale.ROOT, "$%.4f", number)
    return if (value.first == value.second) amount(value.first) else "${amount(value.first)}–${amount(value.second)}"
}
