package io.github.stardomains3.oxproxion

import kotlinx.serialization.Serializable

@Serializable
data class LlmModel(
    val displayName: String,
    /** The name the server knows the model by. */
    val apiIdentifier: String,
    val isVisionCapable: Boolean,
    val isReasoningCapable: Boolean = false,
    val isTranscription: Boolean = false,  // For audio transcription models
    val created: Long = 0L,
    val isLoaded: Boolean = false,  // Used by llama.cpp to indicate if model is loaded
    val reasoningEfforts: List<String> = emptyList(),
    val reasoningDefaultEffort: String? = null,
)