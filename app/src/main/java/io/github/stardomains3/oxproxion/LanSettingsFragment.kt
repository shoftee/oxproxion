package io.github.stardomains3.oxproxion

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.graphics.Color
import android.graphics.Rect
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class LanSettingsFragment : Fragment(R.layout.fragment_settings_lan) {

    private val viewModel: ChatViewModel by activityViewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        view.setupSettingsRows()

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        val prefs = SharedPreferencesHelper(requireContext())
        val scrollView = view.findViewById<ScrollView>(R.id.lanScroll)
        val urlLayout = view.findViewById<TextInputLayout>(R.id.lanUrlInputLayout)
        val editTextUrl = view.findViewById<TextInputEditText>(R.id.edit_text_lan_url)
        val editTextApiKey = view.findViewById<TextInputEditText>(R.id.edit_text_lan_api_key)
        val serverTypeValue = view.findViewById<TextView>(R.id.serverTypeValue)
        val tlsSection = view.findViewById<View>(R.id.tlsSection)
        val tlsSwitch = view.findViewById<MaterialSwitch>(R.id.insecureLanTlsSwitch)
        val btnSave = view.findViewById<MaterialButton>(R.id.button_save_lan)
        val editTextAdminKey = view.findViewById<TextInputEditText>(R.id.edit_text_omlx_admin_key)
        val adminKeyLabel = view.findViewById<View>(R.id.omlxAdminKeyLabel)
        val adminKeyHint = view.findViewById<View>(R.id.omlxAdminKeyHint)
        val adminKeyLayout = view.findViewById<View>(R.id.omlxAdminKeyInputLayout)

        val providers = listOf(
            SharedPreferencesHelper.LAN_PROVIDER_OLLAMA to "Ollama",
            SharedPreferencesHelper.LAN_PROVIDER_LM_STUDIO to "LM Studio",
            SharedPreferencesHelper.LAN_PROVIDER_LLAMA_CPP to "llama.cpp",
            SharedPreferencesHelper.LAN_PROVIDER_MLX_LM to "MLX LM",
            SharedPreferencesHelper.LAN_PROVIDER_HERMES_AGENT to "Hermes Agent",
            SharedPreferencesHelper.LAN_PROVIDER_OMLX to "oMLX",
            SharedPreferencesHelper.LAN_PROVIDER_NATIV to "Nativ",
            SharedPreferencesHelper.LAN_PROVIDER_SPLASH to "Splash"
        )

        // ---- Load current values ----
        val initialUrl = prefs.getLanEndpoint().orEmpty().trim()
        val initialApiKey = prefs.getLanApiKey().trim()
        val initialTls = prefs.getAllowInsecureLanTls()
        val initialProvider = prefs.getLanProvider().takeIf { p -> providers.any { it.first == p } }
            ?: SharedPreferencesHelper.LAN_PROVIDER_OLLAMA
        var provider = initialProvider
        val initialAdminKey = prefs.getLanAdminKey().trim()

        editTextUrl.setText(initialUrl)
        editTextApiKey.setText(initialApiKey)
        tlsSwitch.isChecked = initialTls
        editTextAdminKey.setText(initialAdminKey)

        // The oMLX admin key only applies to oMLX.
        fun bindProvider() {
            serverTypeValue.text = providers.first { it.first == provider }.second
            val show = if (provider == SharedPreferencesHelper.LAN_PROVIDER_OMLX) View.VISIBLE else View.GONE
            adminKeyLabel.visibility = show
            adminKeyHint.visibility = show
            adminKeyLayout.visibility = show
        }
        bindProvider()

        view.findViewById<View>(R.id.serverTypeRow).setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Server Type")
                .setSingleChoiceItems(
                    providers.map { it.second }.toTypedArray(),
                    providers.indexOfFirst { it.first == provider }
                ) { dialog, which ->
                    provider = providers[which].first
                    bindProvider()
                    dialog.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        // ---- https detection: reveal + theme-aware pulse + scroll ----
        fun applyHttpsVisibility(isHttps: Boolean) {
            tlsSection.visibility = if (isHttps) View.VISIBLE else View.GONE
        }

        var wasHttps = initialUrl.startsWith("https://", ignoreCase = true)
        applyHttpsVisibility(wasHttps)

        editTextUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}

            override fun afterTextChanged(s: Editable?) {
                urlLayout.error = null
                val isHttps =
                    s?.toString()?.trim()?.startsWith("https://", ignoreCase = true) == true
                applyHttpsVisibility(isHttps)

                if (isHttps && !wasHttps) {
                    // Pulse the section so the eye lands on it
                    // Fades to transparent, so it works on both the light and the dark surface.
                    val highlight = Color.argb(96, 160, 97, 10)
                    tlsSection.setBackgroundColor(highlight)
                    ObjectAnimator.ofArgb(
                        tlsSection, "backgroundColor",
                        highlight, Color.argb(0, 160, 97, 10)
                    ).apply {
                        duration = 1400
                        startDelay = 400
                        addListener(object : AnimatorListenerAdapter() {
                            override fun onAnimationEnd(animation: Animator) {
                                tlsSection.setBackgroundColor(Color.TRANSPARENT)
                            }
                        })
                        start()
                    }

                    scrollView.post {
                        tlsSection.requestRectangleOnScreen(
                            Rect(0, 0, tlsSection.width, tlsSection.height),
                            true
                        )
                    }
                }
                wasHttps = isHttps
            }
        })

        // ---- Save (validate everything before writing any prefs) ----
        btnSave.setOnClickListener {
            val raw = editTextUrl.text?.toString()?.trim().orEmpty()
            val apiKey = editTextApiKey.text?.toString()?.trim()
            val adminKey = editTextAdminKey.text?.toString()?.trim().orEmpty()

            when {
                raw.isBlank() -> {
                    urlLayout.error = "Please enter a LAN endpoint URL"
                    return@setOnClickListener
                }

                !raw.startsWith("http://", ignoreCase = true) &&
                        !raw.startsWith("https://", ignoreCase = true) -> {
                    urlLayout.error = "URL must contain a scheme (e.g. http:// or https://)"
                    return@setOnClickListener
                }
            }

            // Normalize capitalized scheme (e.g., mobile auto-cap "Http://")
            val normalizedUrl = when {
                raw.startsWith("https://", ignoreCase = true) -> "https://" + raw.substring(8)
                raw.startsWith("http://", ignoreCase = true) -> "http://" + raw.substring(7)
                else -> raw
            }

            urlLayout.error = null
            prefs.setLanEndpoint(normalizedUrl)
            prefs.setLanApiKey(apiKey)
            prefs.saveAllowInsecureLanTls(tlsSwitch.isChecked)
            prefs.setLanProvider(provider)
            prefs.setLanAdminKey(adminKey)

            viewModel.refreshHttpClient()

            Toast.makeText(requireContext(), "LAN settings saved", Toast.LENGTH_SHORT).show()
            parentFragmentManager.popBackStack()
        }

        // ---- Unsaved changes check ----
        fun hasUnsavedChanges(): Boolean {
            val currentAdminKey = editTextAdminKey.text?.toString()?.trim().orEmpty()
            val currentUrl = editTextUrl.text?.toString()?.trim().orEmpty()
            val currentApiKey = editTextApiKey.text?.toString()?.trim().orEmpty()
            return currentAdminKey != initialAdminKey ||
                    currentUrl != initialUrl ||
                    currentApiKey != initialApiKey ||
                    tlsSwitch.isChecked != initialTls ||
                    provider != initialProvider
        }

        fun handleBackNavigation() {
            if (!hasUnsavedChanges()) {
                parentFragmentManager.popBackStack()
                return
            }

            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Discard changes?")
                .setMessage("You have unsaved LAN settings. Are you sure you want to leave?")
                .setPositiveButton("Discard") { _, _ ->
                    parentFragmentManager.popBackStack()
                }
                .setNegativeButton("Keep Editing", null)
                .show()
        }

        toolbar.setNavigationOnClickListener { handleBackNavigation() }

        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    handleBackNavigation()
                }
            }
        )
    }
}
