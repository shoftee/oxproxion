package io.github.stardomains3.oxproxion


import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import android.widget.TextView
import androidx.fragment.app.activityViewModels
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class VoiceSettingsFragment : Fragment(R.layout.fragment_settings_voice) {

    private val viewModel: ChatViewModel by activityViewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        view.setupSettingsRows()

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { parentFragmentManager.popBackStack() }

        val prefs = SharedPreferencesHelper(requireContext())

        val voiceModelRow = view.findViewById<View>(R.id.voiceInputModelRow)
        val voiceModelValue = view.findViewById<TextView>(R.id.voiceInputModelValue)
        val voiceProviderToggle =
            view.findViewById<com.google.android.material.button.MaterialButtonToggleGroup>(R.id.voiceInputProviderToggle)
        val watermarkSttSwitch = view.findViewById<MaterialSwitch>(R.id.watermarkSttSwitch)
        val watermarkSttRow = view.findViewById<View>(R.id.watermarkSttRow)
        val pushToTalkRow = view.findViewById<View>(R.id.pushToTalkRow)
        val pushToTalkSwitch = view.findViewById<MaterialSwitch>(R.id.pushToTalkSwitch)

        // ---- Load current state ----
        watermarkSttSwitch.isChecked = prefs.getWatermarkSttEnabled()
        pushToTalkSwitch.isChecked = prefs.getPushToTalkEnabled()

        when (prefs.getVoiceInputProvider()) {
            "cloud" -> voiceProviderToggle.check(R.id.providerCloudButton)
            "off"   -> voiceProviderToggle.check(R.id.providerOffButton)
            else    -> voiceProviderToggle.check(R.id.providerLanButton)
        }

        // ---- Visibility logic (unchanged from your original) ----
        fun updateVoiceSettingsVisibility() {
            val provider = prefs.getVoiceInputProvider()
            voiceModelRow.visibility = if (provider == "off") View.GONE else View.VISIBLE
            val modelId = prefs.getVoiceInputModel()
            voiceModelValue.text = if (modelId.isBlank()) "Not set"
                else sttModels(prefs, provider).find { it.apiIdentifier == modelId }?.displayName ?: modelId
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
        // The LAN server's model list, for the model picker.
        if (prefs.getVoiceInputProvider() == "lan") viewModel.startLanModelsFetch()
        viewModel.lanModels.observe(viewLifecycleOwner) { updateVoiceSettingsVisibility() }

        voiceModelRow.setOnClickListener {
            pickSttModel(prefs) {
                prefs.setVoiceInputModel(it)
                updateVoiceSettingsVisibility()
            }
        }

        voiceProviderToggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                val provider = when (checkedId) {
                    R.id.providerCloudButton -> "cloud"
                    R.id.providerOffButton   -> "off"
                    else                     -> "lan"
                }
                prefs.setVoiceInputProvider(provider)
                if (provider == "lan") viewModel.startLanModelsFetch()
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

    /**
     * Models that can transcribe for [provider]. Cloud: OpenRouter's transcription models.
     * LAN: models marked as transcription models, then everything the LAN server reports
     * (servers do not say which of their models transcribe).
     */
    private fun sttModels(prefs: SharedPreferencesHelper, provider: String): List<LlmModel> {
        val custom = prefs.getCustomModels()
        val models = if (provider == "cloud") {
            prefs.getOpenRouterModels().filter { it.isTranscription } +
                custom.filter { it.isTranscription && !it.isLANModel }
        } else {
            custom.filter { it.isTranscription && it.isLANModel } + viewModel.lanModels.value.orEmpty()
        }
        return models.distinctBy { it.apiIdentifier }
    }

    private fun pickSttModel(prefs: SharedPreferencesHelper, onPick: (String) -> Unit) {
        val provider = prefs.getVoiceInputProvider()
        val models = sttModels(prefs, provider)
        val current = prefs.getVoiceInputModel()
        val labels = models.map { it.displayName } + "Enter a model ID…"
        val note = when {
            models.isNotEmpty() -> null
            provider == "cloud" -> "No transcription models in the OpenRouter list yet."
            viewModel.lanModelsLoading.value == true -> "Loading the LAN server's models…"
            else -> "The LAN server reported no models."
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Speech-to-text model")
            .apply { if (note != null) setMessage(note) }
            .apply {
                // A dialog shows either a message or a list; with no models, offer the ID entry.
                if (note == null) {
                    setSingleChoiceItems(labels.toTypedArray(), models.indexOfFirst { it.apiIdentifier == current }) { dialog, which ->
                        dialog.dismiss()
                        if (which < models.size) onPick(models[which].apiIdentifier)
                        else enterSttModelId(current, onPick)
                    }
                } else {
                    setPositiveButton("Enter a model ID") { _, _ -> enterSttModelId(current, onPick) }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun enterSttModelId(current: String, onPick: (String) -> Unit) {
        val content = layoutInflater.inflate(R.layout.dialog_rename_chat, null)
        (content as ViewGroup).getChildAt(0).let { (it as TextInputLayout).hint = "Model ID" }
        val edit = content.findViewById<TextInputEditText>(R.id.renameEdit)
        edit.inputType = android.text.InputType.TYPE_CLASS_TEXT
        edit.setText(current)
        edit.setSelection(current.length)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Speech-to-text model")
            .setView(content)
            .setPositiveButton("OK") { _, _ -> onPick(edit.text?.toString()?.trim().orEmpty()) }
            .setNegativeButton("Cancel", null)
            .show()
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
        const val CHAT_MODEL = "Last used model"
        const val CHAT_PROMPT = "New chat default"
    }

}
