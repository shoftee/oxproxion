package io.github.stardomains3.oxproxion

import io.github.stardomains3.oxproxion.SharedPreferencesHelper.Companion.LAN_PROVIDER_LLAMA_CPP
import io.github.stardomains3.oxproxion.SharedPreferencesHelper.Companion.LAN_PROVIDER_MLX_LM
import io.github.stardomains3.oxproxion.SharedPreferencesHelper.Companion.LAN_PROVIDER_NATIV
import io.github.stardomains3.oxproxion.SharedPreferencesHelper.Companion.LAN_PROVIDER_OLLAMA
import io.github.stardomains3.oxproxion.SharedPreferencesHelper.Companion.LAN_PROVIDER_OMLX
import io.github.stardomains3.oxproxion.SharedPreferencesHelper.Companion.LAN_PROVIDER_SPLASH
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

// Everything that decides the body of a chat completion request, with no Android in it, so the
// bodies can be compared with recorded ones in a unit test.

/** Where a chat completion goes. The two kinds of server take different extra request fields. */
sealed interface ChatBackend {
    /** A self-hosted OpenAI-compatible server; [provider] is one of the LAN_PROVIDER_ constants. */
    data class Lan(val provider: String) : ChatBackend

    data class OpenRouter(
        val reasoningExclude: Boolean,
        val reasoningMaxTokens: Int?,
        /** Null when web search is off. */
        val webSearch: WebSearchSettings?,
        val transforms: Boolean,
    ) : ChatBackend
}

data class WebSearchSettings(val engine: String, val maxResults: Int, val contextSize: String)

data class ReasoningSettings(
    /** The reasoning switch in the chat. */
    val enabled: Boolean,
    val modelCanReason: Boolean,
    /** Off: the stored effort and the other advanced options are ignored. */
    val advanced: Boolean,
    /** The stored effort: "default", "none", "minimal", "low", "medium", "high", "xhigh" or "max". */
    val effort: String,
    /** The efforts the model advertises; empty when that is not known. */
    val modelEfforts: List<String>,
)

/** Sampling parameters as the user typed them; null for one that is switched off. */
data class InferenceSettings(
    val temperature: String? = null,
    val topP: String? = null,
    val topK: Int? = null,
    val minP: String? = null,
    val repetitionPenalty: String? = null,
    val presencePenalty: String? = null,
)

data class ChatRequestSettings(
    /** The limit as the user typed it; null when the limit is switched off. */
    val maxTokens: String?,
    /** Null when tools are switched off. */
    val tools: List<Tool>?,
    val inference: InferenceSettings,
    val reasoning: ReasoningSettings,
)

private const val DEFAULT_MAX_TOKENS = 12000

/** A limit that is switched on but is not a number falls back to the default rather than to none. */
fun parseMaxTokens(raw: String?): Int? = raw?.let { it.toIntOrNull() ?: DEFAULT_MAX_TOKENS }

fun buildChatRequest(
    model: String,
    messages: List<FlexibleMessage>,
    stream: Boolean,
    settings: ChatRequestSettings,
    backend: ChatBackend,
): ChatRequest {
    val common = ChatRequest(
        model = model,
        messages = messages.sanitizedForApi(),
        stream = stream,
        max_tokens = parseMaxTokens(settings.maxTokens),
        tools = settings.tools,
        toolChoice = if (settings.tools != null) "auto" else null,
        temperature = settings.inference.temperature?.toDoubleOrNull(),
        topP = settings.inference.topP?.toDoubleOrNull(),
        topK = settings.inference.topK,
        minP = settings.inference.minP?.toDoubleOrNull(),
        repetitionPenalty = settings.inference.repetitionPenalty?.toDoubleOrNull(),
        presencePenalty = settings.inference.presencePenalty?.toDoubleOrNull(),
    )
    return when (backend) {
        is ChatBackend.Lan -> {
            val fields = lanReasoningFields(backend.provider, settings.reasoning)
            common.copy(
                reasoningEffort = fields.reasoningEffort,
                enableThinking = fields.enableThinking,
                chatTemplateKwargs = fields.chatTemplateKwargs,
            )
        }

        is ChatBackend.OpenRouter -> common.copy(
            reasoning = openRouterReasoning(settings.reasoning, backend),
            transforms = if (backend.transforms) listOf("middle-out") else null,
            plugins = backend.webSearch?.let { search ->
                listOf(
                    Plugin(
                        id = "web",
                        engine = search.engine.takeIf { it != "default" },
                        maxResults = search.maxResults,
                    )
                )
            },
            webSearchOptions = backend.webSearch?.let { WebSearchOptions(searchContextSize = it.contextSize) },
            // Audio arrives as deltas, so only a streamed request can ask for it.
            modalities = if (stream && isLyriaModel(model)) listOf("text", "audio") else null,
        )
    }
}

fun isLyriaModel(model: String): Boolean = model.contains("google/lyria", ignoreCase = true)

fun openRouterReasoning(reasoning: ReasoningSettings, backend: ChatBackend.OpenRouter): Reasoning? = when {
    !reasoning.modelCanReason -> null
    !reasoning.enabled -> Reasoning(enabled = false, exclude = true)
    !reasoning.advanced -> Reasoning(enabled = true, exclude = false)
    else -> {
        // A token budget and an effort are alternatives; the budget wins when it is set.
        val maxTokens = backend.reasoningMaxTokens?.takeIf { it > 0 }
        Reasoning(
            enabled = true,
            exclude = backend.reasoningExclude,
            effort = if (maxTokens == null) openRouterEffort(reasoning) else null,
            max_tokens = maxTokens,
        )
    }
}

