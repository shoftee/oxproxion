package io.github.stardomains3.oxproxion

import android.content.Context

/**
 * The digital assistant's chat setup (Settings > Voice). The assistant starts a new chat
 * with the New Chat Defaults, replacing the model and system prompt where the user chose
 * one for the assistant (a null choice keeps the default).
 *
 * The open chat's settings live in shared preferences, which the app's own chat reads too;
 * [begin] returns what they were and [end] puts them back.
 */
object AssistantSettings {

    /** The app's open chat as the assistant found it. */
    data class Snapshot(val modelId: String, val settings: ChatSettings)

    fun begin(context: Context, viewModel: ChatViewModel): Snapshot {
        val prefs = SharedPreferencesHelper(context)
        val snapshot = Snapshot(prefs.getPreferenceModelnew(), ChatSettings.current(prefs))
        val defaults = prefs.getDefaultChatSettings()
        val prompt = prefs.getAssistantSystemMessage() ?: defaults.systemMessage
        ChatSettings.apply(prefs, viewModel, defaults.copy(systemMessage = prompt))
        prefs.getAssistantModel()?.let { setModel(prefs, viewModel, it) }
        viewModel.signalChatSettingsApplied()
        return snapshot
    }

    /** Saves the assistant's chat, then gives the app's open chat its settings back. */
    fun end(context: Context, viewModel: ChatViewModel, snapshot: Snapshot) {
        viewModel.saveNow()   // captures the assistant's settings before they are replaced
        val prefs = SharedPreferencesHelper(context)
        ChatSettings.apply(prefs, viewModel, snapshot.settings)
        prefs.savePreferenceModelnewchat(snapshot.modelId)
    }

    private fun setModel(prefs: SharedPreferencesHelper, viewModel: ChatViewModel, modelId: String) {
        viewModel.setModel(modelId)
        prefs.savePreferenceModelnewchat(modelId)
    }
}
