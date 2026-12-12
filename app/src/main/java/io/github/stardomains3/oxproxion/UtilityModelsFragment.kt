package io.github.stardomains3.oxproxion

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.google.android.material.appbar.MaterialToolbar

/**
 * The model for chat titles, AI Fix and Correct Text; by default the chat's own model.
 * ChatViewModel.resolveUtilityModel applies it.
 */
class UtilityModelsFragment : Fragment(R.layout.fragment_settings_utility_models) {
    private lateinit var prefs: SharedPreferencesHelper
    private lateinit var modelValue: TextView

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        view.setupSettingsRows()
        view.findViewById<MaterialToolbar>(R.id.toolbar)
            .setNavigationOnClickListener { parentFragmentManager.popBackStack() }

        prefs = SharedPreferencesHelper(requireContext())
        modelValue = view.findViewById(R.id.utilityModelValue)

        parentFragmentManager.setFragmentResultListener(REQUEST_MODEL, viewLifecycleOwner) { _, result ->
            prefs.saveUtilityModel(result.getString(BotModelPickerFragment.RESULT_MODEL).orEmpty())
            bind()
        }
        view.findViewById<View>(R.id.utilityModelRow).setOnClickListener {
            open(BotModelPickerFragment.forSetting(REQUEST_MODEL, "Utility Model", prefs.getUtilityModel(), SAME_AS_CHAT))
        }
        bind()
    }

    private fun open(picker: Fragment) {
        parentFragmentManager.beginTransaction()
            .hide(this)
            .add(R.id.fragment_container, picker)
            .addToBackStack(null)
            .commit()
    }

    private fun bind() {
        val modelId = prefs.getUtilityModel()
        modelValue.text = if (modelId.isBlank()) "Default ($SAME_AS_CHAT)"
            else prefs.getCustomModels().find { it.apiIdentifier.equals(modelId, ignoreCase = true) }?.displayName ?: modelId
    }

    private companion object {
        // The key from when there was also a model for OpenRouter chats.
        const val REQUEST_MODEL = "utility_model_lan"
        const val SAME_AS_CHAT = "the chat's own model"
    }
}
