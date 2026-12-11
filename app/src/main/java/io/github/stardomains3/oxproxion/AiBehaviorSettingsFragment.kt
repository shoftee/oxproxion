package io.github.stardomains3.oxproxion

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.google.android.material.appbar.MaterialToolbar
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class AiBehaviorSettingsFragment : Fragment(R.layout.fragment_settings_ai_behavior) {
    private val viewModel: ChatViewModel by activityViewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        view.setupSettingsRows()

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { parentFragmentManager.popBackStack() }

        val prefs = SharedPreferencesHelper(requireContext())
        val toolApprovalSwitch = view.findViewById<MaterialSwitch>(R.id.toolApprovalSwitch)
        val inferenceParamsButton = view.findViewById<View>(R.id.inferenceParamsButton)
        val promptsButton = view.findViewById<View>(R.id.promptsButton)
        val toolsButton = view.findViewById<View>(R.id.toolsButton)
        val openRouterTransformsSwitch =
            view.findViewById<MaterialSwitch>(R.id.openRouterTransformsSwitch)
        val autoDisableWebSearchSwitch =
            view.findViewById<MaterialSwitch>(R.id.autoDisableWebSearchSwitch)
        val advancedReasoningButton =
            view.findViewById<View>(R.id.advancedReasoningButton)

        // Initial state before the first frame; the observer below only delivers once started.
        advancedReasoningButton.visibility =
            if (viewModel.isReasoningModel(viewModel.activeChatModel.value)) View.VISIBLE else View.GONE
        // Show only when the active model supports reasoning.
        // Observe so it updates if the model changes while this screen is open.
        viewModel.activeChatModel.observe(viewLifecycleOwner) { modelId ->
            advancedReasoningButton.visibility =
                if (viewModel.isReasoningModel(modelId)) View.VISIBLE else View.GONE
        }
        advancedReasoningButton.setOnClickListener {
            parentFragmentManager.beginTransaction()
                .hide(this)
                .add(R.id.fragment_container, AdvancedReasoningFragment())
                .addToBackStack(null)
                .commit()
        }

        // ---- Load current state ----
        openRouterTransformsSwitch.isChecked = prefs.getOpenRouterTransformsEnabled()
        autoDisableWebSearchSwitch.isChecked = prefs.getDisableWebSearchAfterSend()
        toolApprovalSwitch.isChecked = prefs.getToolApprovalEnabled()


        // ---- Listeners (verbatim from your original) ----
        inferenceParamsButton.setOnClickListener {
            parentFragmentManager.beginTransaction()
                .hide(this)
                .add(R.id.fragment_container, InferenceParametersFragment())
                .addToBackStack(null)
                .commit()
        }

        promptsButton.setOnClickListener {
            parentFragmentManager.beginTransaction()
                .hide(this)
                .add(R.id.fragment_container, PromptLibraryFragment())
                .addToBackStack(null)
                .commit()
        }

        toolsButton.setOnClickListener {
            parentFragmentManager.beginTransaction()
                .hide(this)
                .add(R.id.fragment_container, ToolsFragment())
                .addToBackStack(null)
                .commit()
        }
        toolApprovalSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.saveToolApprovalEnabled(isChecked)
        }

        openRouterTransformsSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.saveOpenRouterTransformsEnabled(isChecked)
        }

        autoDisableWebSearchSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.saveDisableWebSearchAfterSend(isChecked)
        }

        setupUtilityModelRow(view, prefs)
    }

    /** The OpenRouter model for helper tasks: AI Fix and suggested chat titles. */
    private fun setupUtilityModelRow(view: View, prefs: SharedPreferencesHelper) {
        val value = view.findViewById<TextView>(R.id.utilityModelValue)
        val defaultLabel = "Default (${SharedPreferencesHelper.DEFAULT_UTILITY_MODEL})"
        // LAN chats use their own model, so only OpenRouter models are offered.
        fun models() = (viewModel.getBuiltInModels() + prefs.getCustomModels())
            .filter { !it.isLANModel }
            .distinctBy { it.apiIdentifier.lowercase() }

        fun bind() {
            val id = prefs.getUtilityModel()
            value.text = if (id.isBlank()) defaultLabel
            else models().find { it.apiIdentifier.equals(id, ignoreCase = true) }?.displayName ?: id
        }

        fun save(id: String) {
            prefs.saveUtilityModel(id)
            bind()
        }

        view.findViewById<View>(R.id.utilityModelRow).setOnClickListener {
            val models = models()
            val current = prefs.getUtilityModel()
            val checked = if (current.isBlank()) 0
            else models.indexOfFirst { it.apiIdentifier.equals(current, ignoreCase = true) } + 1
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Utility Model")
                .setSingleChoiceItems(
                    (listOf(defaultLabel) + models.map { it.displayName }).toTypedArray(), checked
                ) { dialog, which ->
                    save(if (which == 0) "" else models[which - 1].apiIdentifier)
                    dialog.dismiss()
                }
                .setNeutralButton("Enter ID") { _, _ -> enterUtilityModelId(current, ::save) }
                .setNegativeButton("Cancel", null)
                .show()
        }
        bind()
    }

    private fun enterUtilityModelId(current: String, onPick: (String) -> Unit) {
        val content = layoutInflater.inflate(R.layout.dialog_rename_chat, null)
        (content as ViewGroup).getChildAt(0).let { (it as TextInputLayout).hint = "OpenRouter model ID" }
        val edit = content.findViewById<TextInputEditText>(R.id.renameEdit)
        edit.inputType = android.text.InputType.TYPE_CLASS_TEXT
        edit.setText(current)
        edit.setSelection(current.length)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Utility Model")
            .setView(content)
            .setPositiveButton("OK") { _, _ -> onPick(edit.text?.toString()?.trim().orEmpty()) }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
