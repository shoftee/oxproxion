package io.github.stardomains3.oxproxion

import android.content.ActivityNotFoundException
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.browser.customtabs.CustomTabsIntent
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
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.launch

class NetworkSettingsFragment : Fragment(R.layout.fragment_settings_network) {
    // keep references as fields so refreshButtons() can reach them
    private lateinit var orClearButton: MaterialButton
    private lateinit var braveClearButton: MaterialButton
    private lateinit var braveSetButton: View
    private lateinit var orSetButton: View
    private lateinit var orKeyValue: TextView
    private lateinit var braveKeyValue: TextView
    private lateinit var timeoutValue: TextView
    private lateinit var creditsButton: View
    private lateinit var creditsSummary: TextView
    private val viewModel: ChatViewModel by activityViewModels()

    // ---- Proxy views ----
    private lateinit var proxyEnabledSwitch: MaterialSwitch
    private lateinit var proxyModeHttp: MaterialRadioButton
    private lateinit var proxyModeSocks: MaterialRadioButton
    private lateinit var proxyHostInput: TextInputEditText
    private lateinit var proxyPortInput: TextInputEditText

    // ---- Saved-state snapshot (updated on load AND after every save) ----
    private var savedEnabled = false
    private var savedMode = AppProxyMode.HTTP
    private var savedHost = ""
    private var savedPortText = ""

    private fun refreshApiKeyButtons() {
        val prefs = SharedPreferencesHelper(requireContext())

        val hasOrKey = prefs.hasApiKey(SharedPreferencesHelper.ALIAS_OPENROUTER)
        val hasBraveKey = prefs.hasApiKey(SharedPreferencesHelper.ALIAS_BRAVE)
        orClearButton.visibility = if (hasOrKey) View.VISIBLE else View.GONE
        braveClearButton.visibility = if (hasBraveKey) View.VISIBLE else View.GONE
        orKeyValue.text = if (hasOrKey) "Saved. Tap to replace" else "Not set"
        braveKeyValue.text = if (hasBraveKey) "Saved. Tap to replace" else "Not set"

        timeoutValue.text = "${prefs.getTimeoutMinutes()} min"

        // Credits come from OpenRouter and can only be queried with its key, so say that instead of failing on tap.
        creditsButton.setRowEnabled(hasOrKey)
        creditsSummary.text =
            if (hasOrKey) "Shows your OpenRouter balance in the chat" else "OpenRouter API key is not set"
    }

    override fun onResume() {
        super.onResume()
        refreshApiKeyButtons()  // runs on first show AND after the Set dialogs are dismissed
        // NOTE: no proxy reload here — re-running it on every app-switch
        // wiped unsaved proxy input (fixed).
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        view.setupSettingsRows()

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)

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
        orKeyValue = view.findViewById(R.id.apiKeyValue)
        braveKeyValue = view.findViewById(R.id.braveApiKeyValue)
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

        // ---- Proxy views ----
        proxyEnabledSwitch = view.findViewById(R.id.proxyEnabledSwitch)
        proxyModeHttp = view.findViewById(R.id.proxyModeHttp)
        proxyModeSocks = view.findViewById(R.id.proxyModeSocks)
        proxyHostInput = view.findViewById(R.id.proxyHostInput)
        proxyPortInput = view.findViewById(R.id.proxyPortInput)
        val proxySaveButton = view.findViewById<MaterialButton>(R.id.proxySaveButton)

        loadProxyFields()

        // ---- LAN Settings ----
        lanButton.setOnClickListener {
            // hide/add keeps this fragment's view alive, so unsaved proxy
            // input survives the round trip — no guard needed here.
            parentFragmentManager.beginTransaction()
                .hide(this)
                .add(R.id.fragment_container, LanSettingsFragment())
                .addToBackStack(null)
                .commit()
        }

        // ---- Request Timeout ----
        timeoutButton.setOnClickListener {
            TimeoutDialogFragment().show(childFragmentManager, TimeoutDialogFragment.TAG)
        }

