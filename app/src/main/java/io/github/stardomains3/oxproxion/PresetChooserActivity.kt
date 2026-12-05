package io.github.stardomains3.oxproxion


import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.CheckBox
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder


class PresetChooserActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (sharedText != null) {
                showPresetChooser(sharedText)
            } else {
                finish()
            }
        } else {
            finish()
        }
    }

    private fun showPresetChooser(sharedText: String) {
        val presetRepository = PresetRepository(this)
        val allPresets = presetRepository.getAll()

        if (allPresets.isEmpty()) {
            // No presets available
            MaterialAlertDialogBuilder(this)
                .setTitle("No Presets Available")
                .setMessage("You don't have any presets yet. Create some in the app first.")
                .setPositiveButton("OK") { _, _ -> finish() }
                .setOnDismissListener { finish() }
                .show()
            return
        }

        val builder = MaterialAlertDialogBuilder(this).setTitle("Choose Preset")
        val dialogView = LayoutInflater.from(builder.context).inflate(R.layout.dialog_chooser, null)
        val options = bindChooserOptions(dialogView, null, allPresets.map { it.title }, 0)
        val checkBox = dialogView.findViewById<CheckBox>(R.id.clearChatCheckBox)
        val prefsHelper = SharedPreferencesHelper(this)
        checkBox.isChecked = prefsHelper.getClearChatDefault()

        // Save the state whenever the user toggles the checkbox (sticks even on cancel)
        checkBox.setOnCheckedChangeListener { _, isChecked ->
            prefsHelper.saveClearChatDefault(isChecked)
        }
        builder
            .setView(dialogView)
            .setPositiveButton("Send") { dialogInterface, _ ->
                val selectedPosition = options.checkedIndex()
                if (selectedPosition != -1) {
                    val selectedPreset = allPresets[selectedPosition]
                    val clearChat = checkBox.isChecked
                    forwardToMainActivity(sharedText, clearChat, preset = selectedPreset, autosend = true)
                }
                dialogInterface.dismiss()
            }
            .setNeutralButton("Input Only") { dialogInterface, _ ->
                val selectedPosition = options.checkedIndex()
                if (selectedPosition != -1) {
                    val selectedPreset = allPresets[selectedPosition]
                    val clearChat = checkBox.isChecked
                    forwardToMainActivity(sharedText, clearChat, preset = selectedPreset, autosend = false, inputOnly = true)
                }
                dialogInterface.dismiss()
            }
            .setNegativeButton("Cancel") { dialogInterface, _ ->
                dialogInterface.dismiss()
                finish()
            }
            .setOnDismissListener {
                finish()
            }
            .show()
    }



    /*private fun forwardToMainActivity(sharedText: String, clearChat: Boolean, preset: Preset? = null, autosend: Boolean = false, inputOnly: Boolean = false) {
        val mainIntent = Intent(this, MainActivity::class.java).apply {
            putExtra("shared_text", sharedText)
            putExtra("clear_chat", clearChat)
            if (preset != null) {
                putExtra("apply_preset", true)  // UNIQUE FLAG for preset handling
                putExtra("preset_id", preset.id)
                putExtra("preset_title", preset.title)
                putExtra("preset_model", preset.modelIdentifier)
                putExtra("preset_system_message_title", preset.systemMessage.title)
                putExtra("preset_system_message_prompt", preset.systemMessage.prompt)
                putExtra("preset_system_message_is_default", preset.systemMessage.isDefault)
                putExtra("preset_streaming", preset.streaming)
                putExtra("preset_reasoning", preset.reasoning)
                putExtra("preset_conversation_mode", preset.conversationMode)
            }
            // Use NEW names to avoid conflicts
            if (autosend) putExtra("autosend_preset", true)
            if (inputOnly) putExtra("input_only_preset", true)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        startActivity(mainIntent)
        finish()
    }*/
    private fun forwardToMainActivity(sharedText: String, clearChat: Boolean, preset: Preset? = null, autosend: Boolean = false, inputOnly: Boolean = false) {
        val mainIntent = Intent(this, MainActivity::class.java).apply {
            putExtra("shared_text", sharedText)
            putExtra("clear_chat", clearChat)

            if (preset != null) {
                putExtra("apply_preset", true)
                putExtra("preset_id", preset.id) // Only send the ID
                // No need to send individual fields anymore
            }

            // Flags for behavior
            if (autosend) putExtra("autosend_preset", true)
            if (inputOnly) putExtra("input_only_preset", true)

            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        startActivity(mainIntent)
        finish()
    }




    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onPause() {
        super.onPause()
        finish()
    }
}
