package io.github.stardomains3.oxproxion

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SearchView
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton

class BotModelPickerFragment : Fragment() {

    private lateinit var adapter: BotModelAdapter
    private var models = mutableListOf<LlmModel>()
    private lateinit var chatViewModel: ChatViewModel
    private lateinit var sharedPreferencesHelper: SharedPreferencesHelper
    private lateinit var searchView: SearchView
    private var filteredModels: MutableList<LlmModel> = mutableListOf()

    private lateinit var toolbar: MaterialToolbar
    private lateinit var emptyText: TextView

    private var currentFilterType: FilterType = FilterType.ALL
    private var currentSortOrder: SortOrder = SortOrder.ALPHABETICAL

    enum class FilterType { ALL, VISION, TRANSCRIPTION }
    enum class SortOrder { ALPHABETICAL, BY_DATE }

    companion object {
        const val TAG = "BotModelPickerFragment"
        const val RESULT_MODEL = "model"

        /** Result sent to the chat when a model is picked for it; the bundle holds [RESULT_MODEL]. */
        const val CHAT_MODEL_REQUEST = "chat_model_selected"
        private const val EDIT_MODEL_REQUEST = "picker_edit_model"
        private const val ARG_REQUEST_KEY = "request_key"
        private const val ARG_TITLE = "title"
        private const val ARG_CURRENT = "current"
        private const val ARG_DEFAULT_DETAIL = "default_detail"

        /**
         * Picks the model of a setting instead of the chat's. The choice comes back as a
         * fragment result under [requestKey], with [RESULT_MODEL] set to the model ID, or to ""
         * for the pinned Default entry ([defaultDetail] describes what Default means).
         */
        fun forSetting(
            requestKey: String,
            title: String,
            current: String,
            defaultDetail: String,
        ) = BotModelPickerFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_REQUEST_KEY, requestKey)
                putString(ARG_TITLE, title)
                putString(ARG_CURRENT, current)
                putString(ARG_DEFAULT_DETAIL, defaultDetail)
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.bottom_sheet_model_picker, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        chatViewModel = ViewModelProvider(requireActivity())[ChatViewModel::class.java]
        sharedPreferencesHelper = SharedPreferencesHelper(requireContext())

        val recyclerView = view.findViewById<RecyclerView>(R.id.recyclerViewModels)
        toolbar = view.findViewById(R.id.toolbar)
        emptyText = view.findViewById(R.id.emptyText)
        val fabAddModel = view.findViewById<FloatingActionButton>(R.id.fabAddModel)
        val typeChips = view.findViewById<ChipGroup>(R.id.typeChipGroup)

        currentSortOrder = sharedPreferencesHelper.getBotModelPickerSortOrder()
        currentFilterType = runCatching { FilterType.valueOf(sharedPreferencesHelper.getBotPickerFilterType()) }
            .getOrDefault(FilterType.ALL)

        // A group with nothing checked means "no restriction", so there is no "All" chip.
        val typeIds = mapOf(
            R.id.filterVisionButton to FilterType.VISION,
            R.id.filterTranscriptionButton to FilterType.TRANSCRIPTION
        )

        typeIds.entries.firstOrNull { it.value == currentFilterType }?.let { typeChips.check(it.key) }

        parentFragmentManager.setFragmentResultListener(EDIT_MODEL_REQUEST, viewLifecycleOwner) { _, result ->
            val [model, replaced] = EditModelDialogFragment.readResult(result) ?: return@setFragmentResultListener
            if (replaced == null) addModel(model) else updateModel(replaced, model)
        }
        val requestKey = arguments?.getString(ARG_REQUEST_KEY)
        arguments?.getString(ARG_TITLE)?.let { toolbar.title = it }
        fun deliver(modelId: String) {
            if (requestKey != null) {
                parentFragmentManager.setFragmentResult(requestKey, Bundle().apply { putString(RESULT_MODEL, modelId) })
            } else {
                parentFragmentManager.setFragmentResult(
                    CHAT_MODEL_REQUEST,
                    Bundle().apply { putString(RESULT_MODEL, modelId) }
                )
            }
            parentFragmentManager.popBackStack()
        }
        val currentModelId =
            if (requestKey != null) arguments?.getString(ARG_CURRENT) else sharedPreferencesHelper.getPreferenceModelnew()
        if (requestKey != null) {
            val row = view.findViewById<View>(R.id.defaultModelRow)
            row.visibility = View.VISIBLE
            row.findViewById<TextView>(R.id.textModelName).text = "Default"
            row.findViewById<TextView>(R.id.textModelDetail).text = arguments?.getString(ARG_DEFAULT_DETAIL)
            row.findViewById<ImageView>(R.id.iconModelType).setImageResource(R.drawable.ic_person)
            row.findViewById<View>(R.id.iconSelected).visibility =
                if (currentModelId.isNullOrBlank()) View.VISIBLE else View.GONE
            row.findViewById<View>(R.id.iconEdit).visibility = View.GONE
            row.setOnClickListener { deliver("") }
        }

