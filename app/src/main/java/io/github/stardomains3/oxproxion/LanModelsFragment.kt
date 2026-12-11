package io.github.stardomains3.oxproxion

import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

class LanModelsFragment : Fragment() {

    private lateinit var viewModel: ChatViewModel
    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: LanModelsAdapter
    private var allModels: List<LlmModel> = emptyList()
    private lateinit var emptyText: TextView

    // NEW: Permission Launcher for Android 17+ Local Network
    private val localNetworkPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            // Permission granted! Proceed with fetching models.
            viewModel.startLanModelsFetch()
        } else {
            // Permission denied. Explain to the user.
            Toast.makeText(
                requireContext(),
                "Local Network permission is required to fetch models from your LAN server.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    companion object {
        const val TAG = "LanModelsFragment"
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_lan_models, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()

        viewModel = ViewModelProvider(requireActivity())[ChatViewModel::class.java]

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        val provider = viewModel.getCurrentLanProvider()
        // Unload-all only exists for Nativ
        toolbar.menu.findItem(R.id.action_unload_all)?.isVisible = (provider == "nativ")
        val isNativ = provider == "nativ"
        val supportsLoadUnload = !isNativ && (provider == "llama_cpp" || provider == "omlx")
        val title = when (provider) {
            "lm_studio" -> "LM Studio Models"
            "llama_cpp" -> "llama.cpp Models"
            "mlx_lm" -> "MLX LM Models"
            "ollama" -> "Ollama Models"
            "omlx" -> "oMLX Models"
            "hermes_agent" -> "Hermes Agent Model"
            "nativ" -> "Nativ Models"
            "splash" -> "Splash Models"
            else -> "LAN Models"
        }
        toolbar.title = title

        // CANCEL BEFORE BACK
        toolbar.setNavigationOnClickListener {
            viewModel.cancelLanModelsFetch()
            parentFragmentManager.popBackStack()
        }

        toolbar.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.action_refresh_models -> {
                    // NEW: Check permission before manual refresh
                    checkLocalNetworkAndFetch()
                    true
                }

                R.id.action_unload_all -> {
                    if (provider == "nativ") {
                        MaterialAlertDialogBuilder(requireContext())
                            .setTitle("Unload all models?")
                            .setMessage("This unloads every resident model on the Nativ server.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Unload") { _, _ ->
                                viewLifecycleOwner.lifecycleScope.launch {
                                    try {
                                        if (viewModel.unloadAllNativModels()) {
                                            Toast.makeText(
                                                context,
                                                "All Nativ models unloaded",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        } else {
                                            Toast.makeText(
                                                context,
                                                "Server returned unsuccessful unload",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    } catch (e: Exception) {
                                        Toast.makeText(
                                            context,
                                            "Failed to unload: ${e.message}",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    } finally {
                                        viewModel.startLanModelsFetch()
                                    }
                                }
                            }
                            .show()
                    }
                    true
                }

                else -> false
            }
        }

        recyclerView = view.findViewById(R.id.recyclerViewLanModels)
        recyclerView.layoutManager = LinearLayoutManager(context)

        // Pass provider to adapter to determine eject button visibility
        //val isLlamaCpp = provider == "llama_cpp"

        adapter = LanModelsAdapter(
            models = emptyList(),
            supportsLoadUnload = supportsLoadUnload,
            showStatusIcons = isNativ,
            isAdded = { viewModel.modelExists(it.apiIdentifier) },
            onItemClicked = { model -> addModel(model) },
            onEjectClicked = if (supportsLoadUnload) { model -> unloadModel(model) } else null,
            onLoadClicked = if (supportsLoadUnload) { model -> loadModel(model) } else null,
            onStatusLoadClicked = if (isNativ) { model -> loadNativFromStatusIcon(model) } else null
        )


        recyclerView.adapter = adapter

        emptyText = view.findViewById(R.id.emptyText)
        val loadingIndicator = view.findViewById<View>(R.id.loadingIndicator)
        val emptyMessage = when (provider) {
            "lm_studio" -> "No LM Studio models found.\nMake sure LM Studio is running and has models loaded."
            "llama_cpp" -> "No llama.cpp models found.\nMake sure the llama.cpp server is running and has models loaded."
            "mlx_lm" -> "No MLX LM models found.\nMake sure the MLX LM server is running and has models loaded."
            "ollama" -> "No Ollama models found.\nMake sure Ollama is installed and has models pulled."
            "omlx" -> "No oMLX models found.\nMake sure oMLX is installed and has models pulled."
            "nativ" -> "No Nativ models found.\nMake sure Nativ is installed and has models pulled."
            "splash" -> "No Splash models found.\nMake sure the Splash server is running and has models loaded."
            "hermes_agent" -> "No Hermes Agent models found.\nMake sure the Hermes Agent server is running and has models loaded."
            else -> "No models found."
        }
        emptyText.text = emptyMessage
        fun updateEmptyState() {
            val loading = viewModel.lanModelsLoading.value == true
            loadingIndicator.visibility = if (loading) View.VISIBLE else View.GONE
            emptyText.visibility = if (!loading && allModels.isEmpty()) View.VISIBLE else View.GONE
        }

        viewModel.lanModels.observe(viewLifecycleOwner) { models ->
            allModels = models.sortedBy { it.displayName.lowercase() }
            adapter.updateModels(allModels)
            updateEmptyState()
        }
        viewModel.lanModelsLoading.observe(viewLifecycleOwner) { updateEmptyState() }

        // OBSERVE ERRORS
        viewModel.toolUiEvent.observe(viewLifecycleOwner) { event ->
            event.getContentIfNotHandled()?.let {
                Toast.makeText(requireContext(), it, Toast.LENGTH_LONG).show()
            }
        }

        // START FETCH (with permission check)
        checkLocalNetworkAndFetch()
    }

    // NEW: Optimized helper function to check permission before fetching
    private fun checkLocalNetworkAndFetch() {
        // Android 17 (API 37) requires explicit local network permission
        if (Build.VERSION.SDK_INT >= 37) {
            if (ContextCompat.checkSelfPermission(
                    requireContext(),
                    "android.permission.ACCESS_LOCAL_NETWORK"
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                // Already granted, fetch normally
                viewModel.startLanModelsFetch()
            } else {
                // Ask the user for permission
                localNetworkPermissionLauncher.launch("android.permission.ACCESS_LOCAL_NETWORK")
            }
        } else {
            // Pre-Android 17, standard INTERNET permission is enough
            viewModel.startLanModelsFetch()
        }
    }

    private fun addModel(model: LlmModel) {
        if (viewModel.modelExists(model.apiIdentifier)) {
            Toast.makeText(
                context,
                "Model with this API Identifier already exists.",
                Toast.LENGTH_SHORT
            ).show()
        } else {
            showAddModelDialog(model)
        }
    }

    /**
     * One step instead of "added" toast + "edit capabilities?" prompt + edit dialog: the
     * Add Model dialog opens prefilled, and the model is added when the user saves it.
     */
    private fun showAddModelDialog(modelToEdit: LlmModel) {
        val dialog = EditModelDialogFragment().apply {
            arguments = Bundle().apply {
                putBoolean("isNew", true)
                // The list shows "<name> - loaded"; the load state is not part of the name.
                putString(
                    "displayName",
                    modelToEdit.displayName.replace(Regex(" - (loaded|unloaded|loading)$"), "")
                )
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
        dialog.onModelAdded = { new ->
            viewModel.addCustomModel(new)
            // Back to "Your Models", where the new model now appears.
            parentFragmentManager.popBackStack()
        }
        dialog.show(parentFragmentManager, "add_model_dialog")
    }

    private fun loadNativFromStatusIcon(model: LlmModel) {
        adapter.setLoadingState(model.apiIdentifier, true)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                if (viewModel.loadNativModel(model)) {
                    Toast.makeText(context, "Loaded: ${model.displayName}", Toast.LENGTH_SHORT)
                        .show()
                } else {
                    Toast.makeText(context, "Server returned unsuccessful load", Toast.LENGTH_SHORT)
                        .show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to load: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                kotlinx.coroutines.delay(1600.milliseconds)
                adapter.setLoadingState(model.apiIdentifier, false)
                viewModel.startLanModelsFetch()
            }
        }
    }

    private fun loadModel(model: LlmModel) {
        // Show spinner for this model
        adapter.setLoadingState(model.apiIdentifier, true)

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                Toast.makeText(context, "Loading model, please wait...", Toast.LENGTH_SHORT).show()
                val success = viewModel.loadLanModel(model)
                if (success) {
                    Toast.makeText(
                        context,
                        "Loaded model: ${model.apiIdentifier}",
                        Toast.LENGTH_SHORT
                    ).show()

                } else {
                    Toast.makeText(context, "Server returned unsuccessful load", Toast.LENGTH_SHORT)
                        .show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to load: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                kotlinx.coroutines.delay(1600.milliseconds)
                // Hide spinner and fetch updated list
                adapter.setLoadingState(model.apiIdentifier, false)

                viewModel.startLanModelsFetch()
            }
        }
    }

    private fun unloadModel(model: LlmModel) {
        // Show spinner for this model
        adapter.setLoadingState(model.apiIdentifier, true)

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val success = viewModel.unloadLanModel(model)
                if (success) {
                    Toast.makeText(
                        context,
                        "Unloaded model: ${model.apiIdentifier}",
                        Toast.LENGTH_SHORT
                    ).show()

                } else {
                    Toast.makeText(
                        context,
                        "Server returned unsuccessful unload",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to unload: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                kotlinx.coroutines.delay(1600.milliseconds)
                // Hide spinner and fetch updated list
                adapter.setLoadingState(model.apiIdentifier, false)
                viewModel.startLanModelsFetch()
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        viewModel.cancelLanModelsFetch()
    }
}
