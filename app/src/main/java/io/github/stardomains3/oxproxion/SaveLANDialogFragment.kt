package io.github.stardomains3.oxproxion

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import android.widget.RadioGroup
import androidx.fragment.app.DialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText

class SaveLANDialogFragment : DialogFragment() {

    companion object {
        const val TAG = "SaveLANDialogFragment"
    }


    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val builder = MaterialAlertDialogBuilder(requireContext())
        val view = LayoutInflater.from(builder.context).inflate(R.layout.dialog_save_lan, null)
        setupViews(view)
        return builder.setView(view).create()
    }

    private fun setupViews(view: View) {


        val prefs = SharedPreferencesHelper(requireContext())
        val editTextUrl = view.findViewById<TextInputEditText>(R.id.edit_text_lan_url)
        val editTextApiKey = view.findViewById<TextInputEditText>(R.id.edit_text_lan_api_key)
        val providerGroup = view.findViewById<RadioGroup>(R.id.radio_group_provider)
        // Radio button id for each provider; the RadioGroup keeps the choice exclusive.
        val providerIds = mapOf(
            SharedPreferencesHelper.LAN_PROVIDER_OLLAMA to R.id.radio_ollama,
            SharedPreferencesHelper.LAN_PROVIDER_LM_STUDIO to R.id.radio_lm_studio,
            SharedPreferencesHelper.LAN_PROVIDER_LLAMA_CPP to R.id.radio_llama_cpp,
            SharedPreferencesHelper.LAN_PROVIDER_MLX_LM to R.id.radio_mlx_lm,
            SharedPreferencesHelper.LAN_PROVIDER_HERMES_AGENT to R.id.radio_hermes_agent,
            SharedPreferencesHelper.LAN_PROVIDER_OMLX to R.id.radio_omlx,
            SharedPreferencesHelper.LAN_PROVIDER_NATIV to R.id.radio_nativ
        )
        val btnSave = view.findViewById<MaterialButton>(R.id.button_save_lan)
        val btnCancel = view.findViewById<MaterialButton>(R.id.button_cancel_lan)

        // Load current values - SIMPLE
        prefs.getLanEndpoint()?.let { editTextUrl.setText(it) }
        editTextApiKey.setText(prefs.getLanApiKey())  // Shows dummy or saved key

        providerIds[prefs.getLanProvider()]?.let { providerGroup.check(it) }

        btnSave.setOnClickListener {
            val raw = editTextUrl.text?.toString()?.trim().orEmpty()
            val apiKey = editTextApiKey.text?.toString()?.trim()

            when {
                raw.isBlank() -> {
                    editTextUrl.error = "Please enter a LAN endpoint URL"
                }
                providerGroup.checkedRadioButtonId == View.NO_ID -> {
                    Toast.makeText(requireContext(), "Please select a server type", Toast.LENGTH_SHORT).show()
                }
                raw.startsWith("http://") || raw.startsWith("https://") || raw.contains("://") -> {
                    prefs.setLanEndpoint(raw)
                    prefs.setLanApiKey(apiKey)  // SIMPLE - stores dummy if blank

                    val provider = providerIds.entries
                        .first { it.value == providerGroup.checkedRadioButtonId }.key
                    prefs.setLanProvider(provider)

                    Toast.makeText(requireContext(), "LAN endpoint, provider, and API key saved", Toast.LENGTH_SHORT).show()
                    dismiss()
                }
                else -> {
                    editTextUrl.error = "URL must contain a scheme (e.g. http:// or https://)"
                }
            }
        }

        btnCancel.setOnClickListener {
            dismiss()
        }

        editTextUrl.requestFocus()
    }

}