package io.github.stardomains3.oxproxion

import android.content.Context

/**
 * The digital assistant's model and system prompt overrides (Settings > Voice). A null
 * override keeps the open chat's value.
 */
object AssistantSettings {

    /** The model and prompt an override replaced, so [restore] can put them back. */
    data class Snapshot(val modelId: String, val systemMessage: SystemMessage)

    /** True when there is anything to apply. */
    fun hasOverrides(context: Context): Boolean {
        val prefs = SharedPreferencesHelper(context)
        return prefs.getAssistantModel() != null || prefs.getAssistantSystemMessage() != null
    }

    /** Applies the overrides to the open chat and returns what they replaced. */
    fun apply(context: Context, viewModel: ChatViewModel): Snapshot {
        val prefs = SharedPreferencesHelper(context)
        val snapshot = Snapshot(prefs.getPreferenceModelnew(), prefs.getSelectedSystemMessage())
        prefs.getAssistantModel()?.let { setModel(prefs, viewModel, it) }
        prefs.getAssistantSystemMessage()?.let { prefs.saveSelectedSystemMessage(it) }
        viewModel.signalChatSettingsApplied()
        return snapshot
    }

    fun restore(context: Context, viewModel: ChatViewModel, snapshot: Snapshot) {
        val prefs = SharedPreferencesHelper(context)
        setModel(prefs, viewModel, snapshot.modelId)
        prefs.saveSelectedSystemMessage(snapshot.systemMessage)
    }

    private fun setModel(prefs: SharedPreferencesHelper, viewModel: ChatViewModel, modelId: String) {
        viewModel.setModel(modelId)
        prefs.savePreferenceModelnewchat(modelId)
    }
}
