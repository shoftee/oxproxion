package io.github.stardomains3.oxproxion

import android.app.Dialog
import android.os.Bundle
import android.view.ViewGroup
import android.widget.EditText
import androidx.fragment.app.DialogFragment
import kotlinx.serialization.json.Json
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

class EditModelDialogFragment : DialogFragment() {

    private var existingModel: LlmModel? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val builder = MaterialAlertDialogBuilder(requireActivity())
        val view = layoutInflater.inflate(R.layout.dialog_add_model, null)

        val editName            = view.findViewById<EditText>(R.id.editModelName)
        val editApiId           = view.findViewById<EditText>(R.id.editApiIdentifier)
        val switchVision        = view.findViewById<MaterialSwitch>(R.id.switchVisionCapable)
        val switchReason        = view.findViewById<MaterialSwitch>(R.id.switchReasoningCapable)
        val switchLan           = view.findViewById<MaterialSwitch>(R.id.switchLanModel)
        val switchImage         = view.findViewById<MaterialSwitch>(R.id.switchImageGen)
        val switchTranscription = view.findViewById<MaterialSwitch>(R.id.switchTranscription)
        val switchIsFree        = view.findViewById<MaterialSwitch>(R.id.switchIsFree)


        existingModel = arguments?.getString(ARG_MODEL)?.let {
            runCatching { Json.decodeFromString<LlmModel>(it) }.getOrNull()
        }

        existingModel?.let { m ->
            editName.setText(m.displayName)
            editApiId.setText(m.apiIdentifier)
            switchVision.isChecked        = m.isVisionCapable
            switchReason.isChecked        = m.isReasoningCapable
            switchLan.isChecked           = m.isLANModel
            switchImage.isChecked         = m.isImageGenerationCapable
            switchTranscription.isChecked = m.isTranscription
            switchIsFree.isChecked        = m.isFree
        }
        // "isNew": a prefilled model that is only added once the user saves.
        val isNew = existingModel == null || arguments?.getBoolean(ARG_IS_NEW) == true
        builder.setTitle(if (isNew) "Add Model" else "Edit Model")

        /* ----------  buttons  ---------- */
        builder.setView(view)
            .setPositiveButton("Save") { _, _ ->
                val name = editName.text.toString().trim()
                val id   = editApiId.text.toString().trim()

                if (name.isBlank() || id.isBlank()) return@setPositiveButton

                val vision          = switchVision.isChecked
                val reasoning       = switchReason.isChecked
                val isLan           = switchLan.isChecked
                val isImage         = switchImage.isChecked
                val isTranscription = switchTranscription.isChecked
                val isFree          = switchIsFree.isChecked

                val createdTimestamp = existingModel?.created?.takeIf { it != 0L }
                    ?: (System.currentTimeMillis() / 1000)

                val newModel = LlmModel(
                    displayName              = name,
                    apiIdentifier            = id,
                    isVisionCapable          = vision,
                    isImageGenerationCapable = isImage,
                    isReasoningCapable       = reasoning,
                    isTranscription          = isTranscription,
                    reasoningEfforts         = existingModel?.reasoningEfforts ?: emptyList(),
                    reasoningDefaultEffort   = existingModel?.reasoningDefaultEffort,
                    created                  = createdTimestamp,
                    isLANModel               = isLan,
                    isFree                   = isFree
                )

                // A fragment result, not a callback: it still arrives if the screen was
                // recreated (rotation, process death) while this dialog was open.
                val requestKey = requireArguments().getString(ARG_REQUEST_KEY) ?: return@setPositiveButton
                val old = existingModel
                parentFragmentManager.setFragmentResult(requestKey, Bundle().apply {
                    putString(RESULT_MODEL, Json.encodeToString(newModel))
                    if (!isNew && old != null) putString(RESULT_REPLACED, Json.encodeToString(old))
                })
            }
            .setNegativeButton("Cancel", null)

        return builder.create()
    }

    companion object {
        private const val ARG_REQUEST_KEY = "request_key"
        private const val ARG_MODEL = "model"
        private const val ARG_IS_NEW = "is_new"
        private const val RESULT_MODEL = "model"
        private const val RESULT_REPLACED = "replaced"

        /** Adds a model, optionally starting from [prefill]. */
        fun add(requestKey: String, prefill: LlmModel? = null) = newInstance(requestKey, prefill, isNew = true)

        /** Edits [model] in place. */
        fun edit(requestKey: String, model: LlmModel) = newInstance(requestKey, model, isNew = false)

        private fun newInstance(requestKey: String, model: LlmModel?, isNew: Boolean) =
            EditModelDialogFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_REQUEST_KEY, requestKey)
                    putBoolean(ARG_IS_NEW, isNew)
                    if (model != null) putString(ARG_MODEL, Json.encodeToString(model))
                }
            }

        /** The saved model, and the one it replaces (null when it was added). */
        fun readResult(result: Bundle): Pair<LlmModel, LlmModel?>? {
            val model = result.getString(RESULT_MODEL)?.let { Json.decodeFromString<LlmModel>(it) } ?: return null
            val replaced = result.getString(RESULT_REPLACED)?.let { Json.decodeFromString<LlmModel>(it) }
            return model to replaced
        }
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.let { window ->
            val metrics = resources.displayMetrics
            val maxWidth = (metrics.widthPixels * 0.90).toInt()

            // width capped, height wraps content
            window.setLayout(maxWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }
}
