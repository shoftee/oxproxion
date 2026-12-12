package io.github.stardomains3.oxproxion

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder
import kotlin.coroutines.cancellation.CancellationException

internal object OmlxServer : LanServer("omlx", "oMLX") {
    override val noModelsAdvice get() = "Make sure oMLX is installed and has models pulled."
    override val modelLoading get() = ModelLoading.PER_MODEL
    override val hasWebSearch get() = true
    override val hasAdminKey get() = true

    override fun reasoningFields(reasoning: ReasoningSettings): LanReasoningFields {
        val choice = ReasoningChoice(reasoning)
        val offered = reasoning.modelEfforts
        // The exact level when the model advertises it, so xhigh and max reach models that have
        // them. A model saved before the levels were recorded gets the mapped one.
        val effort = choice.concreteEffort?.let {
            when {
                offered.isEmpty() -> mapLanEffort(it)
                it in offered -> it
                it == "minimal" && "low" in offered -> "low"
                // Not offered by this model: the server's default applies, as the settings screen shows.
                else -> null
            }
        }
        if (!reasoning.modelCanReason) return LanReasoningFields(reasoningEffort = effort)
        return LanReasoningFields(
            // Never "off" at the top level: oMLX merges it into the template, where it raises and the
            // request is retried as "low".
            reasoningEffort = effort,
            enableThinking = !choice.thinkingOff,
            chatTemplateKwargs = buildMap<String, JsonElement> {
                putAll(enableThinkingKwargs(!choice.thinkingOff))
                // The template reads reasoning_effort from the kwargs, and "none" is its own value for
                // no thinking. Sending it here works whether or not the server maps enable_thinking.
                when {
                    choice.thinkingOff -> put("reasoning_effort", JsonPrimitive("none"))
                    effort != null -> put("reasoning_effort", JsonPrimitive(effort))
                }
            },
        )
    }

    override suspend fun listModels(connection: LanConnection): List<LlmModel> {
        val models = try {
            connection.getJson("/v1/models/status").objects("models")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // An unreachable server is for the caller, which may bring the WireGuard tunnel up.
            if (connection.isUnreachable(e)) throw e
            null
        }
        // An older oMLX has no status listing; the plain one tells less but is there.
        return models?.mapNotNull(::parseOmlxModel) ?: connection.openAiModels().mapNotNull(::plainModel)
    }

    override suspend fun loadModel(connection: LanConnection, model: LlmModel): Boolean {
        connection.post("/v1/models/${model.pathSegment()}/load", jsonContentType = true).throwUnlessSuccess("load model")
        return true
    }

    override suspend fun unloadModel(connection: LanConnection, model: LlmModel): Boolean {
        val response = connection.post("/v1/models/${model.pathSegment()}/unload", jsonContentType = true)
        // 400 is "Model not loaded": it already is what was asked for.
        if (response.status.value != 400) response.throwUnlessSuccess("unload model")
        return true
    }

    // A model id can be a repository path, with slashes in it.
    private fun LlmModel.pathSegment(): String = URLEncoder.encode(apiIdentifier, "UTF-8")
}

private val OMLX_NOT_CHAT_MODELS = setOf("embedding", "embeddings", "reranker", "rerank", "tts")
private val OMLX_SPEECH_TO_TEXT = setOf("stt", "asr", "whisper")
private val REASONING_EFFORTS = setOf("none", "minimal", "low", "medium", "high", "xhigh", "max")

/** One entry of oMLX's status listing; null for a model that is hidden or cannot be chatted with. */
internal fun parseOmlxModel(entry: JsonObject): LlmModel? {
    val id = entry.string("id") ?: return null
    val modelType = entry.string("model_type")?.lowercase().orEmpty()
    val engineType = entry.string("engine_type")?.lowercase().orEmpty()
    // Hidden models, the draft models of speculative decoding, and models that do not chat.
    if (entry.boolean("is_hidden") == true || entry.boolean("is_helper") == true ||
        modelType in OMLX_NOT_CHAT_MODELS || engineType in OMLX_NOT_CHAT_MODELS
    ) return null

    val levels = (entry.lowercaseStrings("reasoning_levels")?.takeIf { it.isNotEmpty() }
        ?: entry.lowercaseStrings("reasoning_efforts")).orEmpty()
    return LlmModel(
        displayName = id.substringAfterLast("/"),
        apiIdentifier = id,
        isVisionCapable = modelType == "vlm" || engineType == "vlm",
        isReasoningCapable = entry.boolean("thinking_default") == true || levels.any { it != "off" && it != "none" },
        isTranscription = entry.boolean("realtime_stt") == true ||
            modelType in OMLX_SPEECH_TO_TEXT || engineType in OMLX_SPEECH_TO_TEXT,
        // oMLX says "off" where the app says "none". "on" is what Default already means.
        reasoningEfforts = levels.map { if (it == "off") "none" else it }.filter { it in REASONING_EFFORTS }.distinct(),
        created = nowSeconds(),
        isLoaded = entry.boolean("loaded") == true,
    )
}
