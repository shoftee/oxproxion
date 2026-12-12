package io.github.stardomains3.oxproxion

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.PopupMenu
import androidx.appcompat.widget.SearchView
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Home screen: every chat, most recently active first with pinned chats on top.
 * Chats are saved automatically, so this is simply where they live.
 */
class SavedChatsFragment : Fragment() {

    private val viewModel: ChatViewModel by activityViewModels()
    private val savedChatsViewModel: SavedChatsViewModel by viewModels()
    private lateinit var savedChatsAdapter: SavedChatsAdapter
    private lateinit var searchView: SearchView
    private lateinit var toolbar: MaterialToolbar
    private lateinit var emptyText: TextView
    private lateinit var selectionToolbar: MaterialToolbar
    private var allSessions: List<ChatSession> = emptyList()

    /** The chats the list shows now: one section, narrowed by the search. */
    private var visibleSessions: List<ChatSession> = emptyList()

    /** The chats marked for deletion; null while chats are not being selected. */
    private var selection: Set<Long>? = null
    /** Which chats the list shows; the main list is [Section.CHATS]. */
    private enum class Section(val title: String, val emptyText: String) {
        CHATS("Chats", "No chats yet.\nTap + to start one."),
        ARCHIVED("Archived", "No archived chats"),
        ASSISTANT("Assistant chats", "No assistant chats yet.\nChats started by the digital assistant appear here.");

        fun shows(session: ChatSession) = when (this) {
            CHATS -> !session.assistant && !session.archived
            ARCHIVED -> !session.assistant && session.archived
            ASSISTANT -> session.assistant
        }
    }
    private var section = Section.CHATS
    private var query = ""
    private var searchJob: Job? = null

