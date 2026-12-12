package io.github.stardomains3.oxproxion

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What a tool may reach for outside its own arguments. The view model provides it, so the
 * tools depend on these few things and not on the view model.
 */
internal interface ToolEnvironment {
    val context: Context

    /** Decodes the arguments of a tool call, and JSON the model nested inside them. */
    val json: Json
    val searchClients: SearchClients
    val workspaceFiles: WorkspaceFiles

    /** Shows a short message. Tools run off the main thread, so this must be safe from any thread. */
    fun toast(message: String)

    /** Reports a result the chat screen shows on its own, such as where a file was saved. */
    fun toolEvent(message: String)
}

/** One entry in the list of tools the model is offered, in the order it is sent. */
internal sealed interface ToolDefinition

/**
 * A tool the app runs itself: the name the model calls it by, the schema the model sees,
 * and what happens on a call.
 *
 * @param decodesArguments false for a tool without parameters. Models send anything from
 *   `{}` to an empty string for those, and none of it should stop the tool from running.
 * @param failure the text the model gets when the arguments are not a JSON object or
 *   [execute] throws; a tool that tells the user about a failure does that here too.
 */
internal class ChatTool(
    val name: String,
    description: String,
    parameters: JsonObject,
    val decodesArguments: Boolean = true,
    val failure: ToolEnvironment.(Exception) -> String,
    val execute: suspend ToolEnvironment.(JsonObject) -> String,
) : ToolDefinition {
    val schema = Tool(type = "function", function = FunctionTool(name, description, parameters))
}

/** The request-time values the configuration of a server tool is built from. */
internal class ServerToolSettings(
    val webFetchEngine: String,
    val webFetchMaxUses: Int,
    val timeZoneId: String,
)

/** A tool the provider runs. The app only announces it, under its type, with its configuration. */
internal class ServerTool(
    val type: String,
    private val parameters: (ServerToolSettings) -> JsonObject,
) : ToolDefinition {
    fun schema(settings: ServerToolSettings) = Tool(type = type, parameters = parameters(settings))
}

private val webFetchServerTool = ServerTool("openrouter:web_fetch") { settings ->
    buildJsonObject {
        put("engine", settings.webFetchEngine)
        if (settings.webFetchMaxUses > 0) put("max_uses", settings.webFetchMaxUses)
    }
}

private val datetimeServerTool = ServerTool("openrouter:datetime") { settings ->
    buildJsonObject {
        // Only a proper IANA name is sent; without one the server falls back to UTC.
        if (settings.timeZoneId.contains("/")) put("timezone", settings.timeZoneId)
    }
}

/** Every tool, in the order the model sees them. The order is part of the prompt. */
internal val toolRegistry: List<ToolDefinition> = listOf(
    makeFileTool,
    setSoundModeTool,
    webSearchTool,
    openAppTool,
    searchListAppsTool,
    processPlusCodeTool,
    waitTool,
    createFolderTool,
    setTimerTool,
    findNearbyPlacesTool,
    braveNewsTool,
    getLocationTool,
    getCurrentDatetimeTool,
    webFetchServerTool,
    datetimeServerTool,
    startNavigationTool,
    setAlarmTool,
    deleteFilesTool,
    openFileTool,
    braveSearchTool,
    exaSearchTool,
    addCalendarEventTool,
    listOxproxionFilesTool,
    copyFileTool,
    editFileTool,
    readOxproxionFileTool,
)

/** The schemas of [toolRegistry], before the filter for what applies to the current model. */
internal fun toolSchemas(settings: ServerToolSettings): List<Tool> = toolRegistry.map { definition ->
    when (definition) {
        is ChatTool -> definition.schema
        is ServerTool -> definition.schema(settings)
    }
}

/** Runs the tool calls of the model against the tools the app implements. */
internal class ToolDispatcher(
    private val environment: ToolEnvironment,
    tools: List<ChatTool> = toolRegistry.filterIsInstance<ChatTool>(),
) {
    private val toolsByName = tools.associateBy { it.name }

    /** The text to answer the call with. Failures come back as text too, for the model to read. */
    suspend fun dispatch(name: String, arguments: String): String {
        val tool = toolsByName[name] ?: return "Error: Unknown tool call"
        return try {
            val decoded =
                if (tool.decodesArguments) environment.json.decodeFromString<JsonObject>(arguments) else NO_ARGUMENTS
            tool.execute(environment, decoded)
        } catch (e: Exception) {
            e.rethrowIfCancelled()
            tool.failure(environment, e)
        }
    }

    private companion object {
        val NO_ARGUMENTS = JsonObject(emptyMap())
    }
}
