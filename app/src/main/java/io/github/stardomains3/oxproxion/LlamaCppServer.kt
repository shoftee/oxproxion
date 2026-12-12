package io.github.stardomains3.oxproxion

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlin.time.Duration.Companion.milliseconds

/** The configured server as a request needs it: where it is and how to get in. */
internal class LanConnection(
    /** The base URL, without a trailing path. */
    val endpoint: String,
    /** The value of the Authorization header. */
    val authorization: String,
    val client: HttpClient,
)

/**
 * The Authorization header for the server: the user's key, or a placeholder when there is none,
 * because a server may reject a request without the header.
 */
internal fun SharedPreferencesHelper.lanAuthHeaderValue(): String {
    val key = getLanApiKey().trim().ifBlank { SharedPreferencesHelper.LAN_KEY_PLACEHOLDER }
    return "Bearer $key"
}

private const val LIST_TIMEOUT_MS = 10_000L

/**
 * What the app knows about the server beyond the OpenAI chat API, which has no word on how to
 * switch thinking off or how to load a model. The server is llama.cpp's, or one that answers
 * like it.
 */
internal object LlamaCppServer {

    /** The request fields that carry the reasoning setting. */
    fun reasoningFields(reasoning: ReasoningSettings): LanReasoningFields {
        // The stored effort counts only while the advanced options are on.
        val effort = if (reasoning.advanced) reasoning.effort else "default"
        // The effort "none" switches thinking off just as the reasoning switch does.
        val thinkingOff = !reasoning.enabled || effort == "none"
        return LanReasoningFields(
            reasoningEffort = effort.takeIf { !thinkingOff && it != "default" }?.let(::mapLanEffort),
            // The chat template reads the switch; a model that cannot reason has none to read.
            chatTemplateKwargs = mapOf("enable_thinking" to JsonPrimitive(!thinkingOff)).takeIf { reasoning.modelCanReason },
        )
    }

    /** The server's models by name. A failure is thrown, and so is taking longer than ten seconds. */
    suspend fun fetchModels(connection: LanConnection): List<LlmModel> = withTimeout(LIST_TIMEOUT_MS.milliseconds) {
        withContext(Dispatchers.IO) {
            val response = connection.client.get("${connection.endpoint}/v1/models") {
                timeout { requestTimeoutMillis = LIST_TIMEOUT_MS }
                header("Authorization", connection.authorization)
            }
            if (!response.status.isSuccess()) {
                throw Exception("Server returned ${response.status}: ${response.status.description}")
            }
            parseModels(response.body<JsonObject>()).sortedBy { it.displayName.lowercase() }
        }
    }

    /** Returns whether the server did it. */
    suspend fun loadModel(connection: LanConnection, model: LlmModel): Boolean =
        changeModel(connection, "load", model)

    suspend fun unloadModel(connection: LanConnection, model: LlmModel): Boolean =
        changeModel(connection, "unload", model)

    private suspend fun changeModel(connection: LanConnection, action: String, model: LlmModel): Boolean =
        withContext(Dispatchers.IO) {
            val response = connection.client.post("${connection.endpoint}/models/$action") {
                contentType(ContentType.Application.Json)
                header("Authorization", connection.authorization)
                setBody(mapOf("model" to model.apiIdentifier))
            }
            if (!response.status.isSuccess()) {
                val errorBody = try {
                    response.bodyAsText()
                } catch (e: Exception) {
                    e.rethrowIfCancelled()
                    "Unknown error"
                }
                throw Exception("Failed to $action model: ${response.status} - $errorBody")
            }
            // The server answers 200 either way and says in the body whether it did it.
            val answer = try {
                response.body<JsonObject>()
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                return@withContext false
            }
            (answer["success"] as? JsonPrimitive)?.booleanOrNull == true
        }

    /** The models in the body of `/v1/models`. Entries without an id are left out. */
    fun parseModels(body: JsonObject): List<LlmModel> =
        (body["data"] as? JsonArray).orEmpty().mapNotNull { entry ->
            val model = entry as? JsonObject ?: return@mapNotNull null
            val id = (model["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            // With several models to choose from, each entry carries a status such as "loaded".
            val status = ((model["status"] as? JsonObject)?.get("value") as? JsonPrimitive)?.contentOrNull.orEmpty()
            LlmModel(
                displayName = if (status.isNotEmpty()) "$id - $status" else id,
                apiIdentifier = id,
                isVisionCapable = false,
                created = System.currentTimeMillis() / 1000,
                isLoaded = status.contains("loaded", ignoreCase = true) && !status.contains("unloaded", ignoreCase = true),
            )
        }
}
