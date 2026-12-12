package io.github.stardomains3.oxproxion

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LlamaCppServerTest {

    private fun models(json: String) = LlamaCppServer.parseModels(Json.decodeFromString<JsonObject>(json))

    @Test
    fun `a model with a status shows it and is loaded only when the status says so`() {
        val [loaded, unloaded, loading] = models(
            """{"data":[{"id":"gemma","status":{"value":"loaded"}},
                        {"id":"qwen","status":{"value":"unloaded"}},
                        {"id":"phi","status":{"value":"loading"}}]}"""
        )
        assertEquals("gemma - loaded", loaded.displayName)
        assertEquals("gemma", loaded.apiIdentifier)
        assertTrue(loaded.isLoaded)
        assertFalse(unloaded.isLoaded)
        assertFalse(loading.isLoaded)
    }

    @Test
    fun `a model without a status is named by its id`() {
        val model = models("""{"object":"list","data":[{"id":"qwen3:8b","object":"model"}]}""").single()
        assertEquals("qwen3:8b", model.displayName)
        assertFalse(model.isLoaded)
        assertFalse(model.isReasoningCapable)
    }

    @Test
    fun `entries that are not models are left out`() {
        assertEquals(
            listOf("a"),
            models("""{"data":[{"id":"a"},{"object":"model"},{"id":null},"stray",7]}""").map { it.apiIdentifier }
        )
        assertEquals(emptyList<LlmModel>(), models("""{"models":[{"id":"a"}]}"""))
        assertEquals(emptyList<LlmModel>(), models("""{"data":"none"}"""))
    }
}