        // ---- Proxy Save ----
        proxySaveButton.setOnClickListener {
            val mode = if (proxyModeSocks.isChecked) AppProxyMode.SOCKS5 else AppProxyMode.HTTP
            val candidate = AppProxyConfig(
                enabled = proxyEnabledSwitch.isChecked,
                mode = mode,
                host = proxyHostInput.text?.toString()?.trim().orEmpty(),
                port = proxyPortInput.text?.toString()?.trim()?.toIntOrNull() ?: 0
                // bypassRules intentionally omitted — defaults to emptyList()
            )

            // Only validate when the proxy is actually being turned on —
            // the user is allowed to save incomplete info with the toggle off.
            if (candidate.enabled) {
                val error = candidate.validationError()
                if (error != null) {
                    Toast.makeText(requireContext(), error, Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
            }

            SharedPreferencesHelper(requireContext()).saveProxyConfig(candidate)
            viewModel.refreshPublicHttpClient()

            // Re-snapshot so back-navigation doesn't prompt after a save
            savedEnabled = candidate.enabled
            savedMode = candidate.mode
            savedHost = candidate.host
            savedPortText = if (candidate.port > 0) candidate.port.toString() else ""

            val msg = if (candidate.enabled) {
                "Proxy enabled: ${candidate.host}:${candidate.port}"
            } else {
                "Proxy settings saved (proxy off)"
            }
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
        }

        // ---- OpenRouter API Key ----
        orSetButton.setOnClickListener {
            SaveApiDialogFragment().show(childFragmentManager, "SaveApiDialogFragment")
        }

        orClearButton.setOnClickListener {
            val prefs = SharedPreferencesHelper(requireContext())

            if (!prefs.hasApiKey(SharedPreferencesHelper.ALIAS_OPENROUTER)) {
                Toast.makeText(requireContext(), "No OpenRouter API key saved.", Toast.LENGTH_SHORT)
                    .show()
                return@setOnClickListener
            }

            val dialog = MaterialAlertDialogBuilder(requireContext())
                .setTitle("Clear OpenRouter API Key")
                .setMessage("Remove the saved OpenRouter API key from this device?")
                .setPositiveButton("Clear") { _, _ ->
                    prefs.clearApiKey(SharedPreferencesHelper.ALIAS_OPENROUTER)
                    refreshApiKeyButtons()
                    Toast.makeText(
                        requireContext(),
                        "OpenRouter API key cleared.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                .setNegativeButton("Cancel", null)
                .create()

            dialog.show()

        }

        braveSetButton.setOnClickListener {
            SaveBraveApiDialogFragment().show(childFragmentManager, SaveBraveApiDialogFragment.TAG)
        }

        braveClearButton.setOnClickListener {
            val prefs = SharedPreferencesHelper(requireContext())

            if (!prefs.hasApiKey(SharedPreferencesHelper.ALIAS_BRAVE)) {
                Toast.makeText(requireContext(), "No Brave API key saved.", Toast.LENGTH_SHORT)
                    .show()
                return@setOnClickListener
            }

            val dialog = MaterialAlertDialogBuilder(requireContext())
                .setTitle("Clear Brave API Key")
                .setMessage("Remove the saved Brave Search API key from this device?")
                .setPositiveButton("Clear") { _, _ ->
                    prefs.clearApiKey(SharedPreferencesHelper.ALIAS_BRAVE)
                    refreshApiKeyButtons()
                    Toast.makeText(requireContext(), "Brave API key cleared.", Toast.LENGTH_SHORT)
                        .show()
                }
                .setNegativeButton("Cancel", null)
                .create()

            dialog.show()

        }

        // ---- OAuth Authorize ----
        orAuthorizeButton.setOnClickListener {
            viewModel.startOpenRouterOAuth { uri ->
                val ctx = context ?: return@startOpenRouterOAuth false
                try {
                    CustomTabsIntent.Builder().build().launchUrl(ctx, uri)
                    true
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(
                        ctx,
                        "No browser found to complete authorization.",
                        Toast.LENGTH_SHORT
                    ).show()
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
        // Also leaves the screen, so it goes through the unsaved-changes guard.
        creditsButton.setOnClickListener {
            confirmLeave {
                parentFragmentManager.openChat() // the balance is reported in the chat
                viewModel.checkRemainingCredits()
            }
        }

        childFragmentManager.setFragmentResultListener(
            SharedPreferencesHelper.REQ_API_KEY_CHANGED, this
        ) { _, _ -> refreshApiKeyButtons() }

        // Fill the rows before the first frame; onResume alone runs after the screen has
        // already appeared with its placeholder state.
        refreshApiKeyButtons()

        // ---- Unsaved changes guard (same pattern as LanSettingsFragment) ----

        // Intercept toolbar back arrow
        toolbar.setNavigationOnClickListener {
            confirmLeave { parentFragmentManager.popBackStack() }
        }

        // Intercept system back button / predictive back gesture
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    confirmLeave { parentFragmentManager.popBackStack() }
                }
            }
        )
    }

    /** Restores the saved proxy config into the inline fields and snapshots it. */
    private fun loadProxyFields() {
        val config = SharedPreferencesHelper(requireContext()).getProxyConfig()

        savedEnabled = config.enabled
        savedMode = config.mode
        savedHost = config.host
        savedPortText = if (config.port > 0) config.port.toString() else ""

        proxyEnabledSwitch.isChecked = savedEnabled
        proxyModeHttp.isChecked = savedMode == AppProxyMode.HTTP
        proxyModeSocks.isChecked = savedMode == AppProxyMode.SOCKS5
        proxyHostInput.setText(savedHost)
        proxyPortInput.setText(savedPortText)
    }

    private fun hasUnsavedProxyChanges(): Boolean {
        val currentMode = if (proxyModeSocks.isChecked) AppProxyMode.SOCKS5 else AppProxyMode.HTTP
        return proxyEnabledSwitch.isChecked != savedEnabled ||
                currentMode != savedMode ||
                proxyHostInput.text?.toString()?.trim().orEmpty() != savedHost ||
                proxyPortInput.text?.toString()?.trim().orEmpty() != savedPortText
    }

    /** Runs [leaveAction] immediately when clean; asks first when there are unsaved edits. */
    private fun confirmLeave(leaveAction: () -> Unit) {
        if (!hasUnsavedProxyChanges()) {
            leaveAction()
            return
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Discard changes?")
            .setMessage("You have unsaved proxy settings. Are you sure you want to leave?")
            .setPositiveButton("Discard") { _, _ -> leaveAction() }
            .setNegativeButton("Keep Editing", null)
            .show()
    }
}

