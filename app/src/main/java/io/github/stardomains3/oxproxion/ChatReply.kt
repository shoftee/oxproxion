package io.github.stardomains3.oxproxion

import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Turning what a chat completion sends back into one reply, with no Android and no network in
// it: the same code reads a streamed reply and a whole one, from a LAN server or from OpenRouter.

/** One complete answer of the model, however it arrived. */
data class ChatReply(
    val content: String,
    val reasoning: String,
    val toolCalls: List<ToolCall> = emptyList(),
    val annotations: List<Annotation> = emptyList(),
    /** Generated images as data URLs. */
    val imageUrls: List<String> = emptyList(),
    val finishReason: String? = null,
    /** What the server reported in place of, or in the middle of, an answer. */
    val error: String? = null,
    /** Generated audio, base64; empty when there is none. */
    val audio: String = "",
) {
    /** Why this reply is to be reported as an error rather than shown; null for a usable reply. */
    val failure: String?
        get() = error ?: when (finishReason) {
            "error" -> "**Error:** The model encountered an error while generating the response. Please try again."
            "content_filter" ->
                "**Error:** The response was filtered due to content policies. Please rephrase your query."

            else -> null
        }

    val truncated: Boolean get() = finishReason == "length"
}

private fun newToolCallId() = "call_${UUID.randomUUID()}"

/** Some servers leave tool call ids out, and the tool results need one to refer to. */
private fun List<ToolCall>.withIds(newId: () -> String): List<ToolCall> =
    map { if (it.id.isBlank()) it.copy(id = newId()) else it }

/** The reply in a response that arrived whole. */
fun ChatResponse.toReply(newId: () -> String = ::newToolCallId): ChatReply {
    val choice = choices.firstOrNull() ?: throw IllegalStateException("No message")
    val message = choice.message
    return ChatReply(
        content = message.content.orEmpty(),
        reasoning = message.reasoningText(),
        toolCalls = message.toolCalls.orEmpty().withIds(newId),
        annotations = message.annotations.orEmpty(),
        imageUrls = message.images.orEmpty().map { it.image_url.url },
        finishReason = choice.finish_reason,
        error = choice.error?.let { "(Code: ${it.code}): ${it.message}" },
    )
}

private fun ReasoningDetail.readableText(): String? = when (type) {
    "reasoning.text" -> text
    "reasoning.summary" -> summary
    else -> null
}

private fun MessageResponse.reasoningText(): String =
    reasoning_details?.mapNotNull { it.readableText() }?.joinToString("\n")?.takeIf { it.isNotBlank() }
        ?: thinking
        ?: reasoning
        ?: reasoningContent
        ?: ""

/** The payload of a server-sent `data:` line; null for any other line and for the `[DONE]` marker. */
fun sseData(line: String): String? {
    if (!line.startsWith("data:")) return null
    return line.substring(5).trim().takeIf { it != "[DONE]" }
}

/** What one line of a stream changed. */
enum class StreamStep {
    NOTHING,

    /** There is more content or reasoning to show. */
    TEXT,

    /** As [TEXT], and this was the first content of the reply. */
    FIRST_CONTENT,

    /** The server reported an error; nothing after it counts. */
    FAILED,
}

/** Collects the deltas of one streamed chat completion. Feed it every line, then ask for [reply]. */
class ChatStreamAccumulator(private val json: Json) {
    private val contentText = StringBuilder()
    private val reasoningText = StringBuilder()
    private val audio = StringBuilder()
    private val toolCalls = mutableListOf<ToolCall>()
    private val annotations = mutableListOf<Annotation>()
    private val imageUrls = mutableListOf<String>()
    private var finishReason: String? = null
    private var error: String? = null

    // A server that sends structured details may repeat them as plain reasoning; take one of the two.
    private var usesReasoningDetails = false

    val content: String get() = contentText.toString()
    val reasoning: String get() = reasoningText.toString()

