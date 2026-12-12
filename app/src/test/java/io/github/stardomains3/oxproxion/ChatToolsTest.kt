package io.github.stardomains3.oxproxion

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatToolsTest {

    private val pretty = Json { prettyPrint = true }

    private fun encode(tools: List<Tool>) = pretty.encodeToString(ListSerializer(Tool.serializer()), tools) + "\n"

    private fun resource(name: String) = javaClass.getResource("/$name")!!.readText()

    // The schemas are prompts: a changed word, order or parameter changes what the model does.
    // The files were written from the tool list as it stood before the tools had a registry.
    @Test
    fun `schemas sent to the model match the recorded ones`() {
        val settings = ServerToolSettings(webFetchEngine = "exa", webFetchMaxUses = 3, timeZoneId = "Europe/Zurich")
        assertEquals(resource("tool-schemas.json"), encode(toolSchemas(settings)))
    }

    @Test
    fun `server tools leave out a fetch limit of zero and a time zone that is not an IANA name`() {
        val settings = ServerToolSettings(webFetchEngine = "openrouter", webFetchMaxUses = 0, timeZoneId = "GMT")
        assertEquals(
            resource("server-tool-schemas-defaults.json"),
            encode(toolSchemas(settings).filter { it.function == null })
        )
    }

    @Test
    fun `every tool has its own name`() {
        val names = toolRegistry.map {
            when (it) {
                is ChatTool -> it.name
                is ServerTool -> it.type
            }
        }
        assertEquals(names, names.distinct())
    }

    private class Environment : ToolEnvironment {
        val toasts = mutableListOf<String>()
        override val context: Context get() = error("not used")
        override val json = Json
        override val searchClients: SearchClients get() = error("not used")
        override val workspaceFiles: WorkspaceFiles get() = error("not used")
        override fun toast(message: String) {
            toasts += message
        }

        override fun toolEvent(message: String) = error("not used")
    }

    private fun tool(
        name: String = "echo",
        decodesArguments: Boolean = true,
        execute: suspend ToolEnvironment.(JsonObject) -> String,
    ) = ChatTool(
        name = name,
        description = "",
        parameters = JsonObject(emptyMap()),
        decodesArguments = decodesArguments,
        failure = { e -> "failed: ${e.message}".also(::toast) },
        execute = execute,
    )

    private fun dispatch(tool: ChatTool, name: String, arguments: String, environment: Environment = Environment()) =
        runBlocking { ToolDispatcher(environment, listOf(tool)).dispatch(name, arguments) }

    @Test
    fun `the tool gets its decoded arguments`() {
        val echo = tool { arguments -> "said ${(arguments["text"] as JsonPrimitive).content}" }
        assertEquals("said hi", dispatch(echo, "echo", """{"text":"hi"}"""))
    }

    @Test
    fun `an unknown name is answered without running anything`() {
        val echo = tool { error("must not run") }
        assertEquals("Error: Unknown tool call", dispatch(echo, "other", "{}"))
    }

    @Test
    fun `arguments that are not a JSON object fail the way the tool says`() {
        val environment = Environment()
        val echo = tool { error("must not run") }
        val result = dispatch(echo, "echo", "[1]", environment)
        assertTrue(result, result.startsWith("failed: "))
        assertEquals(listOf(result), environment.toasts)
    }

    @Test
    fun `an exception from the tool fails the way the tool says`() {
        val broken = tool { throw IllegalStateException("no disk") }
        assertEquals("failed: no disk", dispatch(broken, "echo", "{}"))
    }

    @Test
    fun `a tool without parameters runs whatever the model sent as arguments`() {
        val clock = tool(decodesArguments = false) { "noon" }
        assertEquals("noon", dispatch(clock, "echo", ""))
        assertEquals("noon", dispatch(clock, "echo", "null"))
    }

    @Test
    fun `cancellation is not turned into a result`() {
        val cancelled = CancellationException("stop")
        val stopped = tool { throw cancelled }
        val thrown = assertThrows(CancellationException::class.java) { dispatch(stopped, "echo", "{}") }
        assertSame(cancelled, thrown)
    }

    @Test
    fun `the tools without parameters are the ones that do not decode`() {
        val notDecoding = toolRegistry.filterIsInstance<ChatTool>().filterNot { it.decodesArguments }.map { it.name }
        assertEquals(listOf("get_location", "get_current_datetime"), notDecoding)
    }
}
