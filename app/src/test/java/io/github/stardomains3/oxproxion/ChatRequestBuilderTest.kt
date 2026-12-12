package io.github.stardomains3.oxproxion

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** One combination of settings, and through [name] one entry of a recorded-bodies file. */
data class RequestCase(
    val name: String,
    val model: String = "qwen3:8b",
    val lanProvider: String = "llama_cpp",
    val reasoningOn: Boolean = false,
    val modelCanReason: Boolean = false,
    val advanced: Boolean = false,
    val effort: String = "medium",
    val modelEfforts: List<String> = emptyList(),
    val tools: Boolean = false,
    val maxTokensEnabled: Boolean = true,
    val maxTokens: String = "12000",
    val inferenceOn: Boolean = false,
    val temperature: String = "0.7",
    val messages: List<FlexibleMessage> = listOf(FlexibleMessage("user", JsonPrimitive("Hello"))),
) {
    val settings
        get() = ChatRequestSettings(
            maxTokens = maxTokens.takeIf { maxTokensEnabled },
            tools = requestCaseTools.takeIf { tools },
            inference = if (inferenceOn) {
                InferenceSettings(
                    temperature = temperature,
                    topP = REQUEST_CASE_TOP_P,
                    topK = REQUEST_CASE_TOP_K,
                    minP = REQUEST_CASE_MIN_P,
                    repetitionPenalty = REQUEST_CASE_REPETITION_PENALTY,
                    presencePenalty = REQUEST_CASE_PRESENCE_PENALTY,
                )
            } else InferenceSettings(),
            reasoning = ReasoningSettings(
                enabled = reasoningOn,
                modelCanReason = modelCanReason,
                advanced = advanced,
                effort = effort,
                modelEfforts = modelEfforts,
            ),
        )
}

const val REQUEST_CASE_TOP_P = "0.9"
const val REQUEST_CASE_TOP_K = 40
const val REQUEST_CASE_MIN_P = "0.05"
const val REQUEST_CASE_REPETITION_PENALTY = "1.1"
const val REQUEST_CASE_PRESENCE_PENALTY = "0.2"

val requestCaseTools = listOf(
    Tool(
        type = "function",
        function = FunctionTool(
            name = "get_time",
            description = "The current time.",
            parameters = JsonObject(mapOf("type" to JsonPrimitive("object"))),
        ),
    ),
)

/** A history with a finished tool round, blank reasoning, and tool results that lost their ids. */
private val toolRoundHistory = listOf(
    FlexibleMessage("system", JsonPrimitive("Be brief.")),
    FlexibleMessage("user", JsonPrimitive("What time is it?")),
    FlexibleMessage(
        role = "assistant",
        content = JsonPrimitive(""),
        toolCalls = listOf(
            ToolCall("call_1", "function", FunctionCall("get_time", "{}")),
            ToolCall("call_2", "function", FunctionCall("get_time", "{\"zone\":\"UTC\"}")),
        ),
        reasoning = "  ",
        thinking = "",
    ),
    FlexibleMessage("tool", JsonPrimitive("12:00"), toolCallId = "call_1"),
    FlexibleMessage("tool", JsonPrimitive("11:00")),
    FlexibleMessage("assistant", JsonPrimitive("Noon."), reasoning = "The tool said 12:00.", imageUri = "content://x"),
    FlexibleMessage("tool", JsonPrimitive("stray")),
    FlexibleMessage("user", JsonPrimitive("Thanks")),
)

private val lanProviders = listOf("omlx", "llama_cpp", "ollama", "splash", "mlx_lm", "nativ", "lm_studio")
private val efforts = listOf("default", "none", "minimal", "low", "medium", "high", "xhigh", "max")
private val advertisedEfforts = listOf(emptyList(), listOf("low", "medium", "high", "xhigh"))

/** Reasoning off, on without the advanced options, and on with each effort. */
private fun reasoningStates(base: RequestCase): List<RequestCase> = buildList {
    add(base.copy(name = "${base.name} reasoning=off"))
    add(base.copy(name = "${base.name} reasoning=on", reasoningOn = true))
    // The stored effort must not leak into the request while the advanced options are off.
    add(base.copy(name = "${base.name} reasoning=on effort=high-but-not-advanced", reasoningOn = true, effort = "high"))
    for (effort in efforts) {
        val name = "${base.name} reasoning=on effort=$effort"
        add(base.copy(name = name, reasoningOn = true, advanced = true, effort = effort))
    }
    add(base.copy(name = "${base.name} reasoning=off effort=high", advanced = true, effort = "high"))
}

