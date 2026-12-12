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
    val lan: Boolean,
    val model: String = if (lan) "qwen3:8b" else "openai/gpt-5-mini",
    val lanProvider: String = "llama_cpp",
    val reasoningOn: Boolean = false,
    val modelCanReason: Boolean = false,
    val advanced: Boolean = false,
    val effort: String = "medium",
    val modelEfforts: List<String> = emptyList(),
    val reasoningExclude: Boolean = false,
    val reasoningMaxTokens: Int? = null,
    val webSearch: Boolean = false,
    val webSearchEngine: String = "default",
    val transforms: Boolean = false,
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

    val backend
        get() = if (lan) ChatBackend.Lan(lanProvider) else ChatBackend.OpenRouter(
            reasoningExclude = reasoningExclude,
            reasoningMaxTokens = reasoningMaxTokens,
            webSearch = WebSearchSettings(webSearchEngine, REQUEST_CASE_MAX_RESULTS, REQUEST_CASE_CONTEXT_SIZE)
                .takeIf { webSearch },
            transforms = transforms,
        )
}

const val REQUEST_CASE_TOP_P = "0.9"
const val REQUEST_CASE_TOP_K = 40
const val REQUEST_CASE_MIN_P = "0.05"
const val REQUEST_CASE_REPETITION_PENALTY = "1.1"
const val REQUEST_CASE_PRESENCE_PENALTY = "0.2"
const val REQUEST_CASE_MAX_RESULTS = 3
const val REQUEST_CASE_CONTEXT_SIZE = "high"

val requestCaseTools = listOf(
    Tool(
        type = "function",
        function = FunctionTool(
            name = "get_time",
            description = "The current time.",
            parameters = JsonObject(mapOf("type" to JsonPrimitive("object"))),
        ),
    ),
    Tool(type = "openrouter:datetime", parameters = JsonObject(mapOf("timezone" to JsonPrimitive("Europe/Zurich")))),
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
                    name, lan = true, lanProvider = provider, modelCanReason = canReason, modelEfforts = advertised,
                )
            )
        )
    }
    // oMLX sends the exact level only when the model advertises it.
    for (effort in listOf("minimal", "max")) {
        add(
            RequestCase(
                "omlx advertised=minimal+max effort=$effort", lan = true, lanProvider = "omlx", reasoningOn = true,
                modelCanReason = true, advanced = true, effort = effort, modelEfforts = listOf("minimal", "max"),
            )
        )
    }
    for (provider in listOf("omlx", "llama_cpp")) {
        val base = RequestCase(provider, lan = true, lanProvider = provider)
        add(base.copy(name = "$provider tools=on", tools = true))
        add(base.copy(name = "$provider maxTokens=off", maxTokensEnabled = false))
        add(base.copy(name = "$provider maxTokens=4096", maxTokens = "4096"))
        add(base.copy(name = "$provider maxTokens=not-a-number", maxTokens = "lots"))
        add(base.copy(name = "$provider inference=on", inferenceOn = true))
        add(
            base.copy(name = "$provider inference=on temperature=not-a-number", inferenceOn = true, temperature = "hot")
        )
        add(base.copy(name = "$provider tool-round history", tools = true, messages = toolRoundHistory))
        // Cloud-only settings must not reach a LAN server.
        add(base.copy(name = "$provider web-search=on transforms=on", webSearch = true, transforms = true))
    }
}

