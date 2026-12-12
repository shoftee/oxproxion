package io.github.stardomains3.oxproxion

import kotlinx.serialization.json.JsonObject

internal object NativServer : LanServer("nativ", "Nativ") {
    override val noModelsAdvice get() = "Make sure Nativ is installed and has models pulled."
    override val modelLoading get() = ModelLoading.SWAP

    // Nativ reads a top-level boolean.
    override fun reasoningFields(reasoning: ReasoningSettings) = LanReasoningFields(
        enableThinking = (!ReasoningChoice(reasoning).thinkingOff).takeIf { reasoning.modelCanReason },
    )

    override suspend fun listModels(connection: LanConnection) = connection.openAiModels().mapNotNull(::parseNativModel)

    /** Puts [model] in the text slot, in place of the model that was there. */
    override suspend fun loadModel(connection: LanConnection, model: LlmModel): Boolean {
        connection.post("/v1/models/load", mapOf("model" to model.apiIdentifier)).throwUnlessSuccess("load model")
        return true
    }

    /** `/unload` takes no model: it clears every slot, text and speech-to-text alike. */
    override suspend fun unloadAllModels(connection: LanConnection): Boolean {
        connection.post("/unload").throwUnlessSuccess("unload model")
        return true
    }
}

internal fun parseNativModel(entry: JsonObject): LlmModel? {
    val id = entry.string("id") ?: return null
    return LlmModel(
        // An id may be a full path on the server; the last segment is the readable part.
        displayName = id.substringAfterLast("/"),
        apiIdentifier = id,
        isVisionCapable = false,
        created = nowSeconds(),
        isLoaded = entry.boolean("loaded") ?: false,
    )
}
