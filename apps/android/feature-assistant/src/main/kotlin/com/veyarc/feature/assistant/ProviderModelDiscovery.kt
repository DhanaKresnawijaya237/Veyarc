package com.veyarc.feature.assistant

import com.veyarc.data.storage.AssistantCompatibility
import com.veyarc.data.storage.AssistantModelConfig
import com.veyarc.data.storage.AssistantProtocol
import com.veyarc.data.storage.AssistantProviderCatalog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** Only provider-declared metadata or explicitly documented defaults establish capabilities. */
internal object ProviderModelDiscovery {
    data class Page(val models: List<AssistantModelConfig>, val next: String?)

    fun decode(root: JsonObject, protocol: AssistantProtocol, providerId: String?): Page {
        val rows = (root[if (protocol == AssistantProtocol.GOOGLE_GENERATIVE_AI) "models" else "data"] ?: root["result"]) as JsonArray
        require(rows.size <= 4096)
        val defaults = AssistantProviderCatalog.providers.firstOrNull { it.id == providerId }?.models.orEmpty().associateBy { it.id }
        val models = rows.mapNotNull { value ->
            val row = value as JsonObject
            if (row.text("lifecycle") == "retired" || row.flag("active") == false) return@mapNotNull null
            val methods = row.strings("supportedGenerationMethods")
            if (methods != null && "generateContent" !in methods) return@mapNotNull null
            val architecture = row.obj("architecture")
            val outputs = row.strings("output_modalities") ?: architecture?.strings("output_modalities")
            if (outputs != null && "text" !in outputs) return@mapNotNull null
            val id = if (protocol == AssistantProtocol.GOOGLE_GENERATIVE_AI) row.text("name")?.removePrefix("models/") else row.text("id")
            require(!id.isNullOrBlank())
            val seed = defaults[id] ?: AssistantModelConfig(id, efforts = listOf("DEFAULT"), capabilitiesKnown = false)
            val caps = row.obj("capabilities")
            if (caps?.flag("completion_chat") == false) return@mapNotNull null
            val inputs = row.strings("input_modalities") ?: architecture?.strings("input_modalities")
            val vision = inputs?.contains("image") ?: caps?.obj("image_input")?.flag("supported") ?: caps?.flag("vision")
            val levels = row.obj("effort")?.strings("supported_levels")
            val parameters = row.strings("supported_parameters").orEmpty()
            var model = seed.copy(
                name = row.text("display_name") ?: row.text("displayName") ?: row.text("name")?.takeIf { protocol != AssistantProtocol.GOOGLE_GENERATIVE_AI } ?: seed.name,
                vision = vision ?: seed.vision,
                contextWindow = row.number("context_window") ?: row.number("context_length") ?: row.number("max_input_tokens") ?: row.number("inputTokenLimit") ?: seed.contextWindow,
                maxOutputTokens = row.number("max_output_tokens") ?: row.number("max_tokens") ?: row.number("outputTokenLimit") ?: row.obj("top_provider")?.number("max_completion_tokens") ?: seed.maxOutputTokens,
                reasoning = row.flag("thinking") ?: caps?.obj("thinking")?.flag("supported") ?: seed.reasoning,
                jsonOutput = caps?.obj("structured_outputs")?.flag("supported") ?: if (row["supported_parameters"] != null) "response_format" in parameters else seed.jsonOutput,
                capabilitiesKnown = seed.capabilitiesKnown || vision != null,
            )
            if (protocol == AssistantProtocol.DEEPSEEK && levels != null) {
                val efforts = levels.mapNotNull { level -> level.uppercase().takeIf { it in AssistantModelConfig.EFFORTS && it !in listOf("OFF", "DEFAULT") } }.distinct()
                model = model.copy(reasoning = efforts.isNotEmpty(), efforts = listOf("OFF") + efforts, effortValues = efforts.associateWith { it.lowercase() }, capabilitiesKnown = inputs != null)
            }
            if (protocol == AssistantProtocol.ANTHROPIC_MESSAGES && caps != null) {
                val thinking = caps.obj("thinking")
                val types = thinking?.obj("types")
                val adaptive = types?.obj("adaptive")?.flag("supported") == true
                val effort = caps.obj("effort")
                val levelsSupported = listOf("LOW", "MEDIUM", "HIGH", "XHIGH", "MAX").filter { effort?.obj(it.lowercase())?.flag("supported") == true }
                val choices = listOf("DEFAULT") + (if (types?.obj("disabled")?.flag("supported") == true) listOf("OFF") else emptyList()) + if (adaptive) {
                    levelsSupported
                } else if (types?.obj("enabled")?.flag("supported") == true) {
                    listOf("ON")
                } else {
                    emptyList()
                }
                model = model.copy(efforts = choices, effortValues = choices.filter { it != "DEFAULT" }.associateWith { it.lowercase() }, compatibility = AssistantCompatibility(adaptiveThinking = adaptive), reasoning = thinking?.flag("supported") == true)
            }
            model.also(AssistantModelConfig::validate)
        }.distinctBy { it.id }
        val next = when {
            protocol == AssistantProtocol.GOOGLE_GENERATIVE_AI -> root.text("nextPageToken")

            root.flag("has_more") == true -> requireNotNull(root.text("last_id"))

            providerId == "cloudflare-workers-ai" -> root.obj("result_info")?.let { info ->
                val page = info.number("page") ?: 1
                if (page < (info.number("total_pages") ?: page)) (page + 1).toString() else null
            }

            else -> null
        }
        return Page(models, next?.takeIf { it.isNotBlank() })
    }

    private fun JsonObject.obj(name: String) = this[name] as? JsonObject
    private fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.flag(name: String) = (this[name] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.number(name: String) = (this[name] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }
    private fun JsonObject.strings(name: String) = (this[name] as? JsonArray)?.map { (it as JsonPrimitive).content }
}
