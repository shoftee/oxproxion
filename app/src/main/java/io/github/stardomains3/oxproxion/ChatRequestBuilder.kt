package io.github.stardomains3.oxproxion

import kotlinx.serialization.json.JsonElement

// Everything that decides the body of a chat completion request, with no Android in it, so the
// bodies can be compared with recorded ones in a unit test.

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

internal fun buildChatRequest(
    model: String,
    messages: List<FlexibleMessage>,
    stream: Boolean,
    settings: ChatRequestSettings,
    server: LanServer,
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
    val fields = server.reasoningFields(settings.reasoning)
    return common.copy(
        reasoningEffort = fields.reasoningEffort,
        enableThinking = fields.enableThinking,
        chatTemplateKwargs = fields.chatTemplateKwargs,
    )
}

/** The three places a LAN server may read the reasoning setting from. Null fields are not sent. */
data class LanReasoningFields(
    val reasoningEffort: String? = null,
    val enableThinking: Boolean? = null,
    val chatTemplateKwargs: Map<String, JsonElement>? = null,
)

/** Most servers know only low, medium and high. */
fun mapLanEffort(effort: String): String = when (effort) {
    "minimal" -> "low"
    "max", "xhigh" -> "high"
    else -> effort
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
