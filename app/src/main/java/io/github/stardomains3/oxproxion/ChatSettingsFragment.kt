package io.github.stardomains3.oxproxion

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.File

/**
 * The settings of one chat: system prompt, behaviour toggles and chat memory.
 *
 * Used twice: for the open chat (from the chat's top bar), where changes apply to that chat
 * only, and for the defaults that new chats start with (from app settings).
 */
class ChatSettingsFragment : Fragment(R.layout.fragment_chat_settings) {

    private val viewModel: ChatViewModel by activityViewModels()
    private lateinit var prefs: SharedPreferencesHelper
    private val editingDefaults get() = arguments?.getBoolean(ARG_DEFAULTS) == true

    private lateinit var settings: ChatSettings
    /** True while the switches are being set from [settings], so that is not taken as a change. */
    private var binding = false

    private val folderPicker: ActivityResultLauncher<Uri?> =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                requireContext().contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                prefs.saveSafFolderUri(uri.toString())
                update { copy(tools = true) }
            }
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        view.setupSettingsRows()
        prefs = SharedPreferencesHelper(requireContext())

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = if (editingDefaults) "New Chat Defaults" else "Chat Settings"
        toolbar.setNavigationOnClickListener { parentFragmentManager.popBackStack() }
        view.findViewById<View>(R.id.defaultsNote).visibility = if (editingDefaults) View.VISIBLE else View.GONE

        view.findViewById<View>(R.id.systemPromptRow).setOnClickListener { pickSystemPrompt() }
        view.findViewById<View>(R.id.chatMemoryRow).setOnClickListener { pickChatMemory() }
        view.findViewById<View>(R.id.manageSystemPromptsRow).setOnClickListener { open(SystemMessageLibraryFragment()) }
        view.findViewById<View>(R.id.presetRow).setOnClickListener { open(PresetsListFragment()) }
        view.findViewById<View>(R.id.advancedReasoningRow).setOnClickListener { open(AdvancedReasoningFragment()) }
        view.findViewById<View>(R.id.manageToolsRow).setOnClickListener { open(ToolsFragment()) }
        view.findViewById<View>(R.id.webSearchEngineRow).setOnClickListener {
            WebSearchDialogs.show(requireContext(), prefs)
        }

        switch(R.id.reasoningSwitch).setOnCheckedChangeListener { _, on -> if (!binding) update { copy(reasoning = on) } }
        switch(R.id.webSearchSwitch).setOnCheckedChangeListener { _, on -> if (!binding) update { copy(webSearch = on) } }
        switch(R.id.convoModeSwitch).setOnCheckedChangeListener { _, on -> if (!binding) update { copy(conversationMode = on) } }
        switch(R.id.streamingSwitch).setOnCheckedChangeListener { _, on ->
            if (binding) return@setOnCheckedChangeListener
            if (!on && !editingDefaults && viewModel.activeChatModel.value.orEmpty().contains("google/lyria", ignoreCase = true)) {
                Toast.makeText(requireContext(), "Streaming is required for Lyria music models.", Toast.LENGTH_SHORT).show()
                bind()
            } else {
                update { copy(streaming = on) }
            }
        }
        switch(R.id.toolsSwitch).setOnCheckedChangeListener { _, on ->
            if (binding) return@setOnCheckedChangeListener
            if (on && !editingDefaults && !hasToolsFolder()) {
                // The file tools work in Download/oxproxion and need access to it first.
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "oxproxion").mkdirs()
                Toast.makeText(requireContext(), "Please select the Download/oxproxion folder first.", Toast.LENGTH_LONG).show()
                bind()
                folderPicker.launch(null)
            } else {
                update { copy(tools = on) }
            }
        }

        reload()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        // Sub-screens (prompt library, presets) can change the open chat's settings.
        if (!hidden) reload()
    }

    private fun reload() {
        settings = if (editingDefaults) prefs.getDefaultChatSettings() else ChatSettings.current(prefs)
        if (!editingDefaults) viewModel.onChatSettingsChanged()
        bind()
    }

    private fun update(change: ChatSettings.() -> ChatSettings) {
        settings = settings.change()
        if (editingDefaults) {
            prefs.saveDefaultChatSettings(settings)
        } else {
            ChatSettings.apply(prefs, viewModel, settings)
            viewModel.onChatSettingsChanged()
        }
        bind()
    }

    private fun bind() {
        val root = view ?: return
        binding = true
        root.findViewById<TextView>(R.id.systemPromptValue).text = settings.systemMessage.title
        root.findViewById<TextView>(R.id.chatMemoryValue).text = memoryLabel(settings.chatMemoryCount)
        switch(R.id.reasoningSwitch).isChecked = settings.reasoning
        switch(R.id.webSearchSwitch).isChecked = settings.webSearch
        switch(R.id.toolsSwitch).isChecked = settings.tools
        switch(R.id.streamingSwitch).isChecked = settings.streaming
        switch(R.id.convoModeSwitch).isChecked = settings.conversationMode
        binding = false

        // For a chat, show only what its model can use. Defaults apply to any model.
        val model = viewModel.activeChatModel.value
        val reasoningModel = editingDefaults || viewModel.isReasoningModel(model)
        val cloudModel = editingDefaults || !viewModel.isLanModel(model)
        root.findViewById<View>(R.id.reasoningRow).show(reasoningModel)
        root.findViewById<View>(R.id.advancedReasoningRow).show(reasoningModel && !editingDefaults)
        root.findViewById<View>(R.id.webSearchRow).show(cloudModel)
        root.findViewById<View>(R.id.webSearchEngineRow).show(cloudModel)
        root.findViewById<View>(R.id.manageToolsRow).show(!editingDefaults)
        root.findViewById<View>(R.id.manageSystemPromptsRow).show(!editingDefaults)
        root.findViewById<View>(R.id.presetRow).show(!editingDefaults)
    }

    private fun pickSystemPrompt() {
        val all = listOf(prefs.getDefaultSystemMessage()) + prefs.getCustomSystemMessages()
        val current = all.indexOfFirst {
            it.title == settings.systemMessage.title && it.prompt == settings.systemMessage.prompt
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("System prompt")
            .setSingleChoiceItems(all.map { it.title }.toTypedArray(), current) { dialog, which ->
                update { copy(systemMessage = all[which]) }
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickChatMemory() {
        val counts = listOf(2, 4, 6, 8, 10, 12, 16, 20, Int.MAX_VALUE)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Chat memory")
            .setSingleChoiceItems(
                counts.map(::memoryLabel).toTypedArray(),
                counts.indexOf(settings.chatMemoryCount)
            ) { dialog, which ->
                update { copy(chatMemoryCount = counts[which]) }
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun memoryLabel(count: Int) = if (count == Int.MAX_VALUE) "All messages" else "Last $count messages"

    private fun hasToolsFolder(): Boolean {
        val treeUri = prefs.getSafFolderUri()?.toUri() ?: return false
        return requireContext().contentResolver.persistedUriPermissions.any { it.uri == treeUri && it.isReadPermission }
    }

    private fun open(fragment: Fragment) {
        parentFragmentManager.beginTransaction()
            .hide(this)
            .add(R.id.fragment_container, fragment)
            .addToBackStack(null)
            .commit()
    }

    private fun switch(id: Int) = requireView().findViewById<MaterialSwitch>(id)
    private fun View.show(visible: Boolean) { visibility = if (visible) View.VISIBLE else View.GONE }

    companion object {
        private const val ARG_DEFAULTS = "defaults"

        /** Edits the defaults for new chats instead of the open chat. */
        fun forDefaults() = ChatSettingsFragment().apply { arguments = bundleOf(ARG_DEFAULTS to true) }
    }
}
