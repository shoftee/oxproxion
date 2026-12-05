package io.github.stardomains3.oxproxion

import android.os.Bundle
import android.view.View
import android.widget.RadioGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class AdvancedReasoningFragment : Fragment(R.layout.fragment_advanced_reasoning) {

    private lateinit var sharedPreferencesHelper: SharedPreferencesHelper
    private val viewModel: ChatViewModel by activityViewModels()
    // Fixed set for LAN servers (canonical values; request code maps per provider)
    private val lanEfforts = listOf("none", "low", "medium", "high")

    private lateinit var effortGroup: RadioGroup
    private lateinit var includeSwitch: MaterialSwitch
    private lateinit var includeRow: View
    private lateinit var maxTokensLayout: TextInputLayout
    private lateinit var maxTokensEdit: TextInputEditText

    // Maps generated button IDs -> effort values ("default", "high", "none", etc.)
    private val effortButtonMap = mutableMapOf<Int, String>()

    // Shown when the model publishes no supported_efforts (or is unknown)
    private val fallbackEfforts = listOf("minimal", "low", "medium", "high")

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        view.setupSettingsRows()

        sharedPreferencesHelper = SharedPreferencesHelper(requireContext())

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { parentFragmentManager.popBackStack() }

        // ---- Master switch: first row of the screen ----
        val advancedSwitch = view.findViewById<MaterialSwitch>(R.id.advancedSwitch)
        advancedSwitch.isChecked = sharedPreferencesHelper.getAdvancedReasoningEnabled()
        advancedSwitch.setOnCheckedChangeListener { _, isChecked ->
            sharedPreferencesHelper.saveAdvancedReasoningEnabled(isChecked)
            updateControlsEnabled()
        }

        // ---- Wire up views ----
        effortGroup = view.findViewById(R.id.effortGroup)
        includeSwitch = view.findViewById(R.id.includeSwitch)
        includeRow = view.findViewById(R.id.includeRow)
        maxTokensLayout = view.findViewById(R.id.maxTokensLayout)
        maxTokensEdit = view.findViewById(R.id.maxTokensEdit)

        // ---- Build dynamic effort buttons from the active model's capabilities ----
        val modelId = viewModel.activeChatModel.value
        val isLan = viewModel.isLanModel(modelId)
        val model = viewModel.getOpenRouterModelById(modelId)

        val efforts = when {
            isLan -> lanEfforts
            model?.reasoningEfforts?.isNotEmpty() == true -> model.reasoningEfforts
            else -> fallbackEfforts
        }
        buildEffortButtons(efforts, model?.reasoningDefaultEffort)


        effortGroup.setOnCheckedChangeListener { _, checkedId ->
            effortButtonMap[checkedId]?.let { effort ->
                sharedPreferencesHelper.saveReasoningEffort(effort)
            }
        }

        // ---- Include (display) switch ----
        includeSwitch.isChecked = !sharedPreferencesHelper.getReasoningExclude()
        includeSwitch.setOnCheckedChangeListener { _, isChecked ->
            sharedPreferencesHelper.saveReasoningExclude(!isChecked)  // exclude = !include
            viewModel.refreshReasoningVisibility()
        }

        // ---- Max reasoning tokens ----
        maxTokensEdit.setText(sharedPreferencesHelper.getReasoningMaxTokens()?.toString() ?: "")
        maxTokensEdit.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                sharedPreferencesHelper.saveReasoningMaxTokens(s?.toString()?.toIntOrNull())
                updateControlsEnabled()
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })

        // ---- Apply initial enabled state (single source of truth) ----
        updateControlsEnabled()
    }

    /**
     * Builds the effort buttons: "Default" first, then the model's supported efforts.
     * Restores the stored selection; if the stored effort isn't valid for this model,
     * visually selects the model's default_effort (or "Default").
     * The stored pref is NOT rewritten here — resolveReasoningEffort() in the
     * ViewModel handles invalid values at request time.
     */
    private fun buildEffortButtons(efforts: List<String>, defaultEffort: String?) {
        effortGroup.removeAllViews()
        effortButtonMap.clear()

        val entries = mutableListOf<Pair<String, String>>() // value -> label
        entries.add("default" to "Default")
        efforts.forEach { effort ->
            entries.add(effort to effort.replaceFirstChar { it.uppercase() })
        }

        entries.forEach { (value, label) ->
            val density = resources.displayMetrics.density
            val button = MaterialRadioButton(requireContext()).apply {
                id = View.generateViewId()
                text = label
                minHeight = (48 * density).toInt()
                setPadding((12 * density).toInt(), 0, 0, 0)
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                layoutParams = RadioGroup.LayoutParams(
                    RadioGroup.LayoutParams.MATCH_PARENT,
                    RadioGroup.LayoutParams.WRAP_CONTENT
                )
            }

            effortButtonMap[button.id] = value
            effortGroup.addView(button)
        }

        // Restore selection
        val stored = sharedPreferencesHelper.getReasoningEffort()
        val selected = when {
            stored == "default" -> "default"
            stored in efforts -> stored
            defaultEffort != null && defaultEffort in efforts -> defaultEffort
            else -> "default"
        }
        effortButtonMap.entries.firstOrNull { it.value == selected }?.key?.let {
            effortGroup.check(it)
        }
    }

    private fun updateControlsEnabled() {
        val advancedOn = sharedPreferencesHelper.getAdvancedReasoningEnabled()

        val maxTokens = sharedPreferencesHelper.getReasoningMaxTokens()
        val effortAllowedByTokens = maxTokens == null || maxTokens <= 0

        val effortEnabled = advancedOn && effortAllowedByTokens   // ← no more effortRelevant

        effortGroup.setRowEnabled(effortEnabled)
        includeRow.setRowEnabled(advancedOn)
        maxTokensLayout.isEnabled = advancedOn
    }

}
