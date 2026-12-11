package io.github.stardomains3.oxproxion

import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.ContextCompat
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.launch

class NetworkSettingsFragment : Fragment(R.layout.fragment_settings_network) {
    // keep references as fields so refreshButtons() can reach them
    private lateinit var orClearButton: MaterialButton
    private lateinit var braveClearButton: MaterialButton
    private lateinit var braveSetButton: View
    private lateinit var orSetButton: View
    private lateinit var orKeyValue: TextView
    private lateinit var braveKeyValue: TextView
    private lateinit var exaSetButton: View
    private lateinit var exaClearButton: MaterialButton
    private lateinit var exaKeyValue: TextView
    private lateinit var timeoutValue: TextView
    private lateinit var creditsButton: View
    private lateinit var creditsSummary: TextView
    private lateinit var wireGuardValue: TextView
    private lateinit var proxyValue: TextView
    private lateinit var proxySwitch: MaterialSwitch
    private lateinit var wireGuardSwitch: MaterialSwitch
    private var bindingSwitches = false

    // Registered at property initialization so view recreation never throws.
    private val wgPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            SharedPreferencesHelper(requireContext()).saveWgAutoEnabled(true)
        } else {
            Toast.makeText(
                requireContext(),
                "WireGuard tunnel control permission denied, so auto-activation stays off.",
                Toast.LENGTH_LONG
            ).show()
        }
        refreshApiKeyButtons()
    }

    /** Turns WireGuard auto-activation on once the WireGuard app's permission is granted. */
    private fun enableWireGuard() {
        if (ContextCompat.checkSelfPermission(requireContext(), WG_CONTROL_TUNNELS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            SharedPreferencesHelper(requireContext()).saveWgAutoEnabled(true)
            refreshApiKeyButtons()
        } else {
            refreshApiKeyButtons()
            wgPermissionLauncher.launch(WG_CONTROL_TUNNELS)
        }
    }
    private val viewModel: ChatViewModel by activityViewModels()

    private fun refreshApiKeyButtons() {
        val prefs = SharedPreferencesHelper(requireContext())

        val hasOrKey = prefs.hasApiKey(SharedPreferencesHelper.ALIAS_OPENROUTER)
        val hasBraveKey = prefs.hasApiKey(SharedPreferencesHelper.ALIAS_BRAVE)
        orClearButton.visibility = if (hasOrKey) View.VISIBLE else View.GONE
        braveClearButton.visibility = if (hasBraveKey) View.VISIBLE else View.GONE
        orKeyValue.text = if (hasOrKey) "Saved. Tap to replace" else "Not set"
        braveKeyValue.text = if (hasBraveKey) "Saved. Tap to replace" else "Not set"
        val hasExaKey = prefs.hasApiKey(SharedPreferencesHelper.ALIAS_EXA)
        exaClearButton.visibility = if (hasExaKey) View.VISIBLE else View.GONE
        exaKeyValue.text = if (hasExaKey) "Saved. Tap to replace" else "Not set"

        timeoutValue.text = "${prefs.getTimeoutMinutes()} min"

        val tunnel = prefs.getWgTunnelName()
        wireGuardValue.text = when {
            tunnel.isBlank() -> "Not set"
            prefs.getWgAutoEnabled() -> "Auto-activates \"$tunnel\""
            else -> "\"$tunnel\", auto-activate off"
        }
        val proxy = prefs.getProxyConfig()
        proxyValue.text = if (proxy.host.isNotBlank()) {
            val type = if (proxy.mode == AppProxyMode.SOCKS5) "SOCKS5" else "HTTP(S)"
            "$type, ${proxy.host}:${proxy.port}"
        } else "Not set"
        bindingSwitches = true
        proxySwitch.isChecked = proxy.enabled
        wireGuardSwitch.isChecked = prefs.getWgAutoEnabled() && tunnel.isNotBlank()
        bindingSwitches = false

        // Credits come from OpenRouter and can only be queried with its key, so say that instead of failing on tap.
        creditsButton.setRowEnabled(hasOrKey)
        creditsSummary.text =
            if (hasOrKey) "Shows your OpenRouter balance in the chat" else "OpenRouter API key is not set"
    }

    private fun confirmClearSearchKey(alias: String, service: String) {
        val prefs = SharedPreferencesHelper(requireContext())
        if (!prefs.hasApiKey(alias)) {
            Toast.makeText(requireContext(), "No $service API key saved.", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Clear $service API Key")
            .setMessage("Remove the saved $service API key from this device?")
            .setPositiveButton("Clear") { _, _ ->
                prefs.clearApiKey(alias)
                refreshApiKeyButtons()
                Toast.makeText(requireContext(), "$service API key cleared.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // The WireGuard and Proxy screens are added over this one, which is only hidden meanwhile.
    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) refreshApiKeyButtons()
    }

    override fun onResume() {
        super.onResume()
        refreshApiKeyButtons()  // runs on first show AND after the Set dialogs are dismissed
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        view.setupSettingsRows()

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { parentFragmentManager.popBackStack() }

        val orAuthorizeButton = view.findViewById<View>(R.id.orAuthorizeButton)
        val lanButton = view.findViewById<View>(R.id.lanButton)
        val timeoutButton = view.findViewById<View>(R.id.timeoutButton)
        // ---- Brave Search API Key ----
        // ---- assign the FIELDS (no val/local here) ----
        orSetButton = view.findViewById(R.id.apiKeyButton)
        orClearButton = view.findViewById(R.id.apiKeyClearButton)
        braveSetButton = view.findViewById(R.id.braveApiKeyButton)
        braveClearButton = view.findViewById(R.id.braveApiKeyClearButton)
        creditsButton = view.findViewById(R.id.creditsButton)
        creditsSummary = view.findViewById(R.id.creditsSummary)
        wireGuardValue = view.findViewById(R.id.wireGuardValue)
        proxyValue = view.findViewById(R.id.proxyValue)
        proxySwitch = view.findViewById(R.id.proxySwitch)
        wireGuardSwitch = view.findViewById(R.id.wireGuardSwitch)
        orKeyValue = view.findViewById(R.id.apiKeyValue)
        braveKeyValue = view.findViewById(R.id.braveApiKeyValue)
        exaSetButton = view.findViewById(R.id.exaApiKeyButton)
        exaClearButton = view.findViewById(R.id.exaApiKeyClearButton)
        exaKeyValue = view.findViewById(R.id.exaApiKeyValue)
        timeoutValue = view.findViewById(R.id.timeoutValue)

        // Dialog rows show their current value, so refresh whenever a dialog closes.
        childFragmentManager.registerFragmentLifecycleCallbacks(
            object : FragmentManager.FragmentLifecycleCallbacks() {
                override fun onFragmentDestroyed(fm: FragmentManager, f: Fragment) {
                    if (view.isAttachedToWindow) refreshApiKeyButtons()
                }
            },
            false,
        )

        // ---- LAN Settings ----
        /*lanButton.setOnClickListener {
            SaveLANDialogFragment().show(childFragmentManager, SaveLANDialogFragment.TAG)
        }*/
        // ---- LAN Settings ----
        lanButton.setOnClickListener {
            parentFragmentManager.beginTransaction()
                .hide(this)
                .add(R.id.fragment_container, LanSettingsFragment())
                .addToBackStack(null)
                .commit()
        }

        fun open(screen: Fragment) {
            parentFragmentManager.beginTransaction()
                .hide(this)
                .add(R.id.fragment_container, screen)
                .addToBackStack(null)
                .commit()
        }
        view.findViewById<View>(R.id.wireGuardButton).setOnClickListener {
            open(WireGuardSettingsFragment.newInstance())
        }
        wireGuardSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (bindingSwitches) return@setOnCheckedChangeListener
            val prefs = SharedPreferencesHelper(requireContext())
            when {
                !isChecked -> prefs.saveWgAutoEnabled(false)
                prefs.getWgTunnelName().isBlank() -> {
                    // No tunnel to activate yet: name it first; saving there comes back here.
                    refreshApiKeyButtons()
                    open(WireGuardSettingsFragment.newInstance(enableOnSave = true))
                }
                else -> enableWireGuard()
            }
        }
        parentFragmentManager.setFragmentResultListener(
            WireGuardSettingsFragment.RESULT_ENABLE, viewLifecycleOwner
        ) { _, _ -> enableWireGuard() }
        view.findViewById<View>(R.id.proxyButton).setOnClickListener { open(ProxySettingsFragment.newInstance()) }
        proxySwitch.setOnCheckedChangeListener { _, isChecked ->
            if (bindingSwitches) return@setOnCheckedChangeListener
            val config = SharedPreferencesHelper(requireContext()).getProxyConfig()
            if (isChecked && config.validationError() != null) {
                // Nothing usable to turn on yet: set it up first; saving there turns it on.
                refreshApiKeyButtons()
                open(ProxySettingsFragment.newInstance(enableOnSave = true))
                return@setOnCheckedChangeListener
            }
            SharedPreferencesHelper(requireContext()).saveProxyConfig(config.copy(enabled = isChecked))
            viewModel.refreshPublicHttpClient()
        }

        // ---- Request Timeout ----
        timeoutButton.setOnClickListener {
            TimeoutDialogFragment().show(childFragmentManager, TimeoutDialogFragment.TAG)
        }

        // ---- OpenRouter API Key ----

        orSetButton.setOnClickListener {
            SaveApiDialogFragment().show(childFragmentManager, "SaveApiDialogFragment")
        }

        orClearButton.setOnClickListener {
            val prefs = SharedPreferencesHelper(requireContext())

            if (!prefs.hasApiKey(SharedPreferencesHelper.ALIAS_OPENROUTER)) {
                Toast.makeText(requireContext(), "No OpenRouter API key saved.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val dialog = MaterialAlertDialogBuilder(requireContext())
                .setTitle("Clear OpenRouter API Key")
                .setMessage("Remove the saved OpenRouter API key from this device?")
                .setPositiveButton("Clear") { _, _ ->
                    prefs.clearApiKey(SharedPreferencesHelper.ALIAS_OPENROUTER)
                    refreshApiKeyButtons()
                    Toast.makeText(requireContext(), "OpenRouter API key cleared.", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .create()

            dialog.show()

        }

        braveSetButton.setOnClickListener {
            SaveSearchApiKeyDialogFragment.newInstance(SharedPreferencesHelper.ALIAS_BRAVE, "Brave Search")
                .show(childFragmentManager, SaveSearchApiKeyDialogFragment.TAG)
        }
        braveClearButton.setOnClickListener {
            confirmClearSearchKey(SharedPreferencesHelper.ALIAS_BRAVE, "Brave Search")
        }
        exaSetButton.setOnClickListener {
            SaveSearchApiKeyDialogFragment.newInstance(SharedPreferencesHelper.ALIAS_EXA, "Exa")
                .show(childFragmentManager, SaveSearchApiKeyDialogFragment.TAG)
        }
        exaClearButton.setOnClickListener {
            confirmClearSearchKey(SharedPreferencesHelper.ALIAS_EXA, "Exa")
        }
// ---- OAuth Authorize ----
        orAuthorizeButton.setOnClickListener {
            viewModel.startOpenRouterOAuth { uri ->
                val ctx = context ?: return@startOpenRouterOAuth false
                try {
                    CustomTabsIntent.Builder().build().launchUrl(ctx, uri)
                    true
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(ctx, "No browser found to complete authorization.", Toast.LENGTH_SHORT).show()
                    false
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.oauthEvents.collect { success ->
                    refreshApiKeyButtons()
                    val msg = if (success) {
                        "OpenRouter authorized — API key saved."
                    } else {
                        "Authorization failed or was cancelled."
                    }
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
        // ---- Check Remaining Credits ----
        // Original behavior: leave settings entirely, then query.
        // We're now one level deeper (settings → Network), so pop TWICE:
        // Network → Settings → Chat.
        creditsButton.setOnClickListener {
            parentFragmentManager.openChat() // the balance is reported in the chat
            viewModel.checkRemainingCredits()
        }
        childFragmentManager.setFragmentResultListener(
            SharedPreferencesHelper.REQ_API_KEY_CHANGED, this
        ) { _, _ -> refreshApiKeyButtons() }

        // Fill the rows before the first frame; onResume alone runs after the screen has
        // already appeared with its placeholder state.
        refreshApiKeyButtons()
    }

    private companion object {
        const val WG_CONTROL_TUNNELS = "com.wireguard.android.permission.CONTROL_TUNNELS"
    }
}
