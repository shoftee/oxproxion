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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.URLEncoder
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.milliseconds

/**
 * Bearer value for LAN requests. Real key if the user set one (trimmed);
 * the historical placeholder otherwise. Never null — some LAN servers
 * reject a missing Authorization header outright.
 */
internal fun SharedPreferencesHelper.lanAuthHeaderValue(): String {
    val key = getLanApiKey().trim()
    val effective =
        if (key.isBlank() || key == SharedPreferencesHelper.LAN_KEY_PLACEHOLDER) {
            SharedPreferencesHelper.LAN_KEY_PLACEHOLDER
        } else {
            key
        }
    return "Bearer $effective"
}

/**
 * Lists the models of the configured LAN server and loads or unloads them, for each of the
 * supported providers. It holds no state: results are returned and failures are thrown.
 *
 * [lanClient] is asked for on every request because the view model replaces its client when
 * network settings change. [isLanUnreachable] tells a server that cannot be reached from one
 * that answered badly, so the caller's WireGuard fallback still sees the former.
 */
internal class LanModelsClient(
    private val prefs: SharedPreferencesHelper,
    private val lanClient: () -> HttpClient,
    private val isLanUnreachable: (Throwable) -> Boolean,
) {
    suspend fun fetchModels(provider: String): List<LlmModel> =
        withContext(Dispatchers.IO) {
            when (provider) {
                "llama_cpp" -> fetchLlamaCppModels()
                "lm_studio" -> fetchLmStudioModels()
                "ollama" -> fetchOllamaModels()
                "mlx_lm" -> fetchLmStudioModels()
                "omlx" -> fetchoMLXModels()
                "nativ" -> fetchNativModels()
                "hermes_agent" -> fetchHermesAgentModels()  // Hermes Agent uses OpenAI-compatible API
                "splash" -> fetchSplashModels()
                else -> emptyList()
            }
        }

    /** Providers without a load endpoint report false. */
    suspend fun loadModel(provider: String, model: LlmModel): Boolean = when (provider) {
        "llama_cpp" -> loadLlamaCppModel(model)
        "omlx" -> loadOmlxModel(model)
        else -> false
    }

    suspend fun unloadModel(provider: String, model: LlmModel): Boolean = when (provider) {
        "llama_cpp" -> unloadLlamaCppModel(model)
        "omlx" -> unloadOmlxModel(model)
        else -> false
    }

    private suspend fun fetchLmStudioModels(): List<LlmModel> =
        withTimeout(10000.milliseconds) {  // 10s MAX total
            withContext(Dispatchers.IO) {
                val lanEndpoint = prefs.getLanEndpoint()
                if (lanEndpoint.isNullOrBlank()) {
                    throw IllegalStateException("LAN endpoint not configured. Please set it in settings.")
                }

                try {
                    val response = lanClient().get("$lanEndpoint/v1/models") {
                        timeout { requestTimeoutMillis = 10000 }
                        header("Authorization", prefs.lanAuthHeaderValue())
                    }

                    if (!response.status.isSuccess()) {
                        throw Exception("Server returned ${response.status}: ${response.status.description}")
                    }

                    val responseBody = response.body<JsonObject>()
                    val modelsArray =
                        responseBody["data"]?.jsonArray ?: return@withContext emptyList()

                    modelsArray.mapNotNull { modelJson ->
                        try {
                            val modelObj = modelJson.jsonObject
                            val id =
                                modelObj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null

                            // Try to determine capabilities from model name
                            val isVisionCapable = false
                            val isReasoningCapable = false

                            LlmModel(
                                displayName = id,
                                apiIdentifier = id,
                                isVisionCapable = isVisionCapable,
                                isImageGenerationCapable = false, // LM Studio doesn't typically do image generation
                                isReasoningCapable = isReasoningCapable,
                                created = System.currentTimeMillis() / 1000,
                                isFree = true, // Local models are always free
                                isLANModel = true
                            )
                        } catch (e: Exception) {
                            e.rethrowIfCancelled()
                            null // Skip malformed entries
                        }
                    }.sortedBy { it.displayName.lowercase() }
                } catch (e: Exception) {
                    e.rethrowIfCancelled()
                    throw e
                }
            }
        }

    private suspend fun fetchNativModels(): List<LlmModel> = withTimeout(10000.milliseconds) {
        withContext(Dispatchers.IO) {
            val lanEndpoint = prefs.getLanEndpoint()
            if (lanEndpoint.isNullOrBlank()) {
                throw IllegalStateException("LAN endpoint not configured. Please set it in settings.")
            }
            try {
                val response = lanClient().get("$lanEndpoint/v1/models") {
                    timeout { requestTimeoutMillis = 10000 }
                    header("Authorization", prefs.lanAuthHeaderValue())
                }

                if (!response.status.isSuccess()) {
                    throw Exception("Server returned ${response.status}: ${response.status.description}")
                }

                val responseBody = response.body<JsonObject>()
                val modelsArray = responseBody["data"]?.jsonArray ?: return@withContext emptyList()

                modelsArray.mapNotNull { modelJson ->
                    try {
                        val modelObj = modelJson.jsonObject
                        val id = modelObj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                        val loaded = modelObj["loaded"]?.jsonPrimitive?.booleanOrNull ?: false

                        LlmModel(
                            // Full-path IDs (e.g. /Users/.../mlx-community/gemma-...) display
                            // ugly — take the last path segment. Repo IDs just lose nothing.
                            displayName = id.substringAfterLast("/"),
                            apiIdentifier = id,
                            isVisionCapable = false,
                            isImageGenerationCapable = false,
                            isReasoningCapable = false,
                            created = System.currentTimeMillis() / 1000,
                            isFree = true,
                            isLANModel = true,
                            isLoaded = loaded
                        )
                    } catch (e: Exception) {
                        e.rethrowIfCancelled()
                        null
                    }
                }.sortedBy { it.displayName.lowercase() }
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                throw e
            }
        }
    }

    /** Nativ: unload ALL slots (text + STT). Confirmed server behavior. */
    suspend fun unloadAllNativModels(): Boolean = unloadNativModel()

    /**
     * Nativ: unload ALL resident slots (text generation + STT + anything else).
     * POST /unload takes no model parameter — confirmed it clears every slot.
     * Only call this for the toolbar "Unload All" action, never per-item.
     */
    private suspend fun unloadNativModel(): Boolean = withContext(Dispatchers.IO) {
        val lanEndpoint = prefs.getLanEndpoint()
            ?: throw IllegalStateException("LAN endpoint not configured.")
        val response = lanClient().post("$lanEndpoint/unload") {
            header("Authorization", prefs.lanAuthHeaderValue())
        }
        if (!response.status.isSuccess()) {
            val errorBody = try {
                response.bodyAsText()
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                "Unknown error"
            }
            throw Exception("Failed to unload model: ${response.status} - $errorBody")
        }
        true
    }

    /** Nativ: hot-swap the text model. POST /v1/models/load {"model": id}. Confirmed working. */
    suspend fun loadNativModel(model: LlmModel): Boolean = withContext(Dispatchers.IO) {
        val lanEndpoint = prefs.getLanEndpoint()
            ?: throw IllegalStateException("LAN endpoint not configured.")
        val response = lanClient().post("$lanEndpoint/v1/models/load") {
            contentType(ContentType.Application.Json)
            header("Authorization", prefs.lanAuthHeaderValue())
            setBody(mapOf("model" to model.apiIdentifier))
        }
        if (!response.status.isSuccess()) {
            val errorBody = try {
                response.bodyAsText()
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                "Unknown error"
            }
            throw Exception("Failed to load model: ${response.status} - $errorBody")
        }
        true
    }

    private suspend fun fetchoMLXModels(): List<LlmModel> = withTimeout(10000.milliseconds) {
        withContext(Dispatchers.IO) {
            val lanEndpoint = prefs.getLanEndpoint()
            if (lanEndpoint.isNullOrBlank()) {
                throw IllegalStateException("LAN endpoint not configured. Please set it in settings.")
            }

            try {
                val response = lanClient().get("$lanEndpoint/v1/models/status") {
                    timeout { requestTimeoutMillis = 10000 }
                    header("Authorization", prefs.lanAuthHeaderValue())
                }

                if (!response.status.isSuccess()) {
                    throw Exception("Server returned ${response.status}: ${response.status.description}")
                }

                val responseBody = response.body<JsonObject>()
                val modelsArray = responseBody["models"] as? JsonArray
                    ?: return@withContext fetchLmStudioModels()

                val skipTypes = setOf("embedding", "embeddings", "reranker", "rerank", "tts")
                val validEfforts = setOf("none", "minimal", "low", "medium", "high", "xhigh", "max")

                modelsArray.mapNotNull { element ->
                    try {
                        val obj = element as? JsonObject ?: return@mapNotNull null
                        val id =
                            (obj["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null

                        // Skip hidden models, speculative draft helpers, and non-chat utility models
                        val isHidden = (obj["is_hidden"] as? JsonPrimitive)?.booleanOrNull == true
                        val isHelper = (obj["is_helper"] as? JsonPrimitive)?.booleanOrNull == true
                        val modelType =
                            (obj["model_type"] as? JsonPrimitive)?.contentOrNull?.lowercase()
                                .orEmpty()
                        val engineType =
                            (obj["engine_type"] as? JsonPrimitive)?.contentOrNull?.lowercase()
                                .orEmpty()
                        if (isHidden || isHelper || modelType in skipTypes || engineType in skipTypes) {
                            return@mapNotNull null
                        }

                        val isVisionCapable = modelType == "vlm" || engineType == "vlm"

                        val realtimeStt =
                            (obj["realtime_stt"] as? JsonPrimitive)?.booleanOrNull == true
                        val isTranscription = realtimeStt ||
                                modelType in setOf("stt", "asr", "whisper") ||
                                engineType in setOf("stt", "asr", "whisper")

                        val thinkingDefault =
                            (obj["thinking_default"] as? JsonPrimitive)?.booleanOrNull

                        // Primary: reasoning_levels; fallback: reasoning_efforts
                        val rawLevels = ((obj["reasoning_levels"] as? JsonArray)
                            ?.takeIf { it.isNotEmpty() }
                            ?: (obj["reasoning_efforts"] as? JsonArray))
                            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.lowercase() }
                            ?.filter { it.isNotBlank() }
                            ?: emptyList()

                        val isReasoningCapable = thinkingDefault == true ||
                                rawLevels.any { it != "off" && it != "none" }

                        // Map oMLX "off" -> app's canonical "none"; drop "on" (covered by "Default")
                        val supportedEfforts = rawLevels
                            .map { if (it == "off") "none" else it }
                            .filter { it in validEfforts }
                            .distinct()
                        val isLoaded = (obj["loaded"] as? JsonPrimitive)?.booleanOrNull == true

                        LlmModel(
                            displayName = id.substringAfterLast("/"),
                            apiIdentifier = id,
                            isVisionCapable = isVisionCapable,
                            isImageGenerationCapable = false,
                            isReasoningCapable = isReasoningCapable,
                            isTranscription = isTranscription,
                            reasoningEfforts = supportedEfforts,
                            reasoningDefaultEffort = null,
                            created = System.currentTimeMillis() / 1000,
                            isFree = true,
                            isLANModel = true,
                            isLoaded = isLoaded
                        )
                    } catch (e: Exception) {
                        e.rethrowIfCancelled()
                        null
                    }
                }.sortedBy { it.displayName.lowercase() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (isLanUnreachable(e)) throw e // Let executeWithLanFallback trigger WireGuard immediately
                fetchLmStudioModels()
            }
        }
    }

    // Model IDs can contain "/" (repo paths) — URL-encode the path segment
    private fun encodeModelId(id: String): String =
        URLEncoder.encode(id, "UTF-8")

    private suspend fun loadOmlxModel(model: LlmModel): Boolean = withContext(Dispatchers.IO) {
        val lanEndpoint = prefs.getLanEndpoint()
            ?: throw IllegalStateException("LAN endpoint not configured.")
        val response = lanClient().post(
            "$lanEndpoint/v1/models/${encodeModelId(model.apiIdentifier)}/load"
        ) {
            contentType(ContentType.Application.Json)
            header("Authorization", prefs.lanAuthHeaderValue())   // main LAN key / placeholder fallback
        }
        if (!response.status.isSuccess()) {
            val errorBody = try {
                response.bodyAsText()
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                "Unknown error"
            }
            throw Exception("Failed to load model: ${response.status} - $errorBody")
        }
        true
    }

    private suspend fun unloadOmlxModel(model: LlmModel): Boolean = withContext(Dispatchers.IO) {
        val lanEndpoint = prefs.getLanEndpoint()
            ?: throw IllegalStateException("LAN endpoint not configured.")
        val response = lanClient().post(
            "$lanEndpoint/v1/models/${encodeModelId(model.apiIdentifier)}/unload"
        ) {
            contentType(ContentType.Application.Json)
            header("Authorization", prefs.lanAuthHeaderValue())
        }
        // 400 "Model not loaded" → already unloaded; treat as success
        if (response.status.value == 400) return@withContext true
        if (!response.status.isSuccess()) {
            val errorBody = try {
                response.bodyAsText()
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                "Unknown error"
            }
            throw Exception("Failed to unload model: ${response.status} - $errorBody")
        }
        true
    }

    private suspend fun fetchSplashModels(): List<LlmModel> = withTimeout(10000.milliseconds) {
        withContext(Dispatchers.IO) {
            val lanEndpoint = prefs.getLanEndpoint()
            if (lanEndpoint.isNullOrBlank()) {
                throw IllegalStateException("LAN endpoint not configured. Please set it in settings.")
            }

            val response = lanClient().get("$lanEndpoint/v1/models") {
                timeout { requestTimeoutMillis = 10000 }
                header("Authorization", prefs.lanAuthHeaderValue())
            }

            if (!response.status.isSuccess()) {
                throw Exception("Server returned ${response.status}: ${response.status.description}")
            }

            val responseBody = response.body<JsonObject>()
            val modelsArray = responseBody["data"]?.jsonArray ?: return@withContext emptyList()

            modelsArray.mapNotNull { modelJson ->
                try {
                    val modelObj = modelJson as? JsonObject ?: return@mapNotNull null
                    val id =
                        (modelObj["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null

                    val reasoningObj = modelObj["reasoning"] as? JsonObject
                    val thinksElement = reasoningObj?.get("thinks")
                    val thinks = (thinksElement as? JsonPrimitive)?.booleanOrNull

                    // Splash's `efforts` lists every supported effort EXCEPT "none"
                    val rawEfforts = (reasoningObj?.get("efforts") as? JsonArray)
                        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.lowercase() }
                        ?.filter { it.isNotBlank() }
                        ?: emptyList()

                    val defaultEffort = (reasoningObj?.get("default") as? JsonPrimitive)
                        ?.contentOrNull?.lowercase()

                    // Reasoning-capable if Splash says it thinks, advertises effort levels,
                    // or explicitly reports thinks: null (self-deciding models like Flint)
                    val isReasoningCapable = thinks == true ||
                            rawEfforts.isNotEmpty() ||
                            thinksElement is JsonNull

                    // Prepend "none" when Splash lists discrete efforts so the UI offers an off level
                    val supportedEfforts = if (rawEfforts.isNotEmpty()) {
                        (listOf("none") + rawEfforts).distinct()
                    } else {
                        emptyList()
                    }

                    val isVisionCapable =
                        (modelObj["vision"] as? JsonPrimitive)?.booleanOrNull == true ||
                                (modelObj["input_modalities"] as? JsonArray)
                                    ?.any {
                                        (it as? JsonPrimitive)?.contentOrNull.equals(
                                            "image",
                                            ignoreCase = true
                                        )
                                    } == true

                    LlmModel(
                        displayName = id.substringAfterLast("/"),
                        apiIdentifier = id,
                        isVisionCapable = isVisionCapable,
                        isImageGenerationCapable = false,
                        isReasoningCapable = isReasoningCapable,
                        reasoningEfforts = supportedEfforts,
                        reasoningDefaultEffort = defaultEffort,
                        created = (modelObj["created"] as? JsonPrimitive)?.longOrNull
                            ?: (System.currentTimeMillis() / 1000),
                        isFree = true,
                        isLANModel = true
                    )
                } catch (e: Exception) {
                    e.rethrowIfCancelled()
                    null
                }
            }.sortedBy { it.displayName.lowercase() }
        }
    }

    // Hermes Agent models fetch - uses OpenAI-compatible API
    private suspend fun fetchHermesAgentModels(): List<LlmModel> = withTimeout(10000.milliseconds) {
        withContext(Dispatchers.IO) {
            val lanEndpoint = prefs.getLanEndpoint()
            if (lanEndpoint.isNullOrBlank()) {
                throw IllegalStateException("LAN endpoint not configured. Please set it in settings.")
            }

            try {
                val response = lanClient().get("$lanEndpoint/v1/models") {
                    timeout { requestTimeoutMillis = 10000 }
                    header("Authorization", prefs.lanAuthHeaderValue())
                }

                if (!response.status.isSuccess()) {
                    throw Exception("Server returned ${response.status}: ${response.status.description}")
                }

                val responseBody = response.body<JsonObject>()
                val modelsArray = responseBody["data"]?.jsonArray ?: return@withContext emptyList()

                modelsArray.mapNotNull { modelJson ->
                    try {
                        val modelObj = modelJson.jsonObject
                        val id = modelObj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null

                        LlmModel(
                            displayName = id,
                            apiIdentifier = id,
                            isVisionCapable = false,
                            isImageGenerationCapable = false,
                            isReasoningCapable = false,
                            created = System.currentTimeMillis() / 1000,
                            isFree = true,
                            isLANModel = true
                        )
                    } catch (e: Exception) {
                        e.rethrowIfCancelled()
                        null // Skip malformed entries
                    }
                }.sortedBy { it.displayName.lowercase() }
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                throw e
            }
        }
    }

    private suspend fun fetchOllamaModels(): List<LlmModel> =
        withTimeout(10000.milliseconds) {  // 10s MAX total
            withContext(Dispatchers.IO) {
                val lanEndpoint = prefs.getLanEndpoint()
                if (lanEndpoint == null) {
                    throw IllegalStateException("LAN endpoint not configured")
                }

                try {
                    val response = lanClient().get("$lanEndpoint/api/tags") {
                        timeout { requestTimeoutMillis = 10000 }  // Per-call short timeout (Ktor)
                    }
                    if (!response.status.isSuccess()) {
                        throw Exception("Failed to fetch LAN models: ${response.status}")
                    }

                    val responseBody = response.body<JsonObject>()
                    val modelsArray =
                        responseBody["models"]?.jsonArray ?: return@withContext emptyList()

                    modelsArray.mapNotNull { modelJson ->
                        try {
                            val modelObj = modelJson.jsonObject
                            val name =
                                modelObj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                            val size = modelObj["size"]?.jsonPrimitive?.longOrNull ?: 0L
                            val details = modelObj["details"]?.jsonObject

                            // Try to determine capabilities from model name and details
                            val isVisionCapable = false
                            val isImageGenerationCapable =
                                false // Ollama doesn't typically do image generation
                            val isReasoningCapable = false

                            LlmModel(
                                displayName = name,
                                apiIdentifier = name,
                                isVisionCapable = isVisionCapable,
                                isImageGenerationCapable = isImageGenerationCapable,
                                isReasoningCapable = isReasoningCapable,
                                created = System.currentTimeMillis() / 1000,
                                isFree = true, // Local models are always free
                                isLANModel = true // All models from LAN endpoint are LAN models
                            )
                        } catch (e: Exception) {
                            e.rethrowIfCancelled()
                            null // Skip malformed entries
                        }
                    }.sortedBy { it.displayName.lowercase() }
                } catch (e: Exception) {
                    e.rethrowIfCancelled()
                    throw e
                }
            }
        }

    private suspend fun fetchLlamaCppModels(): List<LlmModel> = withTimeout(10000.milliseconds) {
        withContext(Dispatchers.IO) {
            val lanEndpoint = prefs.getLanEndpoint()
            if (lanEndpoint.isNullOrBlank()) {
                throw IllegalStateException("LAN endpoint not configured. Please set it in settings.")
            }
            try {
                val response = lanClient().get("$lanEndpoint/v1/models") {
                    timeout { requestTimeoutMillis = 10000 }
                    header("Authorization", prefs.lanAuthHeaderValue())
                }
                if (!response.status.isSuccess()) {
                    throw Exception("Server returned ${response.status}: ${response.status.description}")
                }

                val responseBody = response.body<JsonObject>()

                // Use "data" instead of "models"
                val modelsArray = responseBody["data"]?.jsonArray ?: return@withContext emptyList()

                modelsArray.mapNotNull { modelJson ->
                    try {
                        val modelObj = modelJson.jsonObject
                        // Use "id" instead of "name"
                        val name = modelObj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null

                        // Handle missing description/capabilities gracefully
                        val description =
                            modelObj["status"]?.jsonObject?.get("value")?.jsonPrimitive?.content
                                ?: ""
                        val capabilities =
                            emptyList<String>() // llama.cpp doesn't provide this in the new format

                        // Check if the model is loaded based on the description
                        val isLoaded = description.equals("loaded", ignoreCase = true) ||
                                (description.contains("loaded", ignoreCase = true) &&
                                        !description.contains("unloaded", ignoreCase = true))

                        LlmModel(
                            displayName = if (description.isNotEmpty()) "$name - $description" else name,
                            apiIdentifier = name,
                            isVisionCapable = false,
                            isImageGenerationCapable = false,
                            isReasoningCapable = false,
                            created = System.currentTimeMillis() / 1000,
                            isFree = true,
                            isLANModel = true,
                            isLoaded = isLoaded
                        )
                    } catch (e: Exception) {
                        e.rethrowIfCancelled()
                        null // Skip malformed entries
                    }
                }.sortedBy { it.displayName.lowercase() }
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                throw e
            }
        }
    }

    private suspend fun loadLlamaCppModel(model: LlmModel): Boolean = withContext(Dispatchers.IO) {
        val lanEndpoint = prefs.getLanEndpoint()
        if (lanEndpoint.isNullOrBlank()) {
            throw IllegalStateException("LAN endpoint not configured.")
        }

        val response = lanClient().post("$lanEndpoint/models/load") {
            contentType(ContentType.Application.Json)
            header("Authorization", prefs.lanAuthHeaderValue())
            setBody(mapOf("model" to model.apiIdentifier))
        }

        if (!response.status.isSuccess()) {
            val errorBody = try {
                response.bodyAsText()
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                "Unknown error"
            }
            throw Exception("Failed to load model: ${response.status} - $errorBody")
        }

        // Parse response to check for success field
        val responseBody = try {
            response.body<JsonObject>()
        } catch (e: Exception) {
            e.rethrowIfCancelled()
            null
        }
        responseBody?.get("success")?.jsonPrimitive?.booleanOrNull == true
    }

    private suspend fun unloadLlamaCppModel(model: LlmModel): Boolean = withContext(Dispatchers.IO) {
        val lanEndpoint = prefs.getLanEndpoint()
        if (lanEndpoint.isNullOrBlank()) {
            throw IllegalStateException("LAN endpoint not configured.")
        }

        val response = lanClient().post("$lanEndpoint/models/unload") {
            contentType(ContentType.Application.Json)
            header("Authorization", prefs.lanAuthHeaderValue())
            setBody(mapOf("model" to model.apiIdentifier))
        }

        if (!response.status.isSuccess()) {
            val errorBody = try {
                response.bodyAsText()
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                "Unknown error"
            }
            throw Exception("Failed to unload model: ${response.status} - $errorBody")
        }

        // Parse response to check for success field
        val responseBody = try {
            response.body<JsonObject>()
        } catch (e: Exception) {
            e.rethrowIfCancelled()
            null
        }
        responseBody?.get("success")?.jsonPrimitive?.booleanOrNull == true
    }
}
