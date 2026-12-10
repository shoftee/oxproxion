package io.github.stardomains3.oxproxion

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import java.util.UUID

/** Creates or edits a preset. Its rows match Chat Settings, plus a title and a model. */
class PresetEditFragment : Fragment() {

    private lateinit var viewModel: ChatViewModel
    private lateinit var prefs: SharedPreferencesHelper
    private lateinit var titleInput: TextInputEditText

    private var editingPreset: Preset? = null
    private var modelIdentifier: String? = null
    private var systemMessage: SystemMessage? = null
    private var chatMemoryCount: Int = Int.MAX_VALUE

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? =
        inflater.inflate(R.layout.fragment_preset_edit, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        view.applyEdgeToEdgeInsets()
        view.setupSettingsRows()
        viewModel = ViewModelProvider(requireActivity())[ChatViewModel::class.java]
        prefs = SharedPreferencesHelper(requireContext())
        titleInput = view.findViewById(R.id.editPresetTitle)

        editingPreset = arguments?.getString(ARG_PRESET_ID)?.let { PresetRepository(requireContext()).findById(it) }
        val preset = editingPreset
        if (preset != null) {
            titleInput.setText(preset.title)
            modelIdentifier = preset.modelIdentifier
            systemMessage = preset.systemMessage
            chatMemoryCount = preset.chatMemoryCount
            switch(R.id.reasoningSwitch).isChecked = preset.reasoning
            switch(R.id.webSearchSwitch).isChecked = preset.webSearch
            switch(R.id.toolsSwitch).isChecked = preset.tools
            switch(R.id.streamingSwitch).isChecked = preset.streaming
            switch(R.id.convoModeSwitch).isChecked = preset.conversationMode
        } else {
            // New presets start from the defaults for new chats.
            val defaults = prefs.getDefaultChatSettings()
            systemMessage = defaults.systemMessage
            chatMemoryCount = defaults.chatMemoryCount
            switch(R.id.reasoningSwitch).isChecked = defaults.reasoning
            switch(R.id.webSearchSwitch).isChecked = defaults.webSearch
            switch(R.id.toolsSwitch).isChecked = defaults.tools
            switch(R.id.streamingSwitch).isChecked = defaults.streaming
            switch(R.id.convoModeSwitch).isChecked = defaults.conversationMode
        }

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = if (preset == null) "New Preset" else "Edit Preset"
        toolbar.routeTextAction(R.id.action_save_prompt)
        toolbar.setNavigationOnClickListener { parentFragmentManager.popBackStack() }
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_save_prompt) { save(); true } else false
        }

        view.findViewById<View>(R.id.modelRow).setOnClickListener { pickModel() }
        view.findViewById<View>(R.id.systemPromptRow).setOnClickListener { pickSystemPrompt() }
        view.findViewById<View>(R.id.chatMemoryRow).setOnClickListener { pickChatMemory() }

        bind()
    }

    private fun bind() {
        val root = view ?: return
        val modelId = modelIdentifier
        root.findViewById<TextView>(R.id.modelValue).text = when {
            modelId == null -> "Not selected"
            else -> allModels().find { it.apiIdentifier.equals(modelId, ignoreCase = true) }?.displayName
                ?: "Missing: $modelId"
        }
        root.findViewById<TextView>(R.id.systemPromptValue).text =
            (systemMessage ?: prefs.getDefaultSystemMessage()).title
        root.findViewById<TextView>(R.id.chatMemoryValue).text = memoryLabel(chatMemoryCount)

        // Show only what the chosen model can use, as Chat Settings does.
        val reasoningModel = modelId == null || viewModel.isReasoningModel(modelId)
        val cloudModel = modelId == null || !viewModel.isLanModel(modelId)
        root.findViewById<View>(R.id.reasoningRow).show(reasoningModel)
        root.findViewById<View>(R.id.webSearchRow).show(cloudModel)
    }

    private fun pickModel() {
        val models = allModels()
        val checked = models.indexOfFirst { it.apiIdentifier.equals(modelIdentifier, ignoreCase = true) }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Model")
            .setSingleChoiceItems(models.map { it.displayName }.toTypedArray(), checked) { dialog, which ->
                modelIdentifier = models[which].apiIdentifier
                bind()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickSystemPrompt() {
        val prompts = allSystemMessages()
        val current = systemMessage
        val checked = prompts.indexOfFirst { it.title == current?.title && it.prompt == current.prompt }
            .takeIf { it >= 0 } ?: prompts.indexOfFirst { it.title == current?.title }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("System prompt")
            .setSingleChoiceItems(prompts.map { it.title }.toTypedArray(), checked) { dialog, which ->
                systemMessage = prompts[which]
                bind()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickChatMemory() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Chat memory")
            .setSingleChoiceItems(
                MEMORY_COUNTS.map(::memoryLabel).toTypedArray(),
                MEMORY_COUNTS.indexOf(chatMemoryCount)
            ) { dialog, which ->
                chatMemoryCount = MEMORY_COUNTS[which]
                bind()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun save() {
        val title = titleInput.text?.toString()?.trim().orEmpty()
        if (title.isEmpty()) {
            titleInput.error = "Title is required"
            return
        }
        val modelId = modelIdentifier
        if (modelId == null) {
            Toast.makeText(requireContext(), "Choose a model", Toast.LENGTH_SHORT).show()
            return
        }
        val root = requireView()
        // Hidden rows do not apply to the chosen model, so they are saved as off.
        fun checked(rowId: Int, switchId: Int) =
            root.findViewById<View>(rowId).visibility == View.VISIBLE && switch(switchId).isChecked

        val preset = Preset(
            id = editingPreset?.id ?: UUID.randomUUID().toString(),
            title = title,
            modelIdentifier = modelId,
            systemMessage = systemMessage ?: prefs.getDefaultSystemMessage(),
            streaming = switch(R.id.streamingSwitch).isChecked,
            reasoning = checked(R.id.reasoningRow, R.id.reasoningSwitch),
            conversationMode = switch(R.id.convoModeSwitch).isChecked,
            tools = switch(R.id.toolsSwitch).isChecked,
            webSearch = checked(R.id.webSearchRow, R.id.webSearchSwitch),
            chatMemoryCount = chatMemoryCount
        )
        PresetRepository(requireContext()).upsert(preset)
        Toast.makeText(
            requireContext(),
            if (editingPreset == null) "Preset created" else "Preset saved",
            Toast.LENGTH_SHORT
        ).show()
        parentFragmentManager.popBackStack()
    }

    private fun allModels(): List<LlmModel> =
        (viewModel.getBuiltInModels() + prefs.getCustomModels())
            .distinctBy { it.apiIdentifier.lowercase() }
            .sortedBy { it.displayName.lowercase() }

    private fun allSystemMessages(): List<SystemMessage> =
        (listOf(prefs.getDefaultSystemMessage()) + prefs.getCustomSystemMessages())
            .sortedBy { it.title.lowercase() }

    private fun memoryLabel(count: Int) = if (count == Int.MAX_VALUE) "All messages" else "Last $count messages"

    private fun switch(id: Int) = requireView().findViewById<MaterialSwitch>(id)
    private fun View.show(visible: Boolean) { visibility = if (visible) View.VISIBLE else View.GONE }

    companion object {
        private const val ARG_PRESET_ID = "preset_id"
        private val MEMORY_COUNTS = listOf(2, 4, 6, 8, 10, 12, 16, 20, Int.MAX_VALUE)

        fun newInstance(preset: Preset?): PresetEditFragment = PresetEditFragment().apply {
            arguments = Bundle().apply { putString(ARG_PRESET_ID, preset?.id) }
        }
    }
}
