package io.github.stardomains3.oxproxion

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.google.android.material.appbar.MaterialToolbar

/**
 * The models for chat titles, AI Fix and Correct Text: one for OpenRouter chats (LAN or
 * cloud, default gemma) and one for LAN chats (LAN only, default the chat's own model).
 * Each row opens the full model picker. ChatViewModel.resolveUtilityModel applies them.
 */
class UtilityModelsFragment : Fragment(R.layout.fragment_settings_utility_models) {
    private val viewModel: ChatViewModel by activityViewModels()

    private lateinit var prefs: SharedPreferencesHelper
    private lateinit var cloudValue: TextView
    private lateinit var lanValue: TextView

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        view.setupSettingsRows()
        view.findViewById<MaterialToolbar>(R.id.toolbar)
            .setNavigationOnClickListener { parentFragmentManager.popBackStack() }

        prefs = SharedPreferencesHelper(requireContext())
        cloudValue = view.findViewById(R.id.utilityCloudValue)
        lanValue = view.findViewById(R.id.utilityLanValue)

        parentFragmentManager.setFragmentResultListener(REQUEST_CLOUD, viewLifecycleOwner) { _, result ->
            prefs.saveUtilityModel(result.getString(BotModelPickerFragment.RESULT_MODEL).orEmpty())
            bind()
        }
        parentFragmentManager.setFragmentResultListener(REQUEST_LAN, viewLifecycleOwner) { _, result ->
            prefs.saveLanUtilityModel(result.getString(BotModelPickerFragment.RESULT_MODEL).orEmpty())
            bind()
        }

        view.findViewById<View>(R.id.utilityCloudRow).setOnClickListener {
            open(
                BotModelPickerFragment.forSetting(
                    REQUEST_CLOUD, "For OpenRouter Chats", prefs.getUtilityModel(),
                    SharedPreferencesHelper.DEFAULT_UTILITY_MODEL, lanOnly = false,
                )
            )
        }
        view.findViewById<View>(R.id.utilityLanRow).setOnClickListener {
            open(
                BotModelPickerFragment.forSetting(
                    REQUEST_LAN, "For LAN Chats", prefs.getLanUtilityModel(),
                    SAME_AS_CHAT, lanOnly = true,
                )
            )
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
        cloudValue.text = label(prefs.getUtilityModel()) {
            "Default (${SharedPreferencesHelper.DEFAULT_UTILITY_MODEL})"
        }
        lanValue.text = label(prefs.getLanUtilityModel()) { "Default ($SAME_AS_CHAT)" }
    }

    private fun label(modelId: String, default: () -> String): String {
        if (modelId.isBlank()) return default()
        return (viewModel.getBuiltInModels() + prefs.getCustomModels())
            .find { it.apiIdentifier.equals(modelId, ignoreCase = true) }
            ?.let { if (it.isLANModel) "${it.displayName} (LAN)" else it.displayName }
            ?: modelId
    }

    private companion object {
        const val REQUEST_CLOUD = "utility_model_cloud"
        const val REQUEST_LAN = "utility_model_lan"
        const val SAME_AS_CHAT = "the chat's own model"
    }
}