/** The effort to send to OpenRouter, or null to leave the choice to the provider. */
private fun openRouterEffort(reasoning: ReasoningSettings): String? = when {
    reasoning.effort == "default" -> null
    // Nothing known about the model (custom model, old catalogue): OpenRouter maps the effort itself.
    reasoning.modelEfforts.isEmpty() -> reasoning.effort
    reasoning.effort in reasoning.modelEfforts -> reasoning.effort
    else -> null
}

/** The three places a LAN server may read the reasoning setting from. Null fields are not sent. */
data class LanReasoningFields(
    val reasoningEffort: String?,
    val enableThinking: Boolean?,
    val chatTemplateKwargs: Map<String, JsonElement>?,
)

/** Most servers know only low, medium and high. */
fun mapLanEffort(effort: String): String = when (effort) {
    "minimal" -> "low"
    "max", "xhigh" -> "high"
    else -> effort
}

fun lanReasoningFields(provider: String, reasoning: ReasoningSettings): LanReasoningFields {
    val effort = if (reasoning.advanced) reasoning.effort else "default"
    // The effort "none" switches thinking off just as the reasoning switch does.
    val thinkingOff = !reasoning.enabled || effort == "none"
    val concreteEffort = effort.takeIf { !thinkingOff && it != "default" }
    val supported = reasoning.modelEfforts

    // oMLX takes the exact level when the model advertises it, so xhigh and max reach models that
    // have them. A model saved before the levels were recorded gets the mapped one.
    val omlxEffort = concreteEffort?.takeIf { provider == LAN_PROVIDER_OMLX }?.let {
        when {
            supported.isEmpty() -> mapLanEffort(it)
            it in supported -> it
            it == "minimal" && "low" in supported -> "low"
            // Not offered by this model: the server's default applies, as the settings screen shows.
            else -> null
        }
    }

    val readsTemplateKwargs =
        provider == LAN_PROVIDER_LLAMA_CPP || provider == LAN_PROVIDER_OMLX || provider == LAN_PROVIDER_MLX_LM
    val chatTemplateKwargs = if (reasoning.modelCanReason && readsTemplateKwargs) {
        buildMap<String, JsonElement> {
            put("enable_thinking", JsonPrimitive(!thinkingOff))
            // The oMLX template reads reasoning_effort from the kwargs, and "none" is its own value
            // for no thinking. Sending it here works whether or not the server maps enable_thinking.
            if (provider == LAN_PROVIDER_OMLX) {
                when {
                    thinkingOff -> put("reasoning_effort", JsonPrimitive("none"))
                    omlxEffort != null -> put("reasoning_effort", JsonPrimitive(omlxEffort))
                }
            }
        }
    } else null

    val reasoningEffort = when (provider) {
        // On Ollama's OpenAI-compatible endpoint reasoning_effort is the only thinking control.
        LAN_PROVIDER_OLLAMA -> when {
            thinkingOff -> "none"
            effort == "default" -> "medium"
            else -> mapLanEffort(effort)
        }

        LAN_PROVIDER_SPLASH -> {
            val mapped = when {
                thinkingOff -> "none"
                effort == "default" -> null
                effort == "xhigh" -> "xhigh"
                else -> mapLanEffort(effort)
            }
            mapped?.takeIf { supported.isEmpty() || it in supported }
        }
        // Never "off" at the top level: oMLX merges it into the template, where it raises and the
        // request is retried as "low".
        LAN_PROVIDER_OMLX -> omlxEffort
        LAN_PROVIDER_LLAMA_CPP, LAN_PROVIDER_MLX_LM -> concreteEffort?.let(::mapLanEffort)
        else -> null
    }

    // A top-level boolean for Nativ and oMLX; servers that do not read it ignore it.
    val enableThinking = if (reasoning.modelCanReason &&
        (provider == LAN_PROVIDER_NATIV || provider == LAN_PROVIDER_OMLX)
    ) {
        !thinkingOff
    } else null

    return LanReasoningFields(reasoningEffort, enableThinking, chatTemplateKwargs)
}

/**
 * The history as the API accepts it: blank reasoning is left out, and a tool message that lost
 * its tool_call_id gets it back from the assistant message before it, by position. One that
 * cannot be paired is sent as a user message, because a tool message without an id is rejected.
 */
fun List<FlexibleMessage>.sanitizedForApi(): List<FlexibleMessage> {
    var lastCalls: List<ToolCall>? = null
    var toolIndex = 0
    return map { original ->
        val message = original.copy(
            reasoning = original.reasoning?.takeIf { it.isNotBlank() },
            thinking = original.thinking?.takeIf { it.isNotBlank() },
        )
        when {
            message.role == "assistant" && !message.toolCalls.isNullOrEmpty() -> {
                lastCalls = message.toolCalls
                toolIndex = 0
                message
            }

            message.role == "tool" -> {
                val id = message.toolCallId?.takeIf { it.isNotBlank() }
                    ?: lastCalls?.getOrNull(toolIndex)?.id?.takeIf { it.isNotBlank() }
                toolIndex++
                if (id == null) message.copy(role = "user", toolCallId = null) else message.copy(toolCallId = id)
            }

            else -> {
                lastCalls = null
                message
            }
        }
    }
}
