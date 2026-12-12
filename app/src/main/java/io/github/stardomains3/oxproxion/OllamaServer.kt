package io.github.stardomains3.oxproxion

import kotlinx.serialization.json.JsonObject

internal object OllamaServer : LanServer("ollama", "Ollama") {
    override val noModelsAdvice get() = "Make sure Ollama is installed and has models pulled."

    // On Ollama's OpenAI-compatible endpoint reasoning_effort is the only thinking control.
    override fun reasoningFields(reasoning: ReasoningSettings): LanReasoningFields {
        val choice = ReasoningChoice(reasoning)
        return LanReasoningFields(
            reasoningEffort = when {
                choice.thinkingOff -> "none"
                choice.effort == "default" -> "medium"
                else -> mapLanEffort(choice.effort)
            }
        )
    }

    // Ollama's own listing, which needs no key.
    override suspend fun listModels(connection: LanConnection) =
        parseOllamaModels(connection.getJson("/api/tags", authorized = false))
}

internal fun parseOllamaModels(body: JsonObject): List<LlmModel> = body.objects("models").orEmpty().mapNotNull { entry ->
    entry.string("name")?.let {
        LlmModel(displayName = it, apiIdentifier = it, isVisionCapable = false, created = nowSeconds())
    }
}