    private val exportChatsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { uri ->
                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        val json = savedChatsViewModel.getChatsAsJson()
                        requireContext().contentResolver.openOutputStream(uri)?.use { outputStream ->
                            outputStream.write(json.toByteArray())
                        }
                        Toast.makeText(requireContext(), "Chats exported successfully", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        Toast.makeText(requireContext(), "Error exporting chats", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private val importChatsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { uri ->
                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        val json = requireContext().contentResolver.openInputStream(uri)?.use {
                            it.bufferedReader().readText()
                        }
                        if (json != null) {
                            savedChatsViewModel.importChatsFromJson(json)
                            Toast.makeText(requireContext(), "Chats imported successfully", Toast.LENGTH_SHORT).show()
                        } else {
                            throw Exception("Failed to read file content.")
                        }
                    } catch (e: Exception) {
                        Toast.makeText(requireContext(), "Import failed. Check file format.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_saved_chats, container, false)
    }

    /** Back leaves the archive (or the assistant chats) for the main list before it leaves the app. */
    private val leaveArchiveOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = showSection(Section.CHATS)
    }

    /** Back stops selecting before it does anything else. */
    private val stopSelectingOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = select(null)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()

        val recyclerView = view.findViewById<RecyclerView>(R.id.savedChatsRecyclerView)
        toolbar = view.findViewById(R.id.toolbar)
        emptyText = view.findViewById(R.id.emptyText)
        selectionToolbar = view.findViewById(R.id.selectionToolbar)
        selection = savedInstanceState?.getLongArray(STATE_SELECTION)?.toSet()
        section = savedInstanceState?.getString(STATE_SECTION)
            ?.let { runCatching { Section.valueOf(it) }.getOrNull() } ?: Section.CHATS

        toolbar.setNavigationOnClickListener { showSection(Section.CHATS) }
        toolbar.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.action_archived -> showSection(Section.ARCHIVED)
                R.id.action_assistant_chats -> showSection(Section.ASSISTANT)
                R.id.action_select -> select(emptySet())
                R.id.action_import -> importChats()
                R.id.action_export -> exportChats()
                R.id.action_settings -> parentFragmentManager.beginTransaction()
                    .hide(this)
                    .add(R.id.fragment_container, SettingsFragment())
                    .addToBackStack(null)
                    .commit()
                else -> return@setOnMenuItemClickListener false
            }
            true
        }

        selectionToolbar.setNavigationOnClickListener { select(null) }
        selectionToolbar.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.action_select_all -> select(visibleSessions.map { it.id }.toSet())
                R.id.action_delete_selected -> confirmDeleteSelected()
                else -> return@setOnMenuItemClickListener false
            }
            true
        }

        searchView = toolbar.menu.findItem(R.id.action_search).actionView as SearchView
        searchView.queryHint = "Search chats"
        searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean = true

            override fun onQueryTextChange(newText: String?): Boolean {
                searchJob?.cancel()
                searchJob = viewLifecycleOwner.lifecycleScope.launch {
                    delay(300)
                    query = newText.orEmpty()
                    refreshList()
                }
                return true
            }
        })

        savedChatsAdapter = SavedChatsAdapter(
            onClick = { session -> if (selection == null) openSession(session) else toggleSelected(session) },
            onLongClick = { session -> toggleSelected(session) },
            onOptions = { session, anchor -> showOptionsMenu(session, anchor) }
        )
        recyclerView.adapter = savedChatsAdapter

        view.findViewById<View>(R.id.newChatFab).setOnClickListener {
            viewModel.startNewChat(useDefaults = true)
            parentFragmentManager.openChat()
        }

        savedChatsViewModel.allSessions.observe(viewLifecycleOwner) { sessions ->
            allSessions = sessions ?: emptyList()
            refreshList()
        }

        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, leaveArchiveOnBack)
        // Added later, so it is asked first.
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, stopSelectingOnBack)
        applyMode()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_SECTION, section.name)
        selection?.let { outState.putLongArray(STATE_SELECTION, it.toLongArray()) }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        // While another screen covers the list, Back belongs to that screen.
        leaveArchiveOnBack.isEnabled = !hidden && section != Section.CHATS
        stopSelectingOnBack.isEnabled = !hidden && selection != null
        // Relative times ("5 min. ago") go stale while a chat is open.
        if (!hidden) savedChatsAdapter.notifyItemRangeChanged(0, savedChatsAdapter.itemCount)
    }

    private fun openSession(session: ChatSession) {
        // The open chat may hold changes not written yet; reloading it would drop them.
        if (session.id != viewModel.getCurrentSessionId()) viewModel.loadChat(session.id)
        parentFragmentManager.openChat()
    }

    private fun showSection(section: Section) {
        this.section = section
        applyMode()
        refreshList()
    }

    private fun applyMode() {
        val main = section == Section.CHATS
        val selected = selection
        toolbar.title = section.title
        if (main) toolbar.navigationIcon = null
        else toolbar.setNavigationIcon(R.drawable.is_backarrow)
        toolbar.menu.findItem(R.id.action_archived).isVisible = main
        toolbar.menu.findItem(R.id.action_assistant_chats).isVisible = main
        // Hidden, not replaced: the search in it stays as it is, and so does the list it narrows.
        toolbar.visibility = if (selected == null) View.VISIBLE else View.GONE
        selectionToolbar.visibility = if (selected == null) View.GONE else View.VISIBLE
        if (selected != null) {
            selectionToolbar.title = if (selected.isEmpty()) "Select chats" else "${selected.size} selected"
            selectionToolbar.menu.findItem(R.id.action_delete_selected).isEnabled = selected.isNotEmpty()
        }
        leaveArchiveOnBack.isEnabled = !main && !isHidden
        stopSelectingOnBack.isEnabled = selected != null && !isHidden
        view?.findViewById<View>(R.id.newChatFab)?.visibility =
            if (main && selected == null) View.VISIBLE else View.GONE
        savedChatsAdapter.selection = selected
    }

    /** Marks [chats] for deletion; null stops selecting. */
    private fun select(chats: Set<Long>?) {
        selection = chats
        applyMode()
    }

    /** Marks or unmarks one chat, starting to select if need be. */
    private fun toggleSelected(session: ChatSession) {
        val selected = selection.orEmpty()
        select(if (session.id in selected) selected - session.id else selected + session.id)
    }

    private fun confirmDeleteSelected() {
        val chats = selection.orEmpty()
        if (chats.isEmpty()) return
        val what = if (chats.size == 1) "1 chat" else "${chats.size} chats"
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Delete $what?")
            .setMessage(if (chats.size == 1) "It will be deleted permanently." else "They will be deleted permanently.")
            .setPositiveButton("Delete") { _, _ ->
                // If the open chat is one of them, stop auto-save from writing it back.
                chats.forEach(viewModel::onSessionDeleted)
                savedChatsViewModel.deleteSessions(chats)
                select(null)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun refreshList() {
        viewLifecycleOwner.lifecycleScope.launch {
            val matches = if (query.isBlank()) {
                allSessions
            } else {
                // Title and message text; keep the list's own ordering.
                val ids = savedChatsViewModel.searchSessions(query).map { it.id }.toSet()
                allSessions.filter { it.id in ids }
            }
            val visible = matches.filter { section.shows(it) }
            visibleSessions = visible
            // A chat that left the list, deleted or filtered out, is no longer selected: what is
            // deleted is what can be seen marked.
            selection?.let { selected ->
                val stillShown = selected intersect visible.map { it.id }.toSet()
                if (stillShown != selected) select(stillShown)
            }
            savedChatsAdapter.submitList(visible)
            emptyText.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
            emptyText.text = when {
                query.isNotBlank() -> "No chats match \"$query\""
                else -> section.emptyText
            }
        }
    }

    private fun exportChats() {
        if (allSessions.isEmpty()) {
            Toast.makeText(requireContext(), "No chats to export.", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "openchat_backup.json")
        }
        exportChatsLauncher.launch(intent)
    }

    private fun importChats() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
        }
        importChatsLauncher.launch(intent)
    }

    private fun showOptionsMenu(session: ChatSession, anchor: View) {
        PopupMenu(requireContext(), anchor).apply {
            menu.add(if (session.pinned) "Unpin" else "Pin").setOnMenuItemClickListener {
                savedChatsViewModel.setPinned(session.id, !session.pinned); true
            }
            menu.add("Rename").setOnMenuItemClickListener { showRenameDialog(session); true }
            // Assistant chats have their own list; archiving would not move them.
            if (!session.assistant) {
                menu.add(if (session.archived) "Unarchive" else "Archive").setOnMenuItemClickListener {
                    savedChatsViewModel.setArchived(session.id, !session.archived); true
                }
            }
            menu.add("Delete").setOnMenuItemClickListener { showDeleteConfirmationDialog(session); true }
        }.show()
    }

    private fun showRenameDialog(session: ChatSession) {
        val content = layoutInflater.inflate(R.layout.dialog_rename_chat, null)
        val edit = content.findViewById<TextInputEditText>(R.id.renameEdit)
        edit.setText(session.title)
        edit.setSelection(session.title.length)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Rename chat")
            .setView(content)
            .setPositiveButton("Rename") { _, _ ->
                val newTitle = edit.text?.toString()?.trim().orEmpty()
                if (newTitle.isNotBlank()) savedChatsViewModel.updateSessionTitle(session.id, newTitle)
            }
            .setNegativeButton("Cancel", null)
            .show()
        edit.requestFocus()
    }

    private fun showDeleteConfirmationDialog(session: ChatSession) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Delete chat?")
            .setMessage("\"${session.title}\" will be deleted permanently.")
            .setPositiveButton("Delete") { _, _ ->
                // If it is the open chat, stop auto-save from writing it back.
                viewModel.onSessionDeleted(session.id)
                savedChatsViewModel.deleteSession(session.id)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private companion object {
        const val STATE_SECTION = "section"
        const val STATE_SELECTION = "selection"
    }
}
