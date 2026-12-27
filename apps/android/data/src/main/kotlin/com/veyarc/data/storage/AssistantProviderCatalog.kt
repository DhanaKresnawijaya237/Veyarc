package com.veyarc.data.storage

import android.content.Context
import android.util.AtomicFile
import com.veyarc.model.WorkflowJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.util.UUID

@Serializable
data class AssistantProvider(val id: String, val name: String, val baseUrl: String, val protocol: AssistantProtocol, val models: List<AssistantModelConfig> = emptyList()) {
    fun connection(id: String = UUID.randomUUID().toString()): AssistantConnection {
        val model = models.firstOrNull() ?: AssistantModelConfig("")
        return AssistantConnection(id, name, baseUrl, protocol, listOf(model), model.id, model.efforts.first(), providerId = this.id)
    }
}

/** Provider endpoint presets and documented defaults; live model lists belong to each connection. */
object AssistantProviderCatalog {
    @Serializable internal data class Directory(val providers: List<AssistantProvider>, val formatVersion: Int = 0, val revision: Long = 0)

    @Serializable internal data class Cache(val version: Int, val models: Map<String, List<AssistantModelConfig>> = emptyMap())
    private const val MAX_BYTES = 4 * 1024 * 1024
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val revisionState = MutableStateFlow(0L)
    val revision = revisionState.asStateFlow()

    @Volatile private var cached = Cache(2)
    private var cacheLoaded = false

    @Volatile private var downloaded: Directory? = null
    private val bundled: Directory by lazy {
        val text = javaClass.getResourceAsStream("/assistant-providers.json")!!.bufferedReader().use { it.readText() }
        json.decodeFromString<Directory>(text).also { directory ->
            val entries = directory.providers
            require(entries.map { it.id }.distinct().size == entries.size)
            entries.forEach { provider -> provider.models.forEach(AssistantModelConfig::validate) }
        }
    }
    val providers: List<AssistantProvider> get() = (downloaded ?: bundled).providers

    private fun key(connection: AssistantConnection) = "${connection.id}|${connection.baseUrlFor(connection.defaultModel)}|${connection.protocolFor(connection.defaultModel)}"
    fun models(connection: AssistantConnection): List<AssistantModelConfig> = (cached.models[key(connection)].orEmpty() + providers.firstOrNull { it.id == connection.catalogProviderId }?.models.orEmpty()).distinctBy { it.id }

    @Synchronized
    fun loadCached(context: Context) {
        if (cacheLoaded) return
        downloaded = runCatching { directoryCache(context).openRead().use { validateDirectory(readBounded(it)) } }
            .getOrNull()?.takeIf { it.revision > bundled.revision }
        // Version 1's shared third-party catalog is deliberately not reused.
        cached = runCatching {
            cache(context).openRead().use { decodeCache(readBounded(it)) }
        }.getOrDefault(Cache(2))
        cacheLoaded = true
        revisionState.value++
    }

    internal fun validateDirectory(bytes: ByteArray): Directory {
        require(bytes.size <= MAX_BYTES)
        val text = bytes.toString(Charsets.UTF_8)
        WorkflowJson.checkNesting(text, 24)
        return json.decodeFromString<Directory>(text).also { candidate ->
            require(candidate.formatVersion == 1 && candidate.revision > 0)
            val trusted = bundled.providers.associateBy { it.id }
            require(candidate.providers.map { it.id }.toSet() == trusted.keys && candidate.providers.size == trusted.size)
            require(candidate.providers.sumOf { it.models.size } <= 12000)
            candidate.providers.forEach { provider ->
                val original = trusted.getValue(provider.id)
                // Catalog data can add models, but must never reroute credentials.
                require(provider.baseUrl == original.baseUrl && provider.protocol == original.protocol && provider.name == original.name)
                require(provider.models.size <= 4096 && provider.models.map { it.id }.distinct().size == provider.models.size)
                provider.models.forEach(AssistantModelConfig::validate)
            }
        }
    }

    @Synchronized
    fun saveDirectory(context: Context, bytes: ByteArray): Boolean {
        val candidate = validateDirectory(bytes)
        loadCached(context)
        if (candidate.revision <= (downloaded ?: bundled).revision) return false
        val file = directoryCache(context)
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
        downloaded = candidate
        revisionState.value++
        return true
    }

    @Synchronized
    fun saveModels(context: Context, connection: AssistantConnection, models: List<AssistantModelConfig>) {
        connection.validate()
        loadCached(context)
        require(models.size <= 4096 && models.map { it.id }.distinct().size == models.size)
        models.forEach(AssistantModelConfig::validate)
        val candidate = Cache(2, models = cached.models + (key(connection) to models))
        val bytes = json.encodeToString(candidate).toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES)
        val file = cache(context)
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
        cached = candidate
        revisionState.value++
    }

    internal fun decodeCache(bytes: ByteArray): Cache {
        require(bytes.size <= MAX_BYTES)
        val text = bytes.toString(Charsets.UTF_8)
        WorkflowJson.checkNesting(text, 24)
        return json.decodeFromString<Cache>(text).also { value ->
            require(value.version == 2)
            value.models.forEach { (key, models) ->
                require(key.length <= 4096 && key.none(Char::isISOControl))
                require(models.size <= 4096 && models.map { it.id }.distinct().size == models.size)
                models.forEach(AssistantModelConfig::validate)
            }
        }
    }

    private fun cache(context: Context) = AtomicFile(File(context.noBackupFilesDir, "assistant/provider-models-v2.json"))
    private fun directoryCache(context: Context) = AtomicFile(File(context.noBackupFilesDir, "assistant/provider-directory-v1.json"))
    private fun readBounded(input: InputStream): ByteArray {
        val bytes = ByteArray(MAX_BYTES + 1)
        var count = 0
        while (count < bytes.size) {
            val read = input.read(bytes, count, bytes.size - count)
            if (read < 0) break
            count += read
        }
        require(count <= MAX_BYTES)
        return bytes.copyOf(count)
    }
}