val lanRequestCases: List<RequestCase> = buildList {
    for (provider in lanProviders) for (canReason in listOf(true, false)) for (advertised in advertisedEfforts) {
        val name = "$provider canReason=$canReason advertised=${advertised.joinToString("+").ifEmpty { "unknown" }}"
        addAll(
            reasoningStates(
                RequestCase(
                    name, lanProvider = provider, modelCanReason = canReason, modelEfforts = advertised,
                )
            )
        )
    }
    // oMLX sends the exact level only when the model advertises it.
    for (effort in listOf("minimal", "max")) {
        add(
            RequestCase(
                "omlx advertised=minimal+max effort=$effort", lanProvider = "omlx", reasoningOn = true,
                modelCanReason = true, advanced = true, effort = effort, modelEfforts = listOf("minimal", "max"),
            )
        )
    }
    for (provider in listOf("omlx", "llama_cpp")) {
        val base = RequestCase(provider, lanProvider = provider)
        add(base.copy(name = "$provider tools=on", tools = true))
        add(base.copy(name = "$provider maxTokens=off", maxTokensEnabled = false))
        add(base.copy(name = "$provider maxTokens=4096", maxTokens = "4096"))
        add(base.copy(name = "$provider maxTokens=not-a-number", maxTokens = "lots"))
        add(base.copy(name = "$provider inference=on", inferenceOn = true))
        add(
            base.copy(name = "$provider inference=on temperature=not-a-number", inferenceOn = true, temperature = "hot")
        )
        add(base.copy(name = "$provider tool-round history", tools = true, messages = toolRoundHistory))
    }
}

/** The JSON settings of the HTTP clients, which is what turns a ChatRequest into a body. */
val requestBodyJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

/** A recorded-bodies file: for each case a line with its name and a line with the body. */
fun recordedBodies(cases: List<RequestCase>, body: (RequestCase) -> ChatRequest): String =
    cases.joinToString("") { "# ${it.name}\n${requestBodyJson.encodeToString(ChatRequest.serializer(), body(it))}\n" }

class ChatRequestBuilderTest {

    private fun resource(name: String) = javaClass.getResource("/request-bodies/$name")!!.readText()

    private fun built(cases: List<RequestCase>, stream: Boolean) =
        recordedBodies(cases) {
            buildChatRequest(it.model, it.messages, stream, it.settings, LanServer.byId(it.lanProvider))
        }

    // The files hold the bodies that the request handlers built before they shared this builder.
    // A difference here is a change in what a server receives.
    @Test
    fun `streamed LAN bodies match the recorded ones`() =
        assertEquals(resource("lan-streamed.txt"), built(lanRequestCases, stream = true))

    @Test
    fun `non-streamed LAN bodies match the recorded ones`() =
        assertEquals(resource("lan.txt"), built(lanRequestCases, stream = false))

    @Test
    fun `case names are unique`() {
        assertEquals(lanRequestCases.size, lanRequestCases.distinctBy { it.name }.size)
    }

    @Test
    fun `a max token limit that is off sends none and one that is not a number sends the default`() {
        assertNull(parseMaxTokens(null))
        assertEquals(4096, parseMaxTokens("4096"))
        assertEquals(12000, parseMaxTokens("lots"))
        assertEquals(12000, parseMaxTokens(""))
    }

    @Test
    fun `LAN efforts outside low, medium and high map to the nearest of them`() {
        assertEquals(
            listOf("low", "low", "medium", "high", "high", "high"),
            listOf("minimal", "low", "medium", "high", "xhigh", "max").map(::mapLanEffort)
        )
    }

    private fun reasoning(effort: String, advertised: List<String> = emptyList()) = ReasoningSettings(
        enabled = true, modelCanReason = true, advanced = true, effort = effort, modelEfforts = advertised,
    )

    @Test
    fun `oMLX gets the exact effort when the model advertises it and none at the top level when thinking is off`() {
        val exact = OmlxServer.reasoningFields(reasoning("max", advertised = listOf("low", "max")))
        assertEquals("max", exact.reasoningEffort)
        assertEquals(JsonPrimitive("max"), exact.chatTemplateKwargs?.get("reasoning_effort"))

        val off = OmlxServer.reasoningFields(reasoning("none"))
        assertNull(off.reasoningEffort)
        assertEquals(false, off.enableThinking)
        assertEquals(
            mapOf("enable_thinking" to JsonPrimitive(false), "reasoning_effort" to JsonPrimitive("none")),
            off.chatTemplateKwargs
        )
    }

    @Test
    fun `llama_cpp sends a mapped effort only for a concrete level`() {
        assertEquals("high", LlamaCppServer.reasoningFields(reasoning("xhigh")).reasoningEffort)
        assertNull(LlamaCppServer.reasoningFields(reasoning("default")).reasoningEffort)
        assertNull(LlamaCppServer.reasoningFields(reasoning("none")).reasoningEffort)
        assertEquals(
            mapOf("enable_thinking" to JsonPrimitive(true)),
            LlamaCppServer.reasoningFields(reasoning("xhigh")).chatTemplateKwargs
        )
    }

    @Test
    fun `a tool result without an id takes it from the call in the same position or becomes a user message`() {
        val sanitized = toolRoundHistory.sanitizedForApi()
        assertEquals(listOf("call_1", "call_2"), sanitized.filter { it.role == "tool" }.map { it.toolCallId })
        assertEquals("user", sanitized[6].role)
        assertNull(sanitized[2].reasoning)
        assertNull(sanitized[2].thinking)
        assertEquals("The tool said 12:00.", sanitized[5].reasoning)
    }
}
