package io.github.stardomains3.oxproxion

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

internal object SplashServer : LanServer("splash", "Splash") {
    override fun reasoningFields(reasoning: ReasoningSettings): LanReasoningFields {
        val choice = ReasoningChoice(reasoning)
        val effort = when {
            choice.thinkingOff -> "none"
            choice.effort == "default" -> null
            choice.effort == "xhigh" -> "xhigh"
            else -> mapLanEffort(choice.effort)
        }
        // A level the model does not offer is left out, and the server's default applies.
        val offered = reasoning.modelEfforts
        return LanReasoningFields(reasoningEffort = effort?.takeIf { offered.isEmpty() || it in offered })
    }

    override suspend fun listModels(connection: LanConnection) = connection.openAiModels().mapNotNull(::parseSplashModel)
}

internal fun parseSplashModel(entry: JsonObject): LlmModel? {
    val id = entry.string("id") ?: return null
    val reasoning = entry["reasoning"] as? JsonObject
    val thinks = reasoning?.get("thinks")
    // Every level the model offers, except "none".
    val efforts = reasoning?.lowercaseStrings("efforts").orEmpty()
    val takesImages = (entry["input_modalities"] as? JsonArray)
        ?.any { (it as? JsonPrimitive)?.contentOrNull.equals("image", ignoreCase = true) } == true
    return LlmModel(
        displayName = id.substringAfterLast("/"),
        apiIdentifier = id,
        isVisionCapable = entry.boolean("vision") == true || takesImages,
        // "thinks": null is how Splash describes a model that decides for itself whether to think.
        isReasoningCapable = (thinks as? JsonPrimitive)?.booleanOrNull == true || efforts.isNotEmpty() ||
            thinks is JsonNull,
        // With "none" in front, so that the settings offer a level for no thinking.
        reasoningEfforts = if (efforts.isEmpty()) emptyList() else (listOf("none") + efforts).distinct(),
        reasoningDefaultEffort = reasoning?.string("default")?.lowercase(),
        created = (entry["created"] as? JsonPrimitive)?.longOrNull ?: nowSeconds(),
    )
}
