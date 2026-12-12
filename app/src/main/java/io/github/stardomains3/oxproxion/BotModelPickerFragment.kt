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

    var onModelSelected: ((String) -> Unit)? = null
    private lateinit var adapter: BotModelAdapter
    private var models = mutableListOf<LlmModel>()
    private lateinit var chatViewModel: ChatViewModel
    private lateinit var sharedPreferencesHelper: SharedPreferencesHelper
    private lateinit var searchView: SearchView
    private var filteredModels: MutableList<LlmModel> = mutableListOf()

    private lateinit var toolbar: MaterialToolbar
    private lateinit var emptyText: TextView

    private var currentFilterType: FilterType = FilterType.ALL
    private var currentCostFilter: CostFilter = CostFilter.ALL
    private var currentSourceFilter: SourceFilter = SourceFilter.ALL
    private var currentSortOrder: SortOrder = SortOrder.ALPHABETICAL

    enum class FilterType { ALL, VISION, IMAGE_GEN, TRANSCRIPTION }
    enum class CostFilter { ALL, FREE, PAID }
    enum class SourceFilter { ALL, LAN, CLOUD }
    enum class SortOrder { ALPHABETICAL, BY_DATE }

    companion object {
        const val TAG = "BotModelPickerFragment"
        const val RESULT_MODEL = "model"
        private const val ARG_REQUEST_KEY = "request_key"
        private const val ARG_TITLE = "title"
        private const val ARG_CURRENT = "current"
        private const val ARG_DEFAULT_DETAIL = "default_detail"
        private const val ARG_LAN_ONLY = "lan_only"

        /**
         * Picks the model of a setting instead of the chat's. The choice comes back as a
         * fragment result under [requestKey], with [RESULT_MODEL] set to the model ID, or to ""
         * for the pinned Default entry ([defaultDetail] describes what Default means).
         * [lanOnly] limits the list to LAN models and hides the LAN/Cloud chips.
         */
        fun forSetting(
            requestKey: String,
            title: String,
            current: String,
            defaultDetail: String,
            lanOnly: Boolean,
        ) = BotModelPickerFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_REQUEST_KEY, requestKey)
                putString(ARG_TITLE, title)
                putString(ARG_CURRENT, current)
                putString(ARG_DEFAULT_DETAIL, defaultDetail)
                putBoolean(ARG_LAN_ONLY, lanOnly)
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
        val costChips = view.findViewById<ChipGroup>(R.id.costChipGroup)
        val sourceChips = view.findViewById<ChipGroup>(R.id.sourceChipGroup)

        currentSortOrder = sharedPreferencesHelper.getBotModelPickerSortOrder()
        currentFilterType = runCatching { FilterType.valueOf(sharedPreferencesHelper.getBotPickerFilterType()) }
            .getOrDefault(FilterType.ALL)
        currentCostFilter = runCatching { CostFilter.valueOf(sharedPreferencesHelper.getBotPickerCostFilter()) }
            .getOrDefault(CostFilter.ALL)
        currentSourceFilter = runCatching { SourceFilter.valueOf(sharedPreferencesHelper.getBotPickerSourceFilter()) }
            .getOrDefault(SourceFilter.ALL)

        // A group with nothing checked means "no restriction", so there is no "All" chip.
        val typeIds = mapOf(
            R.id.filterVisionButton to FilterType.VISION,
            R.id.filterImageGenButton to FilterType.IMAGE_GEN,
            R.id.filterTranscriptionButton to FilterType.TRANSCRIPTION
        )
        val costIds = mapOf(R.id.costFilterFreeButton to CostFilter.FREE, R.id.costFilterPaidButton to CostFilter.PAID)
        val sourceIds = mapOf(R.id.sourceFilterLanButton to SourceFilter.LAN, R.id.sourceFilterCloudButton to SourceFilter.CLOUD)

        typeIds.entries.firstOrNull { it.value == currentFilterType }?.let { typeChips.check(it.key) }
        costIds.entries.firstOrNull { it.value == currentCostFilter }?.let { costChips.check(it.key) }
        sourceIds.entries.firstOrNull { it.value == currentSourceFilter }?.let { sourceChips.check(it.key) }

        val requestKey = arguments?.getString(ARG_REQUEST_KEY)
        if (arguments?.getBoolean(ARG_LAN_ONLY) == true) {
            currentSourceFilter = SourceFilter.LAN
            sourceChips.visibility = View.GONE
            view.findViewById<View>(R.id.sourceDivider).visibility = View.GONE
        }
        arguments?.getString(ARG_TITLE)?.let { toolbar.title = it }
        fun deliver(modelId: String) {
            if (requestKey != null) {
                parentFragmentManager.setFragmentResult(requestKey, Bundle().apply { putString(RESULT_MODEL, modelId) })
            } else {
                onModelSelected?.invoke(modelId)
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
                R.id.action_open_router_models -> {
                    parentFragmentManager.beginTransaction()
                        .replace(android.R.id.content, OpenRouterModelsFragment())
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
        costChips.setOnCheckedStateChangeListener { _, checked ->
            currentCostFilter = costIds[checked.firstOrNull()] ?: CostFilter.ALL
            sharedPreferencesHelper.saveBotPickerCostFilter(currentCostFilter.name)
            filterAndSortModels(searchView.query.toString())
        }
        sourceChips.setOnCheckedStateChangeListener { _, checked ->
            currentSourceFilter = sourceIds[checked.firstOrNull()] ?: SourceFilter.ALL
            sharedPreferencesHelper.saveBotPickerSourceFilter(currentSourceFilter.name)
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
        val builtInModels = getModelsList()
        val customModels = sharedPreferencesHelper.getCustomModels()
        models.clear()
        models.addAll(builtInModels)
        models.addAll(customModels)
        filterAndSortModels(searchView.query.toString())
    }

    private fun filterAndSortModels(query: String) {
        var tempFiltered = models.toMutableList()

        tempFiltered = when (currentFilterType) {
            FilterType.ALL -> tempFiltered
            FilterType.VISION -> tempFiltered.filter { it.isVisionCapable }.toMutableList()
            FilterType.IMAGE_GEN -> tempFiltered.filter { it.isImageGenerationCapable }.toMutableList()
            FilterType.TRANSCRIPTION -> tempFiltered.filter { it.isTranscription }.toMutableList()
        }

        tempFiltered = when (currentCostFilter) {
            CostFilter.ALL -> tempFiltered
            CostFilter.FREE -> tempFiltered.filter { it.isFree }.toMutableList()
            CostFilter.PAID -> tempFiltered.filter { !it.isFree }.toMutableList()
        }

        tempFiltered = when (currentSourceFilter) {
            SourceFilter.ALL -> tempFiltered
            SourceFilter.LAN -> tempFiltered.filter { it.isLANModel }.toMutableList()
            SourceFilter.CLOUD -> tempFiltered.filter { !it.isLANModel }.toMutableList()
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
        emptyText.visibility = if (filteredModels.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showAddModelDialog() {
        val dialog = EditModelDialogFragment()
        dialog.onModelAdded = { addModel(it) }
        dialog.show(parentFragmentManager, "add_model_dialog")
    }

    private fun showEditModelDialog(modelToEdit: LlmModel) {
        val dialog = EditModelDialogFragment().apply {
            arguments = Bundle().apply {
                putString("displayName", modelToEdit.displayName)
                putString("apiIdentifier", modelToEdit.apiIdentifier)
                putBoolean("isVisionCapable", modelToEdit.isVisionCapable)
                putBoolean("isReasoningCapable", modelToEdit.isReasoningCapable)
                putBoolean("isImageGenerationCapable", modelToEdit.isImageGenerationCapable)
                putStringArrayList("reasoningEfforts", ArrayList(modelToEdit.reasoningEfforts))
                putString("reasoningDefaultEffort", modelToEdit.reasoningDefaultEffort)
                putBoolean("isTranscription", modelToEdit.isTranscription)
                putLong("created", modelToEdit.created)
                putBoolean("isLANModel", modelToEdit.isLANModel)
                putBoolean("isFree", modelToEdit.isFree)
            }
        }
        dialog.onModelUpdated = { old, new -> updateModel(old, new) }
        dialog.show(parentFragmentManager, "edit_model_dialog")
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
            val default = "openrouter/free"
            sharedPreferencesHelper.savePreferenceModelnewchat(default)
            chatViewModel.setModel(default)
            adapter.updateCurrentModel(default)
        }
        models.remove(model)
        saveCustomModels()
        filterAndSortModels(searchView.query.toString())
    }

    private fun saveCustomModels() {
        val builtInIds = getModelsList().map { it.apiIdentifier }
        val custom = models.filter { !builtInIds.contains(it.apiIdentifier) }
        sharedPreferencesHelper.saveCustomModels(custom)
    }

    private fun getModelsList() = listOf(
        LlmModel(
            displayName = "OpenRouter: Free",
            apiIdentifier = "openrouter/free",
            isVisionCapable = true,
            isReasoningCapable = true,
            isFree = true
        )
    )
}
