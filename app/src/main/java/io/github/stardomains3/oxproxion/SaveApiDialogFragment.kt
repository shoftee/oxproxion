package io.github.stardomains3.oxproxion

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.activityViewModels
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import io.github.stardomains3.oxproxion.SharedPreferencesHelper.Companion.REQ_API_KEY_CHANGED

class SaveApiDialogFragment : DialogFragment() {

    private val viewModel: ChatViewModel by activityViewModels()

    companion object {
        const val TAG = "SaveApiDialogFragment"
    }


    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val builder = MaterialAlertDialogBuilder(requireContext())
        val view = LayoutInflater.from(builder.context).inflate(R.layout.dialog_save_api, null)
        setupViews(view)
        return builder.setView(view).create()
    }

    private fun setupViews(view: View) {
        val sharedPreferencesHelper = SharedPreferencesHelper(requireContext())
        val editTextApiKey = view.findViewById<TextInputEditText>(R.id.edit_text_title)
        val buttonSave = view.findViewById<MaterialButton>(R.id.button_saveapi)
        val buttonCancel = view.findViewById<MaterialButton>(R.id.button_cancelapi)

        val keyLayout = view.findViewById<TextInputLayout>(R.id.edit_text_lay)
        // Clear the error as soon as the user starts typing again.
        editTextApiKey.doAfterTextChanged { keyLayout.error = null }

        buttonSave.setOnClickListener {
            val apiKey = editTextApiKey.text.toString().trim()
            if (apiKey.isNotBlank()) {
                sharedPreferencesHelper.saveApiKey("openrouter_api_key", apiKey)
                viewModel.refreshApiKey() // Tell the ViewModel to reload the key
                parentFragmentManager.setFragmentResult(REQ_API_KEY_CHANGED, Bundle.EMPTY)
                Toast.makeText(requireContext(), "API Key saved.", Toast.LENGTH_SHORT).show()
                dismiss()
            } else {
                keyLayout.error = "API Key cannot be empty"
            }
        }

        buttonCancel.setOnClickListener {
            dismiss()
        }

        // Request focus and show keyboard automatically
        editTextApiKey.requestFocus()
      //  dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    }
}
