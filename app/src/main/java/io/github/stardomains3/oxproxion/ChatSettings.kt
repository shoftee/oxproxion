package io.github.stardomains3.oxproxion

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The settings that belong to one chat: its system prompt and behaviour toggles. Each saved
 * chat carries its own copy; a new chat starts from the defaults set in app settings.
 * (The model is stored on the chat separately, as [ChatSession.modelUsed].)
 */
@Serializable
data class ChatSettings(
    val systemMessage: SystemMessage,
    val streaming: Boolean,
    val reasoning: Boolean,
    val conversationMode: Boolean,
    val tools: Boolean,
    val webSearch: Boolean,
    val chatMemoryCount: Int = Int.MAX_VALUE,   // Int.MAX_VALUE == "All messages"
    val collapseThinking: Boolean = true,
) {
    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(text: String?): ChatSettings? =
            text?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() }

        /**
         * The settings of the open chat. The rest of the app reads them from preferences
         * and the view model, so that is where the open chat's copy lives while it is open.
         */
        fun current(prefs: SharedPreferencesHelper) = ChatSettings(
            systemMessage = prefs.getSelectedSystemMessage(),
            streaming = prefs.getStreamingPreference(),
            reasoning = prefs.getReasoningPreference(),
            conversationMode = prefs.getConversationModeEnabled(),
            tools = prefs.getToolsPreference(),
            webSearch = prefs.getWebSearchBoolean(),
            chatMemoryCount = prefs.getChatMemoryCount(),
            collapseThinking = prefs.getCollapseThinking(),
        )

        /** Makes [settings] the open chat's settings. */
        fun apply(prefs: SharedPreferencesHelper, viewModel: ChatViewModel, settings: ChatSettings) {
            prefs.saveSelectedSystemMessage(settings.systemMessage)
            prefs.saveChatMemoryCount(settings.chatMemoryCount)
            prefs.saveStreamingPreference(settings.streaming)
            prefs.saveReasoningPreference(settings.reasoning)
            prefs.saveConversationModeEnabled(settings.conversationMode)
            prefs.saveToolsPreference(settings.tools)
            prefs.saveWebSearchEnabled(settings.webSearch)
            prefs.saveCollapseThinking(settings.collapseThinking)
            viewModel._isToolsEnabled.value = settings.tools
            viewModel._isStreamingEnabled.value = settings.streaming
            viewModel._isReasoningEnabled.value = settings.reasoning
            viewModel._isWebSearchEnabled.value = settings.webSearch
        }
    }
}
