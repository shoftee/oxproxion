package io.github.stardomains3.oxproxion

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LanServerTest {

    private fun entry(json: String) = Json.decodeFromString<JsonObject>(json)

    // The ids are what users have stored: a changed one would silently switch them to Ollama.
    @Test
    fun `the ids are the ones that settings have stored`() {
        assertEquals(
            listOf("ollama", "lm_studio", "llama_cpp", "mlx_lm", "hermes_agent", "omlx", "nativ", "splash"),
            LanServer.all.map { it.id }
        )
    }

    @Test
    fun `an id that is missing or unknown means Ollama`() {
        assertSame(OmlxServer, LanServer.byId("omlx"))
        assertSame(OllamaServer, LanServer.byId(null))
        assertSame(OllamaServer, LanServer.byId("something_else"))
    }

    @Test
    fun `only the servers that can do it offer loading, web search and an admin key`() {
        assertEquals(
            mapOf("llama_cpp" to ModelLoading.PER_MODEL, "omlx" to ModelLoading.PER_MODEL, "nativ" to ModelLoading.SWAP),
            LanServer.all.filter { it.modelLoading != ModelLoading.NONE }.associate { it.id to it.modelLoading }
        )
        assertEquals(listOf("omlx"), LanServer.all.filter { it.hasWebSearch }.map { it.id })
        assertEquals(listOf("omlx"), LanServer.all.filter { it.hasAdminKey }.map { it.id })
    }

    @Test
    fun `the texts of the model list name the server`() {
        assertEquals("llama.cpp Models", LlamaCppServer.modelsTitle)
        assertEquals("Hermes Agent Model", HermesAgentServer.modelsTitle)
        assertEquals(
            "No Ollama models found.\nMake sure Ollama is installed and has models pulled.",
            OllamaServer.noModelsMessage
        )
        assertEquals(
            "No Splash models found.\nMake sure the Splash server is running and has models loaded.",
            SplashServer.noModelsMessage
        )
    }

    @Test
    fun `a model known only by its id gets it as its name`() {
        val model = plainModel(entry("""{"id":"qwen3:8b","object":"model"}"""))!!
        assertEquals("qwen3:8b", model.displayName)
        assertEquals("qwen3:8b", model.apiIdentifier)
        assertFalse(model.isReasoningCapable)
        assertNull(plainModel(entry("""{"object":"model"}""")))
        assertNull(plainModel(entry("""{"id":null}""")))
    }

    @Test
    fun `Ollama models are listed by name`() {
        val models = parseOllamaModels(
            entry("""{"models":[{"name":"llama3:latest","size":4661224676},{"size":1},"stray"]}""")
        )
        assertEquals(listOf("llama3:latest"), models.map { it.apiIdentifier })
        assertEquals(emptyList<LlmModel>(), parseOllamaModels(entry("""{"data":[]}""")))
    }

    @Test
    fun `llama_cpp shows the status of a model and reads from it whether the model is loaded`() {
        val loaded = parseLlamaCppModel(entry("""{"id":"gemma","status":{"value":"loaded"}}"""))!!
        assertEquals("gemma - loaded", loaded.displayName)
        assertEquals("gemma", loaded.apiIdentifier)
        assertTrue(loaded.isLoaded)

        assertFalse(parseLlamaCppModel(entry("""{"id":"gemma","status":{"value":"unloaded"}}"""))!!.isLoaded)
        assertFalse(parseLlamaCppModel(entry("""{"id":"gemma","status":{"value":"loading"}}"""))!!.isLoaded)

        val single = parseLlamaCppModel(entry("""{"id":"gemma"}"""))!!
        assertEquals("gemma", single.displayName)
        assertFalse(single.isLoaded)
    }

    @Test
    fun `Nativ models are named by the last part of their path`() {
        val model = parseNativModel(entry("""{"id":"/Users/me/models/mlx-community/gemma-4","loaded":true}"""))!!
        assertEquals("gemma-4", model.displayName)
        assertEquals("/Users/me/models/mlx-community/gemma-4", model.apiIdentifier)
        assertTrue(model.isLoaded)
        assertFalse(parseNativModel(entry("""{"id":"gemma-4"}"""))!!.isLoaded)
    }

    @Test
    fun `oMLX leaves out models that are hidden or do not chat`() {
        assertNull(parseOmlxModel(entry("""{"id":"a","is_hidden":true}""")))
        assertNull(parseOmlxModel(entry("""{"id":"a","is_helper":true}""")))
        assertNull(parseOmlxModel(entry("""{"id":"a","model_type":"Embedding"}""")))
        assertNull(parseOmlxModel(entry("""{"id":"a","engine_type":"tts"}""")))
        assertNull(parseOmlxModel(entry("""{"model_type":"llm"}""")))
    }

    @Test
    fun `oMLX models carry what the server says they can do`() {
        val model = parseOmlxModel(
            entry(
                """{"id":"mlx-community/Qwen4-35B","model_type":"vlm","loaded":true,
                   "reasoning_levels":["Off","on","low","high","XHIGH","turbo"]}"""
            )
        )!!
        assertEquals("Qwen4-35B", model.displayName)
        assertTrue(model.isVisionCapable)
        assertTrue(model.isReasoningCapable)
        assertTrue(model.isLoaded)
        assertFalse(model.isTranscription)
        // "off" becomes "none"; "on" and levels the app does not know are dropped.
        assertEquals(listOf("none", "low", "high", "xhigh"), model.reasoningEfforts)

        val older = parseOmlxModel(entry("""{"id":"a","reasoning_levels":[],"reasoning_efforts":["low","high"]}"""))!!
        assertEquals(listOf("low", "high"), older.reasoningEfforts)

        val thinksByDefault = parseOmlxModel(entry("""{"id":"a","thinking_default":true}"""))!!
        assertTrue(thinksByDefault.isReasoningCapable)
        assertEquals(emptyList<String>(), thinksByDefault.reasoningEfforts)

        assertFalse(parseOmlxModel(entry("""{"id":"a","reasoning_levels":["off"]}"""))!!.isReasoningCapable)
        assertTrue(parseOmlxModel(entry("""{"id":"a","engine_type":"whisper"}"""))!!.isTranscription)
        assertTrue(parseOmlxModel(entry("""{"id":"a","realtime_stt":true}"""))!!.isTranscription)
    }

    @Test
    fun `Splash models offer none in front of the efforts they list`() {
        val model = parseSplashModel(
            entry(
                """{"id":"org/flint-2","created":1765500000,"input_modalities":["text","Image"],
                   "reasoning":{"thinks":true,"efforts":["Low","high"],"default":"High"}}"""
            )
        )!!
        assertEquals("flint-2", model.displayName)
        assertEquals(1765500000L, model.created)
        assertTrue(model.isVisionCapable)
        assertTrue(model.isReasoningCapable)
        assertEquals(listOf("none", "low", "high"), model.reasoningEfforts)
        assertEquals("high", model.reasoningDefaultEffort)
    }

    @Test
    fun `a Splash model reasons when it says so, lists efforts, or leaves the decision to itself`() {
        fun reasons(reasoning: String) = parseSplashModel(entry("""{"id":"a","reasoning":$reasoning}"""))!!.isReasoningCapable
        assertTrue(reasons("""{"thinks":true}"""))
        assertTrue(reasons("""{"thinks":false,"efforts":["low"]}"""))
        assertTrue(reasons("""{"thinks":null}"""))
        assertFalse(reasons("""{"thinks":false}"""))
        assertFalse(reasons("""{}"""))

        val plain = parseSplashModel(entry("""{"id":"a","vision":true}"""))!!
        assertFalse(plain.isReasoningCapable)
        assertTrue(plain.isVisionCapable)
        assertEquals(emptyList<String>(), plain.reasoningEfforts)
    }

    private fun thinkingOff(canReason: Boolean) = ReasoningSettings(
        enabled = false, modelCanReason = canReason, advanced = false, effort = "high", modelEfforts = emptyList(),
    )

    // What the utility calls (chat title, AI Fix, Correct Text) send to keep a model from thinking.
    @Test
    fun `thinking is switched off in the way each server understands`() {
        val off = mapOf("enable_thinking" to JsonPrimitive(false))
        assertEquals(LanReasoningFields(reasoningEffort = "none"), OllamaServer.reasoningFields(thinkingOff(true)))
        assertEquals(LanReasoningFields(reasoningEffort = "none"), SplashServer.reasoningFields(thinkingOff(true)))
        assertEquals(LanReasoningFields(chatTemplateKwargs = off), LlamaCppServer.reasoningFields(thinkingOff(true)))
        assertEquals(LanReasoningFields(chatTemplateKwargs = off), MlxLmServer.reasoningFields(thinkingOff(true)))
        assertEquals(LanReasoningFields(enableThinking = false), NativServer.reasoningFields(thinkingOff(true)))
        assertEquals(LanReasoningFields(), LmStudioServer.reasoningFields(thinkingOff(true)))
        assertEquals(LanReasoningFields(), HermesAgentServer.reasoningFields(thinkingOff(true)))
        assertEquals(
            LanReasoningFields(
                enableThinking = false,
                chatTemplateKwargs = off + ("reasoning_effort" to JsonPrimitive("none")),
            ),
            OmlxServer.reasoningFields(thinkingOff(true))
        )
    }

    @Test
    fun `a model that cannot reason gets no thinking switch`() {
        for (server in listOf(LlamaCppServer, MlxLmServer, NativServer, OmlxServer, LmStudioServer, HermesAgentServer)) {
            assertEquals(server.id, LanReasoningFields(), server.reasoningFields(thinkingOff(false)))
        }
    }
}
