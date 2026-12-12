package io.github.stardomains3.oxproxion

import io.ktor.client.call.body
import io.ktor.client.statement.HttpResponse
import kotlinx.serialization.json.JsonObject

internal object LlamaCppServer : LanServer("llama_cpp", "llama.cpp") {
    override val modelLoading get() = ModelLoading.PER_MODEL

    override fun reasoningFields(reasoning: ReasoningSettings): LanReasoningFields {
        val choice = ReasoningChoice(reasoning)
        return LanReasoningFields(
            reasoningEffort = choice.concreteEffort?.let(::mapLanEffort),
            chatTemplateKwargs = enableThinkingKwargs(!choice.thinkingOff).takeIf { reasoning.modelCanReason },
        )
    }

    override suspend fun listModels(connection: LanConnection) =
        connection.openAiModels().mapNotNull(::parseLlamaCppModel)

    override suspend fun loadModel(connection: LanConnection, model: LlmModel): Boolean =
        connection.post("/models/load", mapOf("model" to model.apiIdentifier)).succeeded("load model")

    override suspend fun unloadModel(connection: LanConnection, model: LlmModel): Boolean =
        connection.post("/models/unload", mapOf("model" to model.apiIdentifier)).succeeded("unload model")

    /** The server answers 200 either way and says in the body whether it did it. */
    private suspend fun HttpResponse.succeeded(action: String): Boolean {
        throwUnlessSuccess(action)
        val answer = try {
            body<JsonObject>()
        } catch (e: Exception) {
            e.rethrowIfCancelled()
            return false
        }
        return answer.boolean("success") == true
    }
}

/** In router mode each entry carries a status, such as "loaded" or "unloaded". */
internal fun parseLlamaCppModel(entry: JsonObject): LlmModel? {
    val id = entry.string("id") ?: return null
    val status = (entry["status"] as? JsonObject)?.string("value").orEmpty()
    return LlmModel(
        displayName = if (status.isNotEmpty()) "$id - $status" else id,
        apiIdentifier = id,
        isVisionCapable = false,
        created = nowSeconds(),
        isLoaded = status.contains("loaded", ignoreCase = true) && !status.contains("unloaded", ignoreCase = true),
    )
}
