package io.github.stardomains3.oxproxion

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.CheckBox
import androidx.appcompat.app.AppCompatActivity
import io.github.stardomains3.oxproxion.InternalIntents.markInternal
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class ChooserActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (sharedText != null) {
                showSystemMessageChooser(sharedText)
            } else {
                finish()
            }
        } else {
            finish()
        }
    }

    private fun showSystemMessageChooser(sharedText: String) {
        val sharedPreferencesHelper = SharedPreferencesHelper(this)
        val allMessages = sharedPreferencesHelper.getCustomSystemMessages() + sharedPreferencesHelper.getDefaultSystemMessage()
        val titles = allMessages.map { it.title }.toTypedArray()
        val currentMessage = sharedPreferencesHelper.getSelectedSystemMessage()
        val currentIndex = allMessages.indexOfFirst { it.title == currentMessage.title && it.prompt == currentMessage.prompt }

        // NEW: Get the active model's display name
        val vm = ViewModelProvider(this).get(ChatViewModel::class.java)
        val modelDisplayName = vm.getModelDisplayName(vm.activeChatModel.value ?: "Unknown Model")

        val builder = MaterialAlertDialogBuilder(this).setTitle("Choose and Send")
        val dialogView = LayoutInflater.from(builder.context).inflate(R.layout.dialog_chooser, null)
        val options = bindChooserOptions(dialogView, "Model: $modelDisplayName", titles.toList(), currentIndex)
        val checkBox = dialogView.findViewById<CheckBox>(R.id.clearChatCheckBox)
        builder
            .setView(dialogView)
            .setPositiveButton("Send") { dialog, _ ->
                val selectedPosition = options.checkedIndex()
                if (selectedPosition != -1) {
                    val selectedMessage = allMessages[selectedPosition]
                    sharedPreferencesHelper.saveSelectedSystemMessage(selectedMessage)
                    val clearChat = checkBox.isChecked
                    forwardToMainActivity(sharedText, clearChat, autosend = true)
                }
                dialog.dismiss()
            }
            .setNeutralButton("Input Only") { dialog, _ ->
                val selectedPosition = options.checkedIndex()
                if (selectedPosition != -1) {
                    val selectedMessage = allMessages[selectedPosition]
                    sharedPreferencesHelper.saveSelectedSystemMessage(selectedMessage)
                    val clearChat = checkBox.isChecked
                    forwardToMainActivity(sharedText, clearChat, autosend = false, inputOnly = true)
                }
                dialog.dismiss()
            }
            .setNegativeButton("Cancel") { dialog, _ ->
                dialog.dismiss()
                finish()
            }
            .setOnDismissListener {
                finish()
            }
            .show()
    }


    private fun forwardToMainActivity(sharedText: String, clearChat: Boolean, autosend: Boolean = false, inputOnly: Boolean = false) {
        val mainIntent = Intent(this, MainActivity::class.java).apply {
            putExtra(InternalIntents.EXTRA_SHARED_TEXT, sharedText)
            putExtra(InternalIntents.EXTRA_CLEAR_CHAT, clearChat)
            if (autosend) putExtra(InternalIntents.EXTRA_AUTOSEND, true)
            if (inputOnly) putExtra(InternalIntents.EXTRA_INPUT_ONLY, true)
            markInternal()
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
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
