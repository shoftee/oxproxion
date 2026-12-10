package io.github.stardomains3.oxproxion


import android.os.Bundle
import android.view.View
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import android.widget.TextView
import androidx.fragment.app.activityViewModels
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

class VoiceSettingsFragment : Fragment(R.layout.fragment_settings_voice) {

    private val viewModel: ChatViewModel by activityViewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        view.setupSettingsRows()

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { parentFragmentManager.popBackStack() }

        val prefs = SharedPreferencesHelper(requireContext())

        val voiceModelEdit =
            view.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.voiceInputModelEdit)
        val voiceProviderToggle =
            view.findViewById<com.google.android.material.button.MaterialButtonToggleGroup>(R.id.voiceInputProviderToggle)
        val watermarkSttSwitch = view.findViewById<MaterialSwitch>(R.id.watermarkSttSwitch)
        val watermarkSttRow = view.findViewById<View>(R.id.watermarkSttRow)
        val pushToTalkRow = view.findViewById<View>(R.id.pushToTalkRow)
        val pushToTalkSwitch = view.findViewById<MaterialSwitch>(R.id.pushToTalkSwitch)

        // ---- Load current state ----
        voiceModelEdit.setText(prefs.getVoiceInputModel())
        watermarkSttSwitch.isChecked = prefs.getWatermarkSttEnabled()
        pushToTalkSwitch.isChecked = prefs.getPushToTalkEnabled()

        when (prefs.getVoiceInputProvider()) {
            "cloud" -> voiceProviderToggle.check(R.id.providerCloudButton)
            "off"   -> voiceProviderToggle.check(R.id.providerOffButton)
            else    -> voiceProviderToggle.check(R.id.providerLanButton)
        }

        // ---- Visibility logic (unchanged from your original) ----
        fun updateVoiceSettingsVisibility() {
            val hasTranscription = when (prefs.getVoiceInputProvider()) {
                "cloud" -> true
                "lan"   -> prefs.getVoiceInputModel().isNotBlank()
                else    -> false
            }

            pushToTalkRow.visibility = if (hasTranscription) View.VISIBLE else View.GONE
            if (!hasTranscription && prefs.getPushToTalkEnabled()) {
                pushToTalkSwitch.isChecked = false
                prefs.savePushToTalkEnabled(false)
            }

            watermarkSttRow.visibility = if (hasTranscription) View.VISIBLE else View.GONE
            if (!hasTranscription && prefs.getWatermarkSttEnabled()) {
                watermarkSttSwitch.isChecked = false
                prefs.saveWatermarkSttEnabled(false)
            }
        }
        updateVoiceSettingsVisibility()

        // ---- Listeners (unchanged logic, just relocated) ----
        voiceModelEdit.doAfterTextChanged { text ->
            prefs.setVoiceInputModel(text?.toString() ?: "")
            updateVoiceSettingsVisibility()
        }

        voiceProviderToggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                val provider = when (checkedId) {
                    R.id.providerCloudButton -> "cloud"
                    R.id.providerOffButton   -> "off"
                    else                     -> "lan"
                }
                prefs.setVoiceInputProvider(provider)
                updateVoiceSettingsVisibility()
            }
        }

        watermarkSttSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.saveWatermarkSttEnabled(isChecked)
        }

        pushToTalkSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.savePushToTalkEnabled(isChecked)
        }

        setupAssistantRows(view, prefs)
    }

    /** What the system assistant gesture opens, and the model and prompt it uses. */
    private fun setupAssistantRows(view: View, prefs: SharedPreferencesHelper) {
        val opensValue = view.findViewById<TextView>(R.id.assistantOpensValue)
        val modelValue = view.findViewById<TextView>(R.id.assistantModelValue)
        val promptValue = view.findViewById<TextView>(R.id.assistantPromptValue)
        val modelRow = view.findViewById<View>(R.id.assistantModelRow)
        val promptRow = view.findViewById<View>(R.id.assistantPromptRow)
        val modes = listOf(
            SharedPreferencesHelper.ASSISTANT_CHAT to "Chat (speak a prompt)",
            SharedPreferencesHelper.ASSISTANT_TRANSCRIPTION to "Transcription (copy speech to the clipboard)"
        )
        fun models() = (viewModel.getBuiltInModels() + prefs.getCustomModels())
            .distinctBy { it.apiIdentifier.lowercase() }
        fun prompts() = listOf(prefs.getDefaultSystemMessage()) + prefs.getCustomSystemMessages()

        fun bind() {
            val mode = prefs.getAssistantMode()
            opensValue.text = modes.first { it.first == mode }.second
            // The model and prompt only matter when the assistant opens the chat.
            val chat = mode == SharedPreferencesHelper.ASSISTANT_CHAT
            modelRow.visibility = if (chat) View.VISIBLE else View.GONE
            promptRow.visibility = if (chat) View.VISIBLE else View.GONE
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

        view.findViewById<View>(R.id.assistantOpensRow).setOnClickListener {
            choose("Assistant Opens", modes.map { it.second },
                modes.indexOfFirst { it.first == prefs.getAssistantMode() }) {
                prefs.saveAssistantMode(modes[it].first)
            }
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
        const val CHAT_MODEL = "The chat's own model"
        const val CHAT_PROMPT = "The chat's own prompt"
    }

}
