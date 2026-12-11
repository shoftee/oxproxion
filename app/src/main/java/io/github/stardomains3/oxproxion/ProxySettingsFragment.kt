package io.github.stardomains3.oxproxion

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * Proxy for public traffic. Every change is saved at once; a config that is switched on
 * must be valid, so an invalid edit is refused rather than saved.
 */
class ProxySettingsFragment : Fragment(R.layout.fragment_settings_proxy) {
    private val viewModel: ChatViewModel by activityViewModels()

    private lateinit var prefs: SharedPreferencesHelper
    private lateinit var enabledSwitch: MaterialSwitch
    private lateinit var typeValue: TextView
    private lateinit var hostValue: TextView
    private lateinit var portValue: TextView
    private lateinit var toolbar: MaterialToolbar
    private var binding = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        view.setupSettingsRows()
        toolbar = view.findViewById(R.id.toolbar)
        toolbar.setNavigationOnClickListener { parentFragmentManager.popBackStack() }
        toolbar.setOnMenuItemClickListener {
            if (it.itemId != R.id.action_clear_proxy) return@setOnMenuItemClickListener false
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Clear Proxy")
                .setMessage("Turn the proxy off and remove its host and port?")
                .setPositiveButton("Clear") { _, _ -> update(AppProxyConfig()) }
                .setNegativeButton("Cancel", null)
                .show()
            true
        }

        prefs = SharedPreferencesHelper(requireContext())
        enabledSwitch = view.findViewById(R.id.proxyEnabledSwitch)
        typeValue = view.findViewById(R.id.proxyTypeValue)
        hostValue = view.findViewById(R.id.proxyHostValue)
        portValue = view.findViewById(R.id.proxyPortValue)

        enabledSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (!binding) update(prefs.getProxyConfig().copy(enabled = isChecked))
        }

        view.findViewById<View>(R.id.proxyTypeRow).setOnClickListener {
            val config = prefs.getProxyConfig()
            val modes = AppProxyMode.entries
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Proxy Type")
                .setSingleChoiceItems(
                    modes.map { it.label() }.toTypedArray(), modes.indexOf(config.mode)
                ) { dialog, which ->
                    update(config.copy(mode = modes[which]))
                    dialog.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        view.findViewById<View>(R.id.proxyHostRow).setOnClickListener {
            val config = prefs.getProxyConfig()
            showTextEntryDialog(
                "Proxy Host", "Host name or IP address", config.host,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            ) { update(config.copy(host = it)) }
        }
        view.findViewById<View>(R.id.proxyPortRow).setOnClickListener {
            val config = prefs.getProxyConfig()
            showTextEntryDialog(
                "Proxy Port", "Port", if (config.port > 0) config.port.toString() else "",
                InputType.TYPE_CLASS_NUMBER
            ) { update(config.copy(port = it.toIntOrNull() ?: 0)) }
        }

        bind()
    }

    /** Saves [config] unless it is switched on and invalid; the rows always show what is saved. */
    private fun update(config: AppProxyConfig) {
        val error = if (config.enabled) config.validationError() else null
        if (error != null) {
            Toast.makeText(requireContext(), error, Toast.LENGTH_LONG).show()
        } else {
            prefs.saveProxyConfig(config)
            viewModel.refreshPublicHttpClient()
        }
        bind()
    }

    private fun bind() {
        val config = prefs.getProxyConfig()
        binding = true
        enabledSwitch.isChecked = config.enabled
        binding = false
        typeValue.text = config.mode.label()
        hostValue.text = config.host.ifBlank { NOT_SET }
        portValue.text = if (config.port > 0) config.port.toString() else NOT_SET
        toolbar.menu.findItem(R.id.action_clear_proxy).isVisible = config != AppProxyConfig()
    }

    private fun AppProxyMode.label() = when (this) {
        AppProxyMode.HTTP -> "HTTP(S)"
        AppProxyMode.SOCKS5 -> "SOCKS5"
    }

    private companion object {
        const val NOT_SET = "Not set"
    }
}
