package io.github.stardomains3.oxproxion


import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import android.widget.TextView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** The model and system prompt of the chat the system's assistant gesture opens. */
class AssistantSettingsFragment : Fragment(R.layout.fragment_settings_assistant) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        view.setupSettingsRows()

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { parentFragmentManager.popBackStack() }

        setupAssistantRows(view, SharedPreferencesHelper(requireContext()))
    }

    private fun setupAssistantRows(view: View, prefs: SharedPreferencesHelper) {
        val modelValue = view.findViewById<TextView>(R.id.assistantModelValue)
        val promptValue = view.findViewById<TextView>(R.id.assistantPromptValue)
        val modelRow = view.findViewById<View>(R.id.assistantModelRow)
        val promptRow = view.findViewById<View>(R.id.assistantPromptRow)
        fun models() = prefs.getCustomModels().distinctBy { it.apiIdentifier.lowercase() }
        fun prompts() = listOf(prefs.getDefaultSystemMessage()) + prefs.getCustomSystemMessages()

        fun bind() {
            val modelId = prefs.getAssistantModel()
            modelValue.text = if (modelId == null) CHAT_MODEL
                else models().find { it.apiIdentifier.equals(modelId, ignoreCase = true) }?.displayName ?: modelId
            promptValue.text = prefs.getAssistantSystemMessage()?.title ?: CHAT_PROMPT
        }

        fun choose(title: String, items: List<String>, checked: Int, onPick: (Int) -> Unit) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(title)
                .setSingleChoiceItems(items.toTypedArray(), checked) { dialog, which ->
                    onPick(which)
                    bind()
                    dialog.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        modelRow.setOnClickListener {
            val models = models()
            val current = prefs.getAssistantModel()
            val checked = if (current == null) 0
                else models.indexOfFirst { it.apiIdentifier.equals(current, ignoreCase = true) } + 1
            choose("Assistant Model", listOf(CHAT_MODEL) + models.map { it.displayName }, checked) {
                prefs.saveAssistantModel(if (it == 0) null else models[it - 1].apiIdentifier)
            }
        }
        promptRow.setOnClickListener {
            val prompts = prompts()
            val current = prefs.getAssistantSystemMessage()
            val checked = if (current == null) 0
                else prompts.indexOfFirst { it.title == current.title && it.prompt == current.prompt } + 1
            choose("Assistant System Prompt", listOf(CHAT_PROMPT) + prompts.map { it.title }, checked) {
                prefs.saveAssistantSystemMessage(if (it == 0) null else prompts[it - 1])
            }
        }
        bind()
    }

    private companion object {
        const val CHAT_MODEL = "Last used model"
        const val CHAT_PROMPT = "New chat default"
    }

}