    fun accept(line: String): StreamStep {
        if (error != null) return StreamStep.FAILED
        val data = sseData(line) ?: return StreamStep.NOTHING
        val chunk = try {
            json.decodeFromString<StreamedChatResponse>(data)
        } catch (_: IllegalArgumentException) {
            // A line that is not a chunk (a keep-alive, a truncated write) costs only itself.
            return StreamStep.NOTHING
        }
        chunk.error?.let {
            error = "Code: ${it.code?.contentOrNull ?: "unknown"} - ${it.message ?: "Mid-stream error"}"
            return StreamStep.FAILED
        }
        val choice = chunk.choices.firstOrNull() ?: return StreamStep.NOTHING
        finishReason = choice.finish_reason ?: finishReason
        val delta = choice.delta

        delta.audio?.data?.let(audio::append)
        delta.toolCalls?.forEach(toolCalls::merge)
        delta.annotations?.let(annotations::addAll)
        delta.images?.forEach { imageUrls.add(it.image_url.url) }

        val reasoningChanged = appendReasoning(delta)
        val firstContent = contentText.isEmpty()
        if (!delta.content.isNullOrEmpty()) {
            contentText.append(delta.content)
            return if (firstContent) StreamStep.FIRST_CONTENT else StreamStep.TEXT
        }
        return if (reasoningChanged) StreamStep.TEXT else StreamStep.NOTHING
    }

    private fun appendReasoning(delta: StreamedDelta): Boolean {
        val before = reasoningText.length
        when {
            !delta.reasoning_details.isNullOrEmpty() -> {
                usesReasoningDetails = true
                delta.reasoning_details.forEach { detail -> detail.readableText()?.let(reasoningText::append) }
            }

            usesReasoningDetails -> {}
            !delta.reasoning.isNullOrEmpty() -> reasoningText.append(delta.reasoning)
            // vLLM and the servers that copy it name the field reasoning_content.
            !delta.reasoningContent.isNullOrEmpty() -> reasoningText.append(delta.reasoningContent)
        }
        return reasoningText.length != before
    }

    fun reply(newId: () -> String = ::newToolCallId) = ChatReply(
        content = content,
        reasoning = reasoning,
        toolCalls = toolCalls.withIds(newId),
        annotations = annotations.toList(),
        imageUrls = imageUrls.toList(),
        finishReason = finishReason,
        error = error,
        audio = audio.toString(),
    )
}

/**
 * Adds one streamed fragment of a tool call. The first fragment of a call carries its id and
 * name; the later ones carry more of the arguments and say which call they mean by index.
 */
fun MutableList<ToolCall>.merge(delta: ToolCallChunk) {
    if (delta.index >= size) {
        add(
            ToolCall(
                id = delta.id.orEmpty(),
                type = delta.type ?: "function",
                function = FunctionCall(
                    name = delta.function?.name.orEmpty(),
                    arguments = delta.function?.arguments.orEmpty(),
                ),
            )
        )
    } else {
        val existing = this[delta.index]
        this[delta.index] = existing.copy(
            function = existing.function.copy(
                name = existing.function.name + delta.function?.name.orEmpty(),
                arguments = existing.function.arguments + delta.function?.arguments.orEmpty(),
            )
        )
    }
}

/**
 * Some LAN servers move the reasoning out of the content but leave its closing tag at the
 * start of what remains.
 */
fun stripLeadingThinkClose(content: String): String =
    if (content.trimStart().startsWith("</think>")) content.substringAfter("</think>").trimStart() else content

fun formatCitations(annotations: List<Annotation>?): String {
    if (annotations.isNullOrEmpty()) return ""
    val citations = StringBuilder("\n\n---\n**Citations:**\n\n")
    annotations.forEachIndexed { i, annotation ->
        val citation = annotation.url_citation
        if (annotation.type == "url_citation" && citation != null) {
            val title = if (citation.title.isBlank()) "" else " ${citation.title}"
            val url = if (citation.url.isBlank()) "" else " ${citation.url}"
            citations.append("[${i + 1}]$title$url\n\n")
        }
    }
    return citations.toString()
}

const val NO_RESPONSE_TEXT = "No response received."

/**
 * The chat message for a reply.
 *
 * @param runTools whether the reply's tool calls will be run. If not they are left out, so the
 * history never holds a call without an answer, and the message is the last one of the turn.
 */
fun ChatReply.toMessage(showCitations: Boolean, runTools: Boolean, imageUri: String?): FlexibleMessage {
    val body = content + if (showCitations) formatCitations(annotations) else ""
    val calls = toolCalls.takeIf { runTools && it.isNotEmpty() }
    return FlexibleMessage(
        role = "assistant",
        // An empty message is normal next to tool calls, and a sign of trouble at the end of a turn.
        content = JsonPrimitive(if (calls == null) body.ifBlank { NO_RESPONSE_TEXT } else body),
        toolCalls = calls,
        reasoning = reasoning,
        imageUri = imageUri,
    )
}
