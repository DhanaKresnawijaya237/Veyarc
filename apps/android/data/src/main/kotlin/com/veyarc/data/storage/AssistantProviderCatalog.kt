package com.veyarc.data.storage

import android.content.Context
import android.util.AtomicFile
import com.veyarc.model.WorkflowJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.TimeUnit

@Serializable
data class AssistantProvider(val id: String, val name: String, val baseUrl: String, val protocol: AssistantProtocol, val models: List<AssistantModelConfig>) {
    fun connection(id: String = UUID.randomUUID().toString()): AssistantConnection {
        val model = models.first()
        return AssistantConnection(id, name, baseUrl, protocol, models, model.id, model.efforts.first(), providerId = this.id, apiVersion = if (this.id == "azure-openai-responses") "2025-04-01-preview" else null)
    }
}

/** Bundled presets remain available offline; downloads only update model metadata. */
object AssistantProviderCatalog {
    // Increase the resource's revision whenever its model metadata changes.
    @Serializable internal data class Catalog(val providers: List<AssistantProvider>, val revision: Long = 0)
    private const val MAX_BYTES = 4 * 1024 * 1024
    private const val URL = "https://raw.githubusercontent.com/DhanaKresnawijaya237/Veyarc/main/apps/android/data/src/main/resources/assistant-providers.json"
    private val json = Json { ignoreUnknownKeys = true }
    private val bundled by lazy { javaClass.getResourceAsStream("/assistant-providers.json")!!.use { decode(readBounded(it)) } }
    private val revisionState = MutableStateFlow(0L)
    val revision = revisionState.asStateFlow()
    @Volatile private var downloaded: Catalog? = null
    private var cacheLoaded = false
    private val http by lazy {
        OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).connectTimeout(10, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
    }
    val providers: List<AssistantProvider> get() = (downloaded ?: bundled).providers

    @Synchronized
    fun loadCached(context: Context) {
        if (cacheLoaded) return
        val cached = runCatching { cache(context).openRead().use { validateDownload(readBounded(it)) } }.getOrNull()
        if (cached != null && cached.revision > bundled.revision) downloaded = cached
        revisionState.value = (downloaded ?: bundled).revision
        cacheLoaded = true
    }

    /** Explicit public-metadata fetch. No key, chat or workflow is sent. */
    @Synchronized
    fun refresh(context: Context): Boolean {
        loadCached(context)
        val bytes = http.newCall(Request.Builder().url(URL).header("Accept", "application/json, text/plain").header("Accept-Encoding", "identity").build()).execute().use { response ->
            check(response.code == 200)
            require(response.body.contentLength() <= MAX_BYTES)
            readBounded(response.body.byteStream())
        }
        val candidate = validateDownload(bytes)
        if (candidate.revision <= (downloaded ?: bundled).revision) return false
        val file = cache(context)
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
        downloaded = candidate
        revisionState.value = candidate.revision
        return true
    }

    internal fun decode(bytes: ByteArray): Catalog {
        require(bytes.size <= MAX_BYTES)
        val text = bytes.toString(Charsets.UTF_8)
        WorkflowJson.checkNesting(text, 24)
        return json.decodeFromString<Catalog>(text).also { catalog ->
            require(catalog.revision >= 0 && catalog.providers.size in 1..64)
            require(catalog.providers.map { it.id }.distinct().size == catalog.providers.size)
            require(catalog.providers.sumOf { it.models.size } <= 8192)
            catalog.providers.forEach { provider ->
                require(provider.models.size in 1..4096)
                val address = if (provider.id == "azure-openai-responses" && provider.baseUrl.isEmpty()) "https://configured.invalid" else provider.baseUrl
                provider.connection().copy(baseUrl = address.replace("{CLOUDFLARE_ACCOUNT_ID}", "account").replace("{CLOUDFLARE_GATEWAY_ID}", "gateway")).validate()
            }
        }
    }

    internal fun validateDownload(bytes: ByteArray): Catalog = decode(bytes).also { candidate ->
        val trusted = bundled.providers.associateBy { it.id }
        require(candidate.providers.map { it.id }.toSet() == trusted.keys)
        // A model refresh must never reroute an API key to another endpoint or protocol.
        candidate.providers.forEach { provider ->
            val original = trusted.getValue(provider.id)
            require(provider.baseUrl == original.baseUrl && provider.protocol == original.protocol)
        }
    }

    private fun cache(context: Context) = AtomicFile(File(context.noBackupFilesDir, "assistant/provider-catalog.json"))

    private fun readBounded(input: InputStream): ByteArray {
        val buffer = ByteArray(MAX_BYTES + 1)
        var count = 0
        while (count < buffer.size) {
            val next = input.read(buffer, count, buffer.size - count)
            if (next < 0) break
            count += next
        }
        require(count <= MAX_BYTES)
        return buffer.copyOf(count)
    }
    fun models(connection: AssistantConnection): List<AssistantModelConfig> = if (connection.catalogProviderId == null) emptyList() else providers.firstOrNull { it.id == connection.catalogProviderId }?.models.orEmpty()
}
