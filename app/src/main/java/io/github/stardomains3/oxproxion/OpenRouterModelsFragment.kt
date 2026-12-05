package io.github.stardomains3.oxproxion


import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SearchView
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.ChipGroup
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class OpenRouterModelsFragment : Fragment() {

    private lateinit var viewModel: ChatViewModel
    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: OpenRouterModelsAdapter
    private lateinit var sharedPreferencesHelper: SharedPreferencesHelper
    private lateinit var toolbar: MaterialToolbar
    private lateinit var emptyText: TextView
    private val addedIds = mutableSetOf<String>()
    private lateinit var searchView: SearchView
    private var allModels: List<LlmModel> = emptyList()
    private var filteredModels: List<LlmModel> = emptyList()
    private var currentFilterType: FilterType = FilterType.ALL
    private var currentCostFilter: CostFilter = CostFilter.ALL

    enum class FilterType {
        ALL, VISION, IMAGE_GEN, TRANSCRIPTION
    }

    enum class CostFilter {
        ALL, FREE, PAID
    }

    companion object {
        const val TAG = "OpenRouterModelsFragment"
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_open_router_models, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()

        viewModel = ViewModelProvider(requireActivity())[ChatViewModel::class.java]
        sharedPreferencesHelper = SharedPreferencesHelper(requireContext())

        toolbar = view.findViewById(R.id.toolbar)
        emptyText = view.findViewById(R.id.emptyText)
        addedIds.clear()
        sharedPreferencesHelper.getCustomModels().mapTo(addedIds) { it.apiIdentifier.lowercase() }
        toolbar.setNavigationOnClickListener {
            parentFragmentManager.popBackStack()
        }

        toolbar.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.sort_alphabetical -> {
                    viewModel.setSortOrder(SortOrder.ALPHABETICAL)
                    true
                }
                R.id.sort_newest -> {
                    viewModel.setSortOrder(SortOrder.BY_DATE)
                    true
                }
                R.id.action_refresh_models -> {
                    Toast.makeText(requireContext(), "Refreshing models", Toast.LENGTH_SHORT).show()
                    viewModel.fetchOpenRouterModels()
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
                filterModels(newText ?: "")
                return true
            }
        })

        val typeChips = view.findViewById<ChipGroup>(R.id.typeChipGroup)
        val costChips = view.findViewById<ChipGroup>(R.id.costChipGroup)

        currentFilterType = runCatching { FilterType.valueOf(sharedPreferencesHelper.getOpenRouterFilterType()) }
            .getOrDefault(FilterType.ALL)
        currentCostFilter = runCatching { CostFilter.valueOf(sharedPreferencesHelper.getOpenRouterCostFilter()) }
            .getOrDefault(CostFilter.ALL)

        // A group with nothing checked means "no restriction", so there is no "All" chip.
        val typeIds = mapOf(
            R.id.filterVisionButton to FilterType.VISION,
            R.id.filterImageGenButton to FilterType.IMAGE_GEN,
            R.id.filterTranscriptionButton to FilterType.TRANSCRIPTION
        )
        val costIds = mapOf(R.id.costFilterFreeButton to CostFilter.FREE, R.id.costFilterPaidButton to CostFilter.PAID)
        typeIds.entries.firstOrNull { it.value == currentFilterType }?.let { typeChips.check(it.key) }
        costIds.entries.firstOrNull { it.value == currentCostFilter }?.let { costChips.check(it.key) }

        typeChips.setOnCheckedStateChangeListener { _, checked ->
            currentFilterType = typeIds[checked.firstOrNull()] ?: FilterType.ALL
            sharedPreferencesHelper.saveOpenRouterFilterType(currentFilterType.name)
            filterModels(searchView.query.toString())
        }
        costChips.setOnCheckedStateChangeListener { _, checked ->
            currentCostFilter = costIds[checked.firstOrNull()] ?: CostFilter.ALL
            sharedPreferencesHelper.saveOpenRouterCostFilter(currentCostFilter.name)
            filterModels(searchView.query.toString())
        }

        recyclerView = view.findViewById(R.id.recyclerViewOpenRouterModels)
        recyclerView.layoutManager = LinearLayoutManager(context)

        adapter = OpenRouterModelsAdapter(
            emptyList(),
            isAdded = { it.apiIdentifier.lowercase() in addedIds || it.apiIdentifier == "openrouter/free" },
            onItemClicked = { addModel(it) }
        )
        recyclerView.adapter = adapter

        viewModel.openRouterModels.observe(viewLifecycleOwner) { models ->
            allModels = models
            filterModels(searchView.query.toString())
        }

        lifecycleScope.launch {
            viewModel.sortOrder.collectLatest { sortOrder ->
                updateSortButtons(sortOrder)
                filterModels(searchView.query.toString())
            }
        }

        viewModel.getOpenRouterModels()
    }

    private fun filterModels(query: String) {
        var tempFiltered = allModels

        tempFiltered = when (currentFilterType) {
            FilterType.ALL -> tempFiltered
            FilterType.VISION -> tempFiltered.filter { it.isVisionCapable }
            FilterType.IMAGE_GEN -> tempFiltered.filter { it.isImageGenerationCapable }
            FilterType.TRANSCRIPTION -> tempFiltered.filter { it.isTranscription }
        }

        tempFiltered = when (currentCostFilter) {
            CostFilter.ALL -> tempFiltered
            CostFilter.FREE -> tempFiltered.filter { it.isFree }
            CostFilter.PAID -> tempFiltered.filter { !it.isFree }
        }

        tempFiltered = if (query.isEmpty()) {
            tempFiltered
        } else {
            tempFiltered.filter { model ->
                model.displayName.contains(query, ignoreCase = true) ||
                        model.apiIdentifier.contains(query, ignoreCase = true)
            }
        }

        filteredModels = tempFiltered
        adapter.updateModels(filteredModels)
        emptyText.text = if (allModels.isEmpty()) "No models loaded yet" else "No models match"
        emptyText.visibility = if (filteredModels.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun updateSortButtons(sortOrder: SortOrder) {
        toolbar.menu.findItem(
            if (sortOrder == SortOrder.BY_DATE) R.id.sort_newest else R.id.sort_alphabetical
        ).isChecked = true
    }

    private fun addModel(model: LlmModel) {
        if (viewModel.modelExists(model.apiIdentifier)) {
            Toast.makeText(context, "Already in your models", Toast.LENGTH_SHORT).show()
        } else {
            viewModel.addCustomModel(model)
            // The check mark on the row is the confirmation.
            addedIds.add(model.apiIdentifier.lowercase())
            adapter.notifyModelChanged(model)
        }
    }
}
