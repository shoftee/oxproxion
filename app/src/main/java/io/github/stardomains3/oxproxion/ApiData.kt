package io.github.stardomains3.oxproxion

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Data classes for API requests and responses

@Serializable
data class ChatRequest(
    val model: String,
    val messages: List<FlexibleMessage>,
    val stream: Boolean = false,
    val max_tokens: Int? = null,
    val tools: List<Tool>? = null,
    @SerialName("tool_choice")
    val toolChoice: String? = null,
    val temperature: Double? = null,
    @SerialName("top_p") val topP: Double? = null,
    @SerialName("top_k") val topK: Int? = null,
    @SerialName("min_p") val minP: Double? = null,
    @SerialName("repetition_penalty") val repetitionPenalty: Double? = null,
    @SerialName("presence_penalty") val presencePenalty: Double? = null,
    @SerialName("chat_template_kwargs")
    val chatTemplateKwargs: Map<String, JsonElement>? = null,
    @SerialName("reasoning_effort") val reasoningEffort: String? = null,
    @SerialName("enable_thinking")
    val enableThinking: Boolean? = null,
)




@Serializable
data class FlexibleMessage(
    val role: String,
    val content: JsonElement,
    @SerialName("tool_calls")
    val toolCalls: List<ToolCall>? = null,
    @SerialName("tool_call_id")
    val toolCallId: String? = null,
    val reasoning: String? = null,
    val thinking: String? = null,
    @Transient
    val imageUri: String? = null  // For user/generated images (original Uri.toString())
)






// Response data classes
@Serializable
data class ChatResponse(
    val id: String? = null,
    val provider: String? = null,
    val model: String,
    val `object`: String,
    val created: Long? = null,
    val choices: List<Choice>,
    val usage: UsageResponse? = null,
)

@Serializable
data class Choice(
    val logprobs: Logprobs? = null,
    val finish_reason: String? = null,
    val native_finish_reason: String? = null, // Changed to nullable
    val index: Int,
    val message: MessageResponse,
    val error: ErrorResponse? = null
)
@Serializable
data class ErrorResponse(
    val code: Int,
    val message: String,
    val metadata: Map<String, JsonElement>? = null
)
@Serializable
data class Logprobs(
    val content: List<JsonElement>? = null,
    val refusal: List<JsonElement>? = null
)

@Serializable
data class MessageResponse(
    val content: String? = null,
    val role: String,
    @SerialName("tool_calls")
    val toolCalls: List<ToolCall>? = null,
    val reasoning: String? = null,
    @SerialName("reasoning_content")
    val reasoningContent: String? = null,
    val thinking: String? = null,
    val reasoning_details: List<ReasoningDetail>? = null
)
@Serializable
data class ReasoningDetail(
    val type: String,
    val text: String? = null,  // For reasoning.text
    val summary: String? = null,  // For reasoning.summary
    val data: String? = null,  // For reasoning.encrypted
    val id: String? = null,
    val format: String? = null,
    val index: Int? = null,
    val signature: String? = null
)
@Serializable
data class UsageResponse(
    val prompt_tokens: Int,
    val completion_tokens: Int,
    val total_tokens: Int,
    val cost: Double? = null,
    val is_byok: Boolean? = null,
    // Change this field to be nullable
    val prompt_tokens_details: PromptTokensDetails? = null,
    val cost_details: CostDetails? = null,
    // Also change this field to be nullable as a precaution
    val completion_tokens_details: CompletionTokensDetails? = null
)

@Serializable
data class PromptTokensDetails(
    val cached_tokens: Int = 0
)

@Serializable
data class CostDetails(
    val upstream_inference_cost: Double? = null
)

@Serializable
data class CompletionTokensDetails(
    val reasoning_tokens: Int = 0
)
@Serializable
data class Tool(
    val type: String,
    val function: FunctionTool? = null,
)

@Serializable
data class FunctionTool(
    val name: String,
    val description: String,
    val parameters: JsonObject
)

@Serializable
data class ToolCall(
    val id: String = "",
    val type: String,
    val function: FunctionCall
)

@Serializable
data class FunctionCall(
    val name: String,
    val arguments: String // This is a JSON string
)

@Serializable
data class ToolCallChunk(
    val index: Int,
    val id: String? = null,
    val type: String? = null,
    val function: FunctionCallChunk? = null
)

@Serializable
data class FunctionCallChunk(
    val name: String? = null,
    val arguments: String? = null
)



@Serializable
data class StreamedChatResponse(
    val id: String? = null,
    val model: String? = null,
    val `object`: String? = null,
    val created: Long? = null,
    val choices: List<StreamedChoice> = emptyList(),
    val provider: String? = null,
    val error: ApiError? = null
)


@Serializable
data class ApiError(
    // A string from some providers and a number from others.
    val code: JsonPrimitive? = null,
    val message: String? = null
)

@Serializable
data class StreamedChoice(
    val index: Int,
    val delta: StreamedDelta,
    val finish_reason: String? = null,
    val error: ErrorResponse? = null
)

@Serializable
data class StreamedDelta(
    val role: String? = null,
    val content: String? = null,
    @SerialName("tool_calls")
    val toolCalls: List<ToolCallChunk>? = null,
    @SerialName("reasoning_content")
    val reasoningContent: String? = null,
    val reasoning: String? = null,
    val reasoning_details: List<ReasoningDetail>? = null
)


@Serializable
data class ApiErrorBody(
    val code: Int,
    val message: String,
)

@Serializable
data class ApiErrorResponse(
    val error: ApiErrorBody
)
