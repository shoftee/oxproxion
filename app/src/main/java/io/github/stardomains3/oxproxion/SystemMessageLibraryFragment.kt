package io.github.stardomains3.oxproxion

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.PopupMenu
import androidx.appcompat.widget.SearchView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.util.Collections

/**
 * The saved system prompts. Tapping one makes it the prompt of the open chat, or of new chats
 * when opened with [forDefaults]; when opened with [forManaging], tapping one opens it for
 * editing instead. The row menu edits or deletes it.
 */
class SystemMessageLibraryFragment : Fragment() {

    private val editingDefaults get() = arguments?.getBoolean(ARG_DEFAULTS) == true

    /** Opened from Settings: no chat's prompt is being chosen. */
    private val managing get() = arguments?.getBoolean(ARG_MANAGE) == true

    private lateinit var systemMessageAdapter: SystemMessageAdapter
    private lateinit var sharedPreferencesHelper: SharedPreferencesHelper
    private val systemMessages = mutableListOf<SystemMessage>()
    private lateinit var searchView: SearchView  // Reference to SearchView
    private val allSystemMessages = mutableListOf<SystemMessage>()  // Store full list for filtering

    private val exportSystemMessagesLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { uri ->
                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        val customMessages = sharedPreferencesHelper.getCustomSystemMessages()
                        val defaultMessage = sharedPreferencesHelper.getDefaultSystemMessage()

                        // Create a new list with default message first, then custom messages
                        val allMessages = mutableListOf<SystemMessage>().apply {
                            // Add default message without the isDefault property
                            add(SystemMessage(defaultMessage.title, defaultMessage.prompt))
                            addAll(customMessages)
                        }

                        val json = Json.encodeToString(allMessages)
                        requireContext().contentResolver.openOutputStream(uri)?.use { outputStream ->
                            outputStream.write(json.toByteArray())
                        }
                        Toast.makeText(requireContext(), "System prompts exported", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        Toast.makeText(requireContext(), "Could not export system prompts", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private val importSystemMessagesLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { uri ->
                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        val jsonString = requireContext().contentResolver.openInputStream(uri)?.use {
                            it.bufferedReader().readText()
                        }
                        if (jsonString != null) {
                            val importedMessages = Json.decodeFromString<List<SystemMessage>>(jsonString)
                            val currentMessages = sharedPreferencesHelper.getCustomSystemMessages().toMutableList()
                            // Fetch the single default message for duplicate checking
                            val defaultMessage = sharedPreferencesHelper.getDefaultSystemMessage()

                            importedMessages.forEach { importedMessage ->
                                // Check for duplicates against current custom messages AND the single default message
                                val isDuplicateInCustoms = currentMessages.any { it.title == importedMessage.title }
                                val isDuplicateInDefault = (importedMessage.title == defaultMessage.title)

                                if (!isDuplicateInCustoms && !isDuplicateInDefault) {
                                    currentMessages.add(importedMessage)
                                }
                                // Optional: Log skipped duplicates
                            }
                            sharedPreferencesHelper.saveCustomSystemMessages(currentMessages)
                            loadSystemMessages()
                            Toast.makeText(requireContext(), "System prompts imported", Toast.LENGTH_SHORT).show()
                        } else {
                            throw Exception("Failed to read file content.")
                        }
                    } catch (e: SerializationException) {
                        Toast.makeText(requireContext(), "Import failed. Check file format.", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        Toast.makeText(requireContext(), "Import failed.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_system_message_library, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        sharedPreferencesHelper = SharedPreferencesHelper(requireContext())

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener {
            parentFragmentManager.popBackStack()
        }
        val searchItem = toolbar.menu.findItem(R.id.action_search)
        if (searchItem != null) {
            searchView = searchItem.actionView as SearchView
            searchView.queryHint = "Search prompts"
            searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
                override fun onQueryTextSubmit(query: String?): Boolean {
                    return true
                }

                override fun onQueryTextChange(newText: String?): Boolean {
                    filterSystemMessages(newText ?: "")  // Filter on every keystroke (no debounce)
                    return true
                }
            })
        } else {
            Toast.makeText(requireContext(), "Search not available", Toast.LENGTH_SHORT).show()
        }
        toolbar.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.action_import -> {
                    importSystemMessages()
                    true
                }
                R.id.action_export -> {
                    exportSystemMessages()
                    true
                }
                else -> false
            }
        }

        setupRecyclerView(view)
        loadSystemMessages()

        view.findViewById<FloatingActionButton>(R.id.fab_add_system_message).setOnClickListener {
            parentFragmentManager.beginTransaction()
                .hide(this)
                .add(R.id.fragment_container, AddEditSystemMessageFragment())
                .addToBackStack(null)
                .commit()
        }
    }

    private fun exportSystemMessages() {
        if (sharedPreferencesHelper.getCustomSystemMessages().isEmpty()) {
            Toast.makeText(requireContext(), "No saved system prompts to export", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "system_prompts.json")
        }
        exportSystemMessagesLauncher.launch(intent)
    }

    private fun importSystemMessages() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
        }
        importSystemMessagesLauncher.launch(intent)
    }

    private fun setupRecyclerView(view: View) {
        val selectedMessage = currentSelection()
        val recyclerView = view.findViewById<RecyclerView>(R.id.system_message_recycler_view)
        systemMessageAdapter = SystemMessageAdapter(systemMessages, selectedMessage,
            onItemClick = { systemMessage ->
                if (managing) {
                    navigateToEditScreen(systemMessage)
                } else {
                    saveSelection(systemMessage)
                    systemMessageAdapter.selectedMessage = systemMessage
                    systemMessageAdapter.notifyDataSetChanged()
                    view.postDelayed({
                        parentFragmentManager.popBackStack()
                    }, 200)
                }
            },
            onOptions = ::showOptionsMenu
        )

        recyclerView.apply {
            layoutManager = LinearLayoutManager(context)
            adapter = systemMessageAdapter

            // Drag-and-drop reordering (customs only; default fixed at top)
            val callback = object : ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP or ItemTouchHelper.DOWN,
                0
            ) {
                override fun onMove(
                    recyclerView: RecyclerView,
                    viewHolder: RecyclerView.ViewHolder,
                    target: RecyclerView.ViewHolder
                ): Boolean {
                    val fromPos = viewHolder.bindingAdapterPosition
                    val toPos = target.bindingAdapterPosition

                    // Only allow reordering if both are custom (index > 0)
                    if (fromPos > 0 && toPos > 0) {
                        Collections.swap(systemMessages, fromPos, toPos)

                        // Keep allSystemMessages in sync with the new order
                        if (allSystemMessages.size == systemMessages.size) {
                            Collections.swap(allSystemMessages, fromPos, toPos)
                        }

                        systemMessageAdapter.notifyItemMoved(fromPos, toPos)

                        // Persist: Save reordered customs (skip default at index 0)
                        val customs = systemMessages.drop(1).toMutableList()
                        sharedPreferencesHelper.saveCustomSystemMessages(customs)
                        return true
                    }
                    return false
                }

                override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                    // No swipe
                }

                override fun getMovementFlags(
                    recyclerView: RecyclerView,
                    viewHolder: RecyclerView.ViewHolder
                ): Int {
                    // Disable dragging if a search filter is currently active to prevent overwriting unfiltered items
                    val isFiltering = ::searchView.isInitialized && searchView.query.isNotEmpty()

                    return if (!isFiltering && viewHolder.bindingAdapterPosition > 0) {
                        makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0)
                    } else {
                        0
                    }
                }
            }

            val itemTouchHelper = ItemTouchHelper(callback)
            itemTouchHelper.attachToRecyclerView(recyclerView)
        }
    }

    /** The prompt this screen picks for: the open chat's, the new-chat default, or none. */
    private fun currentSelection(): SystemMessage? = when {
        managing -> null
        editingDefaults -> sharedPreferencesHelper.getDefaultChatSettings().systemMessage
        else -> sharedPreferencesHelper.getSelectedSystemMessage()
    }

    /** The default prompt can be edited but not deleted. */
    private fun showOptionsMenu(anchor: View, systemMessage: SystemMessage) {
        PopupMenu(requireContext(), anchor).apply {
            menu.add("Edit").setOnMenuItemClickListener { navigateToEditScreen(systemMessage); true }
            if (!systemMessage.isDefault) {
                menu.add("Delete").setOnMenuItemClickListener { showDeleteConfirmationDialog(systemMessage); true }
            }
        }.show()
    }

    private fun saveSelection(message: SystemMessage) {
        if (editingDefaults) {
            sharedPreferencesHelper.saveDefaultChatSettings(
                sharedPreferencesHelper.getDefaultChatSettings().copy(systemMessage = message)
            )
        } else {
            sharedPreferencesHelper.saveSelectedSystemMessage(message)
        }
    }

    private fun navigateToEditScreen(systemMessage: SystemMessage) {
        val fragment = AddEditSystemMessageFragment().apply {
            arguments = Bundle().apply {
                putString(AddEditSystemMessageFragment.ARG_TITLE, systemMessage.title)
                putString(AddEditSystemMessageFragment.ARG_PROMPT, systemMessage.prompt)
                putBoolean(AddEditSystemMessageFragment.ARG_IS_DEFAULT, systemMessage.isDefault)
            }
        }
        parentFragmentManager.beginTransaction()
            .hide(this)
            .add(R.id.fragment_container, fragment)
            .addToBackStack(null)
            .commit()
    }
    override fun onResume() {
        super.onResume()
        refreshList()
    }

    /** Coming back from the editor, which is stacked on top with hide/add. */
    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) refreshList()
    }

    private fun refreshList() {
        if (::systemMessageAdapter.isInitialized) {
            systemMessageAdapter.selectedMessage = currentSelection()
            loadSystemMessages()
        }
    }
    private fun loadSystemMessages() {
        systemMessages.clear()
        allSystemMessages.clear()  // Clear the full list too
        val defaultMessage = sharedPreferencesHelper.getDefaultSystemMessage()
        val customMessages = sharedPreferencesHelper.getCustomSystemMessages()

        systemMessages.add(defaultMessage)
        systemMessages.addAll(customMessages)

        allSystemMessages.add(defaultMessage)  // Populate the full list
        allSystemMessages.addAll(customMessages)

        // Apply search filter only if searchView is initialized
        if (::searchView.isInitialized) {
            filterSystemMessages(searchView.query.toString())
        } else {
            systemMessageAdapter.notifyDataSetChanged()  // Fallback for non-search calls
        }
    }

    private fun filterSystemMessages(query: String) {
        if (allSystemMessages.isNotEmpty()) {
            // Use the full list for filtering
            val filteredMessages = if (query.isEmpty()) {
                allSystemMessages
            } else {
                allSystemMessages.filter { message ->
                    message.title.contains(query, ignoreCase = true) ||
                            message.prompt.contains(query, ignoreCase = true)
                }
            }
            systemMessages.clear()
            systemMessages.addAll(filteredMessages)
        }
        systemMessageAdapter.notifyDataSetChanged()
        view?.findViewById<View>(R.id.emptyText)?.visibility =
            if (systemMessages.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showDeleteConfirmationDialog(systemMessage: SystemMessage) {
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle("Delete prompt?")
            .setMessage("\"${systemMessage.title}\" will be deleted.")
            .setPositiveButton("Delete") { _, _ ->
                deleteSystemMessage(systemMessage)
            }
            .setNegativeButton("Cancel", null)
            .create()

        dialog.show()
    }

    private fun deleteSystemMessage(systemMessage: SystemMessage) {
        val customMessages = sharedPreferencesHelper.getCustomSystemMessages().toMutableList()

        // Find the item matching title and prompt, ignoring UI states like isExpanded
        val indexToRemove = customMessages.indexOfFirst {
            it.title == systemMessage.title && it.prompt == systemMessage.prompt
        }

        if (indexToRemove != -1) {
            customMessages.removeAt(indexToRemove)
            sharedPreferencesHelper.saveCustomSystemMessages(customMessages)

            // If the deleted prompt was in use here, fall back to the default prompt.
            val currentSelected = currentSelection()
            if (currentSelected != null &&
                currentSelected.title == systemMessage.title && currentSelected.prompt == systemMessage.prompt
            ) {
                val defaultMessage = sharedPreferencesHelper.getDefaultSystemMessage()
                saveSelection(defaultMessage)
                systemMessageAdapter.selectedMessage = defaultMessage
            }

            // This will now reliably trigger and refresh the UI!
            loadSystemMessages()
        }
    }

    companion object {
        private const val ARG_DEFAULTS = "defaults"
        private const val ARG_MANAGE = "manage"

        /** Picks the system prompt for new chats instead of the open chat. */
        fun forDefaults() = SystemMessageLibraryFragment().apply { arguments = Bundle().apply { putBoolean(ARG_DEFAULTS, true) } }

        /** Views and edits the prompts without choosing one for any chat. */
        fun forManaging() = SystemMessageLibraryFragment().apply { arguments = Bundle().apply { putBoolean(ARG_MANAGE, true) } }
    }
}
