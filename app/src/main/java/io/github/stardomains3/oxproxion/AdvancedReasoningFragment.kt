package io.github.stardomains3.oxproxion

import android.os.Bundle
import android.view.View
import android.widget.RadioGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.materialswitch.MaterialSwitch

class AdvancedReasoningFragment : Fragment(R.layout.fragment_advanced_reasoning) {

    private lateinit var sharedPreferencesHelper: SharedPreferencesHelper
    private val viewModel: ChatViewModel by activityViewModels()

    // Shown when the model publishes no efforts (canonical values; request code maps per provider)
    private val defaultEfforts = setOf("none", "low", "medium", "high")

    private lateinit var effortGroup: RadioGroup
    private lateinit var includeSwitch: MaterialSwitch
    private lateinit var includeRow: View

    // Maps generated button IDs -> effort values ("default", "high", "none", etc.)
    private val effortButtonMap = mutableMapOf<Int, String>()

    // Every effort value, in display order, with its label
    private val allEfforts = listOf(
        "default" to "Default",
        "none" to "None",
        "minimal" to "Minimal",
        "low" to "Low",
        "medium" to "Medium",
        "high" to "High",
        "xhigh" to "X-High",
        "max" to "Max"
    )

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

        // ---- Build dynamic effort buttons from the active model's capabilities ----
        buildEffortButtons()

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

        // ---- Apply initial enabled state (single source of truth) ----
        updateControlsEnabled()
    }

    /**
     * Builds the effort options: "Default" first, then the efforts the active model supports
     * (its own list, else the default set), in a fixed low-to-high order.
     * If the stored effort isn't offered for this model, "Default" is shown selected; the
     * stored pref is NOT rewritten, so it still applies to other models.
     */
    private fun buildEffortButtons() {
        effortGroup.removeAllViews()
        effortButtonMap.clear()

        val activeModelId = viewModel.activeChatModel.value
        val modelSupported = viewModel.getSupportedReasoningEfforts(activeModelId)
            .map { it.lowercase() }
        val allowedEfforts = modelSupported.toSet().ifEmpty { defaultEfforts }
        val entries =
            allEfforts.filter { [value, _] -> value == "default" || value in allowedEfforts }

        entries.forEach { [value, label] ->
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
        val selected = if (entries.any { it.first == stored }) stored else "default"
        effortButtonMap.entries.firstOrNull { it.value == selected }?.key?.let {
            effortGroup.check(it)
        }
    }

    private fun updateControlsEnabled() {
        val advancedOn = sharedPreferencesHelper.getAdvancedReasoningEnabled()
        effortGroup.setRowEnabled(advancedOn)
        includeRow.setRowEnabled(advancedOn)
    }

}
