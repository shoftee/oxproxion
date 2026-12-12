package io.github.stardomains3.oxproxion

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlin.time.Duration.Companion.milliseconds

/** The configured LAN server as a request needs it: where it is and how to get in. */
internal class LanConnection(
    /** The base URL, without a trailing path. */
    val endpoint: String,
    /** The value of the Authorization header. */
    val authorization: String,
    val client: HttpClient,
    /** Tells a server that cannot be reached from one that answered badly. */
    val isUnreachable: (Throwable) -> Boolean,
)

/** How a server lets the app load its models. */
enum class ModelLoading {
    /** The server decides; the app only lists the models. */
    NONE,

    /** Each model can be loaded and unloaded on its own. */
    PER_MODEL,

    /** Loading a model takes the place of the loaded one, and all of them can be unloaded at once. */
    SWAP,
}

/**
 * One kind of LAN server. All of them speak the OpenAI chat API, and each differs in how it
 * lists its models, in the request fields it reads the reasoning setting from, and in what else
 * it offers. Everything that depends on the kind of server is asked of this type, so that no
 * other code needs to know which kinds there are.
 */
internal abstract class LanServer(
    /** The value stored in the settings. */
    val id: String,
    val name: String,
) {
    open val modelsTitle: String get() = "$name Models"

    /** Shown under "No $name models found." when the server lists nothing. */
    protected open val noModelsAdvice: String get() = "Make sure the $name server is running and has models loaded."
    val noModelsMessage: String get() = "No $name models found.\n$noModelsAdvice"

    open val modelLoading: ModelLoading get() = ModelLoading.NONE

    /** Whether the server searches the web for the model, with a key of its own. */
    open val hasWebSearch: Boolean get() = false

    /** Whether the server has a second, administrative key. */
    open val hasAdminKey: Boolean get() = false

    /** The request fields that carry the reasoning setting to this server. */
    abstract fun reasoningFields(reasoning: ReasoningSettings): LanReasoningFields

    /** The server's models by name. A failure is thrown, and so is taking longer than ten seconds. */
    suspend fun fetchModels(connection: LanConnection): List<LlmModel> =
        withTimeout(LIST_TIMEOUT_MS.milliseconds) {
            withContext(Dispatchers.IO) { listModels(connection).sortedBy { it.displayName.lowercase() } }
        }

    protected abstract suspend fun listModels(connection: LanConnection): List<LlmModel>

    /** Returns whether the server did it. Only for [ModelLoading.PER_MODEL] and [ModelLoading.SWAP]. */
    open suspend fun loadModel(connection: LanConnection, model: LlmModel): Boolean = false

    /** Only for [ModelLoading.PER_MODEL]. */
    open suspend fun unloadModel(connection: LanConnection, model: LlmModel): Boolean = false

    /** Only for [ModelLoading.SWAP]. */
    open suspend fun unloadAllModels(connection: LanConnection): Boolean = false

    companion object {
        /** In the order the settings offer them. */
        val all: List<LanServer> = listOf(
            OllamaServer, LmStudioServer, LlamaCppServer, MlxLmServer, HermesAgentServer, OmlxServer, NativServer,
            SplashServer,
        )

        /** The server for a stored id; Ollama when nothing, or something unknown, is stored. */
        fun byId(id: String?): LanServer = all.find { it.id == id } ?: OllamaServer
    }
}

private const val LIST_TIMEOUT_MS = 10_000L

/** The reasoning setting reduced to what a server is told. */
internal class ReasoningChoice(reasoning: ReasoningSettings) {
    /** "default" while the advanced options are off, whatever effort is stored. */
    val effort: String = if (reasoning.advanced) reasoning.effort else "default"

    // The effort "none" switches thinking off just as the reasoning switch does.
    val thinkingOff: Boolean = !reasoning.enabled || effort == "none"

    /** A level to ask for; null when thinking is off or the level is left to the server. */
    val concreteEffort: String? = effort.takeIf { !thinkingOff && it != "default" }
}

/** `chat_template_kwargs` with the thinking switch, for servers whose chat template reads it. */
internal fun enableThinkingKwargs(thinkingOn: Boolean): Map<String, JsonElement> =
    mapOf("enable_thinking" to JsonPrimitive(thinkingOn))

internal fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
internal fun JsonObject.boolean(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
internal fun JsonObject.objects(key: String): List<JsonObject>? = (this[key] as? JsonArray)?.filterIsInstance<JsonObject>()

/** Lowercase strings of the array under [key], without blanks; null when there is no such array. */
internal fun JsonObject.lowercaseStrings(key: String): List<String>? =
    (this[key] as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.lowercase() }
        ?.filter { it.isNotBlank() }

internal fun nowSeconds(): Long = System.currentTimeMillis() / 1000

/** The body of a GET to [path] on the server. A status other than success is thrown. */
internal suspend fun LanConnection.getJson(path: String, authorized: Boolean = true): JsonObject {
    val response = client.get("$endpoint$path") {
        timeout { requestTimeoutMillis = LIST_TIMEOUT_MS }
        if (authorized) header("Authorization", authorization)
    }
    if (!response.status.isSuccess()) {
        throw Exception("Server returned ${response.status}: ${response.status.description}")
    }
    return response.body<JsonObject>()
}

/** The entries of `/v1/models`, the listing every OpenAI-compatible server has. */
internal suspend fun LanConnection.openAiModels(): List<JsonObject> = getJson("/v1/models").objects("data").orEmpty()

/** A model the server says nothing about but its id. */
internal fun plainModel(entry: JsonObject): LlmModel? = entry.string("id")?.let {
    LlmModel(displayName = it, apiIdentifier = it, isVisionCapable = false, created = nowSeconds())
}

/**
 * POSTs to [path] with the server's key. [body] is sent as JSON; [jsonContentType] declares JSON
 * for a request without a body, which some servers insist on.
 */
internal suspend fun LanConnection.post(
    path: String,
    body: Map<String, String>? = null,
    jsonContentType: Boolean = body != null,
): HttpResponse = withContext(Dispatchers.IO) {
    client.post("$endpoint$path") {
        if (jsonContentType) contentType(ContentType.Application.Json)
        header("Authorization", authorization)
        if (body != null) setBody(body)
    }
}

/** Throws "Failed to [action]" with what the server said, unless the status is a success. */
internal suspend fun HttpResponse.throwUnlessSuccess(action: String) {
    if (status.isSuccess()) return
    val errorBody = try {
        bodyAsText()
    } catch (e: Exception) {
        e.rethrowIfCancelled()
        "Unknown error"
    }
    throw Exception("Failed to $action: $status - $errorBody")
}

/**
 * The Authorization header for the LAN server: the user's key, or a placeholder when there is
 * none, because some servers reject a request without the header.
 */
internal fun SharedPreferencesHelper.lanAuthHeaderValue(): String {
    val key = getLanApiKey().trim().ifBlank { SharedPreferencesHelper.LAN_KEY_PLACEHOLDER }
    return "Bearer $key"
}