        toolbar.setNavigationOnClickListener { parentFragmentManager.popBackStack() }
        toolbar.menu.findItem(
            if (currentSortOrder == SortOrder.BY_DATE) R.id.sort_newest else R.id.sort_alphabetical
        ).isChecked = true
        toolbar.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.sort_alphabetical, R.id.sort_newest -> {
                    menuItem.isChecked = true
                    currentSortOrder =
                        if (menuItem.itemId == R.id.sort_newest) SortOrder.BY_DATE else SortOrder.ALPHABETICAL
                    sharedPreferencesHelper.saveBotModelPickerSortOrder(currentSortOrder)
                    filterAndSortModels(searchView.query.toString())
                    true
                }
                R.id.action_lan_models -> {
                    parentFragmentManager.beginTransaction()
                        .replace(android.R.id.content, LanModelsFragment())
                        .addToBackStack(null).commit()
                    true
                }
                else -> false
            }
        }

        val searchItem = toolbar.menu.findItem(R.id.action_search)
        searchView = searchItem.actionView as SearchView
        searchView.queryHint = "Search models"
        searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean = true
            override fun onQueryTextChange(newText: String?): Boolean {
                filterAndSortModels(newText ?: "")
                return true
            }
        })

        typeChips.setOnCheckedStateChangeListener { _, checked ->
            currentFilterType = typeIds[checked.firstOrNull()] ?: FilterType.ALL
            sharedPreferencesHelper.saveBotPickerFilterType(currentFilterType.name)
            filterAndSortModels(searchView.query.toString())
        }

        // Adapter and Observer setup
        adapter = BotModelAdapter(filteredModels, currentModelId,
            onItemClicked = { selectedModel -> deliver(selectedModel.apiIdentifier) },
            onItemEdit = { showEditModelDialog(it) },
            onItemDelete = { showDeleteConfirmationDialog(it) }
        )
        recyclerView.adapter = adapter

        chatViewModel.customModelsUpdated.observe(viewLifecycleOwner) { event ->
            event.getContentIfNotHandled()?.let {
                loadModels()
            }
        }

        loadModels()
        fabAddModel.setOnClickListener { showAddModelDialog() }
    }

    private fun loadModels() {
        models.clear()
        models.addAll(sharedPreferencesHelper.getCustomModels())
        filterAndSortModels(searchView.query.toString())
    }

    private fun filterAndSortModels(query: String) {
        var tempFiltered = models.toMutableList()

        tempFiltered = when (currentFilterType) {
            FilterType.ALL -> tempFiltered
            FilterType.VISION -> tempFiltered.filter { it.isVisionCapable }.toMutableList()
            FilterType.TRANSCRIPTION -> tempFiltered.filter { it.isTranscription }.toMutableList()
        }

        if (query.isNotEmpty()) {
            tempFiltered = tempFiltered.filter {
                it.displayName.contains(query, ignoreCase = true) || it.apiIdentifier.contains(query, ignoreCase = true)
            }.toMutableList()
        }

        when (currentSortOrder) {
            SortOrder.ALPHABETICAL -> tempFiltered.sortBy { it.displayName.lowercase() }
            SortOrder.BY_DATE -> tempFiltered.sortByDescending { it.created }
        }

        filteredModels = tempFiltered
        adapter.updateModels(filteredModels)
        emptyText.text =
            if (models.isEmpty()) "No models yet. Add them from Browse LAN models in the menu." else "No models match"
        emptyText.visibility = if (filteredModels.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showAddModelDialog() {
        EditModelDialogFragment.add(EDIT_MODEL_REQUEST).show(parentFragmentManager, "add_model_dialog")
    }

    private fun showEditModelDialog(modelToEdit: LlmModel) {
        EditModelDialogFragment.edit(EDIT_MODEL_REQUEST, modelToEdit).show(parentFragmentManager, "edit_model_dialog")
    }

    private fun showDeleteConfirmationDialog(model: LlmModel) {
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle("Delete Model")
            .setMessage("Are you sure you want to delete '${model.displayName}'?")
            .setPositiveButton("Delete") { _, _ -> deleteModel(model) }
            .setNegativeButton("Cancel", null)
            .create()

        dialog.show()
    }


    private fun addModel(model: LlmModel) {
        if (models.any { it.apiIdentifier.equals(model.apiIdentifier, ignoreCase = true) }) {
            Toast.makeText(context, "Model exists.", Toast.LENGTH_SHORT).show()
        } else {
            models.add(model)
            saveCustomModels()
            filterAndSortModels(searchView.query.toString())
        }
    }

    private fun updateModel(oldModel: LlmModel, newModel: LlmModel) {
        val index = models.indexOfFirst { it.apiIdentifier == oldModel.apiIdentifier }
        if (index != -1) {
            models[index] = newModel
            saveCustomModels()

            val currentActiveId = sharedPreferencesHelper.getPreferenceModelnew()

            if (oldModel.apiIdentifier == currentActiveId) {
                sharedPreferencesHelper.savePreferenceModelnewchat(newModel.apiIdentifier)
                chatViewModel.setModel(newModel.apiIdentifier)
            } else if (newModel.apiIdentifier == currentActiveId) {
                chatViewModel.setModel(newModel.apiIdentifier)
            }

            filterAndSortModels(searchView.query.toString())
        }
    }

    private fun deleteModel(model: LlmModel) {
        if (model.apiIdentifier == sharedPreferencesHelper.getPreferenceModelnew()) {
            // Nothing takes its place: the chat asks for a model until one is chosen.
            sharedPreferencesHelper.savePreferenceModelnewchat("")
            chatViewModel.setModel("")
            adapter.updateCurrentModel("")
        }
        models.remove(model)
        saveCustomModels()
        filterAndSortModels(searchView.query.toString())
    }

    private fun saveCustomModels() = sharedPreferencesHelper.saveCustomModels(models)
}
