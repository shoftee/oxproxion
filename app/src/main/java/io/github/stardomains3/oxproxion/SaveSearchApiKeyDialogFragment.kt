package io.github.stardomains3.oxproxion

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.activityViewModels
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import io.github.stardomains3.oxproxion.SharedPreferencesHelper.Companion.REQ_API_KEY_CHANGED

/** Enters the API key of a search service (Brave, Exa) and stores it under its alias. */
class SaveSearchApiKeyDialogFragment : DialogFragment() {

    private val viewModel: ChatViewModel by activityViewModels()

    companion object {
        const val TAG = "SaveSearchApiKeyDialogFragment"
        private const val ARG_ALIAS = "alias"
        private const val ARG_SERVICE = "service"

        /** [service] is the name shown to the user, e.g. "Brave Search". */
        fun newInstance(alias: String, service: String) = SaveSearchApiKeyDialogFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_ALIAS, alias)
                putString(ARG_SERVICE, service)
            }
        }
    }

    private val alias get() = requireArguments().getString(ARG_ALIAS)!!
    private val service get() = requireArguments().getString(ARG_SERVICE)!!

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val builder = MaterialAlertDialogBuilder(requireContext())
        val view = LayoutInflater.from(builder.context).inflate(R.layout.dialog_save_search_api_key, null)
        setupViews(view)
        return builder.setView(view).create()
    }

    private fun setupViews(view: View) {
        val sharedPreferencesHelper = SharedPreferencesHelper(requireContext())
        val editTextApiKey = view.findViewById<TextInputEditText>(R.id.edit_text_search_api_key)
        val buttonSave = view.findViewById<MaterialButton>(R.id.button_save_search_api_key)
        val buttonCancel = view.findViewById<MaterialButton>(R.id.button_cancel_search_api_key)
        val keyLayout = view.findViewById<TextInputLayout>(R.id.edit_text_lay_search_api_key)

        view.findViewById<TextView>(R.id.dialog_title_search_api_key).text = "Save $service API Key"
        keyLayout.hint = "$service API Key"
        // Clear the error as soon as the user starts typing again.
        editTextApiKey.doAfterTextChanged { keyLayout.error = null }

        buttonSave.setOnClickListener {
            val apiKey = editTextApiKey.text.toString().trim()
            if (apiKey.isNotBlank()) {
                sharedPreferencesHelper.saveApiKey(alias, apiKey)
                viewModel.refreshApiKey() // Tell the ViewModel to reload the key
                parentFragmentManager.setFragmentResult(REQ_API_KEY_CHANGED, Bundle.EMPTY)
                Toast.makeText(requireContext(), "$service API key saved.", Toast.LENGTH_SHORT).show()
                dismiss()
            } else {
                keyLayout.error = "API Key cannot be empty"
            }
        }

        buttonCancel.setOnClickListener {
            dismiss()
        }

        editTextApiKey.requestFocus()
    }
}