val openRouterRequestCases: List<RequestCase> = buildList {
    for (canReason in listOf(true, false)) for (advertised in advertisedEfforts) {
        for (budget in listOf(null, 0, 2048)) for (exclude in listOf(false, true)) {
            val name = "canReason=$canReason advertised=${advertised.joinToString("+").ifEmpty { "unknown" }} " +
                "budget=$budget exclude=$exclude"
            addAll(
                reasoningStates(
                    RequestCase(
                        name, lan = false, modelCanReason = canReason, modelEfforts = advertised,
                        reasoningMaxTokens = budget, reasoningExclude = exclude,
                    )
                )
            )
        }
    }
    val base = RequestCase("", lan = false)
    for (transforms in listOf(false, true)) for (tools in listOf(false, true)) {
        val suffix = "transforms=$transforms tools=$tools"
        add(base.copy(name = "web-search=off $suffix", transforms = transforms, tools = tools))
        add(base.copy(name = "web-search=on $suffix", webSearch = true, transforms = transforms, tools = tools))
        add(
            base.copy(
                name = "web-search=on engine=exa $suffix", webSearch = true, webSearchEngine = "exa",
                transforms = transforms, tools = tools,
            )
        )
    }
    add(base.copy(name = "maxTokens=off", maxTokensEnabled = false))
    add(base.copy(name = "maxTokens=4096", maxTokens = "4096"))
    add(base.copy(name = "maxTokens=not-a-number", maxTokens = "lots"))
    add(base.copy(name = "inference=on", inferenceOn = true))
    add(base.copy(name = "inference=on temperature=not-a-number", inferenceOn = true, temperature = "hot"))
    add(base.copy(name = "tool-round history", tools = true, messages = toolRoundHistory))
    add(base.copy(name = "lyria", model = "google/lyria-3-pro"))
    add(
        base.copy(
            name = "everything", webSearch = true, webSearchEngine = "exa", transforms = true, tools = true,
            maxTokens = "4096", inferenceOn = true, reasoningOn = true, modelCanReason = true, advanced = true,
            effort = "high", reasoningExclude = true, messages = toolRoundHistory,
        )
    )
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
        recordedBodies(cases) { buildChatRequest(it.model, it.messages, stream, it.settings, it.backend) }

    // The files hold the bodies that the four request handlers built before they shared this
    // builder. A difference here is a change in what a server receives.
    @Test
    fun `streamed LAN bodies match the recorded ones`() =
        assertEquals(resource("lan-streamed.txt"), built(lanRequestCases, stream = true))

    @Test
    fun `non-streamed LAN bodies match the recorded ones`() =
        assertEquals(resource("lan.txt"), built(lanRequestCases, stream = false))

    @Test
    fun `streamed OpenRouter bodies match the recorded ones`() =
        assertEquals(resource("openrouter-streamed.txt"), built(openRouterRequestCases, stream = true))

    @Test
    fun `non-streamed OpenRouter bodies match the recorded ones`() =
        assertEquals(resource("openrouter.txt"), built(openRouterRequestCases, stream = false))

    @Test
    fun `case names are unique`() {
        assertEquals(lanRequestCases.size, lanRequestCases.distinctBy { it.name }.size)
        assertEquals(openRouterRequestCases.size, openRouterRequestCases.distinctBy { it.name }.size)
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
        val exact = lanReasoningFields("omlx", reasoning("max", advertised = listOf("low", "max")))
        assertEquals("max", exact.reasoningEffort)
        assertEquals(JsonPrimitive("max"), exact.chatTemplateKwargs?.get("reasoning_effort"))

        val off = lanReasoningFields("omlx", reasoning("none"))
        assertNull(off.reasoningEffort)
        assertEquals(false, off.enableThinking)
        assertEquals(
            mapOf("enable_thinking" to JsonPrimitive(false), "reasoning_effort" to JsonPrimitive("none")),
            off.chatTemplateKwargs
        )
    }

    @Test
    fun `llama_cpp sends a mapped effort only for a concrete level`() {
        assertEquals("high", lanReasoningFields("llama_cpp", reasoning("xhigh")).reasoningEffort)
        assertNull(lanReasoningFields("llama_cpp", reasoning("default")).reasoningEffort)
        assertNull(lanReasoningFields("llama_cpp", reasoning("none")).reasoningEffort)
        assertEquals(
            mapOf("enable_thinking" to JsonPrimitive(true)),
            lanReasoningFields("llama_cpp", reasoning("xhigh")).chatTemplateKwargs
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
