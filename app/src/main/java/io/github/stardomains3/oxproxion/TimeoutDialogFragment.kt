package io.github.stardomains3.oxproxion

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import kotlin.text.toIntOrNull
import kotlin.text.trim

class TimeoutDialogFragment : DialogFragment() {

    companion object {
        const val TAG = "TimeoutDialogFragment"
        private const val MIN_MINUTES = 1
        private const val MAX_MINUTES = 45   // you said at least 33, 45 gives a comfortable ceiling
    }


    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val builder = MaterialAlertDialogBuilder(requireContext())
        val view = LayoutInflater.from(builder.context).inflate(R.layout.dialog_timeout, null)
        setupViews(view)
        return builder.setView(view).create()
    }

    private fun setupViews(view: View) {


        val prefs = SharedPreferencesHelper(requireContext())
        val editText = view.findViewById<TextInputEditText>(R.id.edit_text_timeout)
        val btnSave = view.findViewById<MaterialButton>(R.id.button_save_timeout)
        val btnCancel = view.findViewById<MaterialButton>(R.id.button_cancel_timeout)

        // pre‑fill with current value
        editText.setText(prefs.getTimeoutMinutes().toString())

        btnSave.setOnClickListener {
            val txt = editText.text?.toString()?.trim() ?: ""
            val minutes = txt.toIntOrNull()
            if (minutes != null && minutes in MIN_MINUTES..MAX_MINUTES) {
                prefs.saveTimeoutMinutes(minutes)
                Toast.makeText(requireContext(), "Timeout saved ($minutes min)", Toast.LENGTH_SHORT).show()
                dismiss()
            } else {
                editText.error = "Enter a whole number between $MIN_MINUTES and $MAX_MINUTES"
            }
        }

        btnCancel.setOnClickListener { dismiss() }

        // show numeric keypad automatically
        editText.requestFocus()
        // optional: force soft‑keyboard
        // dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    }
}