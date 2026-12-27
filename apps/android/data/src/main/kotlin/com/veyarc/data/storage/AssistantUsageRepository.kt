package com.veyarc.data.storage

import android.content.Context
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Serializable
data class AssistantTokenUsage(
    val input: Long,
    val output: Long,
    val cached: Long = 0,
    val cacheWrite: Long = 0,
    val reasoning: Long? = null,
) {
    fun validate() {
        require(input in 0..1_000_000_000_000 && output in 0..1_000_000_000_000)
        require(cached in 0..input && cacheWrite in 0..(input - cached) && (reasoning == null || reasoning in 0..output))
    }
}

@Entity(
    tableName = "assistant_usage",
    indices = [
        Index(value = ["providerId", "modelId"]),
        Index(value = ["atMs"]),
    ],
)
internal data class AssistantUsageEntity(
    @PrimaryKey val requestId: String,
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val modelName: String,
    val atMs: Long,
    val input: Long?,
    val output: Long?,
    val cached: Long?,
    val cacheWrite: Long?,
    val reasoning: Long?,
)

data class AssistantUsageSummary(
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val modelName: String,
    val replies: Long,
    val measuredReplies: Long,
    val input: Long?,
    val output: Long?,
    val cached: Long?,
    val cacheWrite: Long?,
    val reasoning: Long?,
    val firstUsedAtMs: Long,
    val lastUsedAtMs: Long,
) {
    val key: String get() = "$providerId/$modelId"
    val totalTokens: Long? get() = input?.let { it + (output ?: 0) }
    fun estimate(price: AssistantModelPrice?): Pair<Double, Double>? {
        if (price == null || input == null || output == null) return null
        val minimum = (
            (input - (cached ?: 0) - (cacheWrite ?: 0)) * price.input +
                (cached ?: 0) * price.cached + (cacheWrite ?: 0) * price.cacheWrite + output * price.output
            ) / 1_000_000.0
        val maximum = minimum * price.maximumMultiplier
        return if (minimum.isFinite() && maximum.isFinite()) minimum to maximum else null
    }
}

@Dao
internal interface AssistantUsageDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insert(rows: List<AssistantUsageEntity>)

    @Query(SUMMARY_QUERY)
    fun summaries(): List<AssistantUsageSummary>

    @Query(SUMMARY_QUERY)
    fun observe(): Flow<List<AssistantUsageSummary>>

    @Query(DAILY_QUERY)
    fun observeDaily(sinceMs: Long): Flow<List<AssistantUsageSummary>>

    companion object {
        const val SUMMARY_COLUMNS = "SELECT providerId, MAX(providerName) AS providerName, modelId, MAX(modelName) AS modelName, " +
            "COUNT(*) AS replies, COUNT(input) AS measuredReplies, SUM(input) AS input, SUM(output) AS output, " +
            "SUM(cached) AS cached, SUM(cacheWrite) AS cacheWrite, SUM(reasoning) AS reasoning, " +
            "MIN(atMs) AS firstUsedAtMs, MAX(atMs) AS lastUsedAtMs "
        const val SUMMARY_QUERY = SUMMARY_COLUMNS + "FROM assistant_usage GROUP BY providerId, modelId ORDER BY providerName, modelName"
        const val DAILY_QUERY = SUMMARY_COLUMNS + "FROM assistant_usage WHERE atMs >= :sinceMs " +
            "GROUP BY providerId, modelId, date(atMs / 1000, 'unixepoch', 'localtime') ORDER BY MIN(atMs)"
    }
}

data class AssistantUsageEntry(
    val requestId: String,
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val modelName: String,
    val atMs: Long,
    val usage: AssistantTokenUsage?,
)

/** Completed replies only, independent of chat deletion; no prompts, API keys or attachments. */
class AssistantUsageRepository internal constructor(
    private val database: VeyarcDatabase,
    private val ownsDatabase: Boolean = true,
) {
    constructor(context: Context) : this(VeyarcDatabase.shared(context), ownsDatabase = false)

    @Volatile
    private var closed = false
    private val db: VeyarcDatabase
        get() {
            check(!closed) { "Assistant usage repository is closed" }
            return database
        }

    fun record(requestId: String, providerId: String, providerName: String, modelId: String, modelName: String, atMs: Long, usage: AssistantTokenUsage?) {
        val entity = toEntity(AssistantUsageEntry(requestId, providerId, providerName, modelId, modelName, atMs, usage))
        db.assistantUsageDao().insert(listOf(entity))
    }

    fun recordAll(entries: List<AssistantUsageEntry>) {
        if (entries.isEmpty()) return
        val entities = entries.map(::toEntity)
        val database = db
        database.runInTransaction {
            val dao = database.assistantUsageDao()
            entities.chunked(BATCH_SIZE).forEach(dao::insert)
        }
    }

    fun summaries(): List<AssistantUsageSummary> = db.assistantUsageDao().summaries()
    fun observe(): Flow<List<AssistantUsageSummary>> = db.assistantUsageDao().observe()
    fun observeDaily(sinceMs: Long): Flow<List<AssistantUsageSummary>> = db.assistantUsageDao().observeDaily(sinceMs)
    fun close() {
        if (!closed) {
            closed = true
            if (ownsDatabase) database.close()
        }
    }

    private fun toEntity(entry: AssistantUsageEntry): AssistantUsageEntity {
        entry.usage?.validate()
        require(entry.requestId.isNotBlank() && entry.requestId.length <= 128 && entry.providerId.isNotBlank() && entry.modelId.isNotBlank())
        return AssistantUsageEntity(
            entry.requestId,
            entry.providerId,
            entry.providerName,
            entry.modelId,
            entry.modelName,
            entry.atMs,
            entry.usage?.input,
            entry.usage?.output,
            entry.usage?.cached,
            entry.usage?.cacheWrite,
            entry.usage?.reasoning,
        )
    }

    private companion object {
        const val BATCH_SIZE = 500
    }
}
