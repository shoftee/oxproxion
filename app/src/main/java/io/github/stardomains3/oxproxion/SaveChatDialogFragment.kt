package io.github.stardomains3.oxproxion

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.app.Dialog
import android.os.Bundle
import android.text.InputFilter
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.TextView

import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.setFragmentResult
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.CircularProgressIndicatorSpec
import com.google.android.material.progressindicator.IndeterminateDrawable
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch

class SaveChatDialogFragment : DialogFragment() {
    private lateinit var chatViewModel: ChatViewModel
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        chatViewModel = ViewModelProvider(requireActivity())[ChatViewModel::class.java]
    }


    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val builder = MaterialAlertDialogBuilder(requireContext())
        val view = LayoutInflater.from(builder.context).inflate(R.layout.dialog_save_chat, null)
        setupViews(view)
        return builder.setView(view).create().apply {
            // The title field is focused on open; show the keyboard with the dialog.
            window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        }
    }

    private fun setupViews(view: View) {
        val editTextTitle = view.findViewById<TextInputEditText>(R.id.edit_text_title)
        val buttonSave = view.findViewById<MaterialButton>(R.id.button_save)
        val buttonCancel = view.findViewById<MaterialButton>(R.id.button_cancel)
        val buttonLlmSuggestName = view.findViewById<MaterialButton>(R.id.button_suggest_title)
        val noticeTextView = view.findViewById<TextView>(R.id.notice_text_view)
        // NEW: Checkbox for save as new
        val checkboxSaveAsNew = view.findViewById<CheckBox>(R.id.checkbox_save_as_new)

        if (chatViewModel.hasImagesInChat() || chatViewModel.hasGeneratedImagesInChat()) {
            noticeTextView.visibility = View.VISIBLE
        } else {
            noticeTextView.visibility = View.GONE
        }

        buttonSave.setOnClickListener {
            val title = editTextTitle.text.toString()
            if (title.isNotBlank()) {
                val currentSessionId = chatViewModel.getCurrentSessionId()

                // NEW WAY: Explicitly create the Bundle and put the correctly typed values in
                val bundle = Bundle().apply {
                    putString(BUNDLE_KEY_TITLE, title)
                    putBoolean("save_as_new", checkboxSaveAsNew.isChecked)

                    if (currentSessionId != null && !checkboxSaveAsNew.isChecked) {
                        // Backward compatible: only include for overwrite mode
                        putLong("session_id", currentSessionId)
                        putBoolean("is_update", true)
                    }
                }

                setFragmentResult(REQUEST_KEY, bundle)
                dismiss()
            } else {
                editTextTitle.error = "Title cannot be empty"
            }
        }

        // While a title is being generated the progress is shown on the button itself and
        // the field is locked, so the field never holds anything but a real title.
        val titleLayout = view.findViewById<TextInputLayout>(R.id.edit_text_lay)
        val suggestLabel = buttonLlmSuggestName.text
        val suggestIcon = buttonLlmSuggestName.icon
        val spinner = IndeterminateDrawable.createCircularDrawable(
            requireContext(),
            CircularProgressIndicatorSpec(
                requireContext(), null, 0,
                com.google.android.material.R.style.Widget_Material3_CircularProgressIndicator_ExtraSmall
            )
        )

        // A disabled field keeps its keyboard connection, so edits are also rejected outright.
        var locked = false
        editTextTitle.filters += InputFilter { _, _, _, dest, dstart, dend ->
            if (locked) dest.subSequence(dstart, dend) else null
        }

        fun setGenerating(generating: Boolean) {
            buttonLlmSuggestName.isEnabled = !generating
            buttonLlmSuggestName.text = if (generating) "Generating title…" else suggestLabel
            buttonLlmSuggestName.icon = if (generating) spinner else suggestIcon
            titleLayout.isEnabled = !generating
            buttonSave.isEnabled = !generating
            locked = generating
        }

        buttonLlmSuggestName.setOnClickListener {
            titleLayout.error = null
            editTextTitle.error = null
            setGenerating(true)

            lifecycleScope.launch {
                val suggestedTitle = chatViewModel.getSuggestedChatTitle()
                setGenerating(false)
                if (suggestedTitle != null) {
                    editTextTitle.setText(suggestedTitle)
                    editTextTitle.setSelection(editTextTitle.length())
                } else {
                    // Whatever was typed before is left as it was.
                    titleLayout.error = "Could not suggest a title. Enter one manually."
                }
                editTextTitle.requestFocus()
            }
        }
        editTextTitle.doAfterTextChanged { titleLayout.error = null }

        buttonCancel.setOnClickListener {
            dismiss()
        }

        // NEW/UPDATED: Handle prefilling and checkbox visibility
        lifecycleScope.launch {
            val currentSessionId = chatViewModel.getCurrentSessionId()
            if (currentSessionId != null) {
                // Loaded chat: Show checkbox (default false = overwrite), prefill title, update notice
                checkboxSaveAsNew.visibility = View.VISIBLE
                checkboxSaveAsNew.isChecked = false  // Default to overwrite
                val existingTitle = chatViewModel.getCurrentSessionTitle()
                if (!existingTitle.isNullOrBlank()) {
                    editTextTitle.setText(existingTitle)
                }
                // Optional: Update notice to hint at overwrite vs. new
                //  noticeTextView.text = "Modifications will overwrite the existing chat unless 'Save as new chat' is checked."
                //noticeTextView.visibility = View.VISIBLE  // Always show for loaded chats
            } else {
                // New chat: Hide checkbox (always saves as new), no special notice
                checkboxSaveAsNew.visibility = View.GONE
                // noticeTextView.visibility = if (chatViewModel.hasImagesInChat() || chatViewModel.hasGeneratedImagesInChat()) View.VISIBLE else View.GONE
            }

            editTextTitle.requestFocus()
        }
    }

    companion object {
        const val TAG = "SaveChatDialogFragment"
        const val REQUEST_KEY = "save_chat_request"
        const val BUNDLE_KEY_TITLE = "chat_title"
    }
}
