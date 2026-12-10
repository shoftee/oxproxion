package io.github.stardomains3.oxproxion


import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.widget.PopupMenu
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch


class PresetsListFragment : Fragment() {

    private lateinit var viewModel: ChatViewModel
    private lateinit var repository: PresetRepository
    private lateinit var adapter: PresetAdapter

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        return inflater.inflate(R.layout.fragment_presets_list, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        view.applyEdgeToEdgeInsets()
        view.setupSettingsRows()
        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        val recycler = view.findViewById<RecyclerView>(R.id.recyclerViewPresets)
        val fab = view.findViewById<FloatingActionButton>(R.id.fabAddPreset)
        setupClearChatSwitch()
        toolbar.setNavigationOnClickListener {
            parentFragmentManager.popBackStack()
        }

        viewModel = ViewModelProvider(requireActivity())[ChatViewModel::class.java]
        repository = PresetRepository(requireContext())

        adapter = PresetAdapter(
            describe = ::describe,
            onItemClicked = { preset ->
                if (applyPresetSafely(preset)) {
                    parentFragmentManager.popBackStack()
                }
            },
            onMenuClicked = ::showPresetMenu
        )

        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.adapter = adapter

        // Add drag and drop functionality
        val callback = object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN,
            0
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val from = viewHolder.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false

                adapter.move(from, to)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                // No-op
            }

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                // Persist the new order when drag is released
                repository.saveAll(adapter.getItems())
            }
        }
        val itemTouchHelper = ItemTouchHelper(callback)
        itemTouchHelper.attachToRecyclerView(recycler)

        fab.setOnClickListener { openEditor(null) }

        refresh()
    }

    private fun refresh() {
        // Load presets in saved order (no sorting)
        val presets = repository.getAll()
        adapter.update(presets)
        view?.findViewById<View>(R.id.emptyText)?.visibility = if (presets.isEmpty()) View.VISIBLE else View.GONE
    }

    /** "Model · System prompt", plus the memory limit when there is one. */
    private fun describe(preset: Preset): String {
        val models = viewModel.getBuiltInModels() + SharedPreferencesHelper(requireContext()).getCustomModels()
        val model = models.find { it.apiIdentifier.equals(preset.modelIdentifier, ignoreCase = true) }?.displayName
            ?: "Missing: ${preset.modelIdentifier}"
        val parts = mutableListOf(model, preset.systemMessage.title)
        if (preset.chatMemoryCount != Int.MAX_VALUE) parts += "Last ${preset.chatMemoryCount} messages"
        return parts.joinToString(" \u00b7 ")
    }

    private fun showPresetMenu(anchor: View, preset: Preset) {
        val popup = PopupMenu(requireContext(), anchor)
        popup.menu.add(0, MENU_EDIT, 0, "Edit")
        popup.menu.add(0, MENU_DELETE, 1, "Delete")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_EDIT -> openEditor(preset)
                MENU_DELETE -> confirmDelete(preset)
            }
            true
        }
        popup.show()
    }

    private fun confirmDelete(preset: Preset) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Delete preset?")
            .setMessage("\"${preset.title}\" will be deleted.")
            .setPositiveButton("Delete") { _, _ ->
                repository.deleteById(preset.id)
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openEditor(preset: Preset?) {
        parentFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, PresetEditFragment.newInstance(preset))
            .addToBackStack(null)
            .commit()
    }
    private fun setupClearChatSwitch() {
        val switch = view?.findViewById<MaterialSwitch>(R.id.switchClearChat)  // Updated type
        switch?.apply {
            // Restore state from SharedPreferences
            val sharedPrefs = SharedPreferencesHelper(requireContext())
            isChecked = sharedPrefs.getClearChatDefault2()

            setOnCheckedChangeListener { _, isChecked -> sharedPrefs.saveClearChatDefault2(isChecked) }
        }
    }
    private fun applyPresetSafely(preset: Preset): Boolean {
        val allModels = (viewModel.getBuiltInModels() + SharedPreferencesHelper(requireContext()).getCustomModels()).distinctBy { it.apiIdentifier.lowercase() }
        val selectedModel = allModels.find { it.apiIdentifier.equals(preset.modelIdentifier, ignoreCase = true) }
        if (selectedModel == null) {
            Toast.makeText(requireContext(), "Preset not applied: model \"${preset.modelIdentifier}\" no longer exists.", Toast.LENGTH_LONG).show()
            return false
        }

        val allMessages = listOf(SharedPreferencesHelper(requireContext()).getDefaultSystemMessage()) + SharedPreferencesHelper(requireContext()).getCustomSystemMessages()
        val existsMessage = allMessages.any { it.title == preset.systemMessage.title && it.prompt == preset.systemMessage.prompt }
        if (!existsMessage) {
            Toast.makeText(requireContext(), "Preset not applied: its system prompt no longer exists.", Toast.LENGTH_LONG).show()
            return false
        }

        PresetManager.applyPreset(requireContext(), viewModel, preset)
        val sharedPrefs = SharedPreferencesHelper(requireContext())
        if (sharedPrefs.getClearChatDefault2()) {
            viewModel.startNewChat()
        }
       /* if (ForegroundService.isRunningForeground && SharedPreferencesHelper(requireContext()).getNotiPreference()) {
            val displayName = viewModel.getModelDisplayName(preset.title)
            ForegroundService.updateNotificationStatusSilently(displayName, "Preset Applied")
        }*/

       // Toast.makeText(requireContext(), "Preset applied: ${preset.title}", Toast.LENGTH_SHORT).show()
        return true
    }

    companion object {
        private const val MENU_EDIT = 1
        private const val MENU_DELETE = 2
    }
}
