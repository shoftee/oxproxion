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
        fun bind() {
            val chosen = prefs.getUtilityModel()
            value.text = "Spelling fix and chat titles on OpenRouter: " +
                    chosen.ifBlank { "${SharedPreferencesHelper.DEFAULT_UTILITY_MODEL} (default)" }
        }
        bind()
        view.findViewById<View>(R.id.utilityModelRow).setOnClickListener {
            val content = layoutInflater.inflate(R.layout.dialog_rename_chat, null)
            (content as ViewGroup).getChildAt(0)
                .let { (it as TextInputLayout).hint = "OpenRouter model ID" }
            val edit = content.findViewById<TextInputEditText>(R.id.renameEdit)
            edit.inputType = android.text.InputType.TYPE_CLASS_TEXT
            val current = prefs.getUtilityModel()
            edit.setText(current)
            edit.setSelection(current.length)
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Utility Model")
                .setMessage(
                    "Used for AI Fix and suggested chat titles when the chat's model is an " +
                            "OpenRouter model; LAN chats use their own model. Pick a model whose " +
                            "reasoning can be turned off. Leave blank for the default."
                )
                .setView(content)
                .setPositiveButton("OK") { _, _ ->
                    prefs.saveUtilityModel(edit.text?.toString().orEmpty())
                    bind()
                }
                .setNeutralButton("Default") { _, _ ->
                    prefs.saveUtilityModel("")
                    bind()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }
}
