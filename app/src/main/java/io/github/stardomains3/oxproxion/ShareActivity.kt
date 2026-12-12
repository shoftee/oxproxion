package io.github.stardomains3.oxproxion

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import io.github.stardomains3.oxproxion.InternalIntents.markInternal
import io.github.stardomains3.oxproxion.databinding.SheetShareBinding
import kotlinx.serialization.json.Json

/**
 * The app's one share target. Shows a sheet over the app the text was shared from: the text,
 * the system prompt to use, and whether to send it or edit it first. Either way it goes into
 * a new chat. Nothing is sent without a tap here, so another app cannot make this one send
 * a prompt by starting the activity.
 */
class ShareActivity : AppCompatActivity() {

    private var sheet: BottomSheetDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val sharedText = intent
            ?.takeIf { it.action == Intent.ACTION_SEND && it.type == "text/plain" }
            ?.getStringExtra(Intent.EXTRA_TEXT)
            ?.takeIf { it.isNotBlank() }
        if (sharedText == null) finish() else showSheet(sharedText)
    }

    private fun showSheet(sharedText: String) {
        sheet?.setOnDismissListener(null)
        sheet?.dismiss()

        val prefs = SharedPreferencesHelper(this)
        val systemMessages = prefs.getCustomSystemMessages() + prefs.getDefaultSystemMessage()
        // A shared prompt starts a new chat, so the choice starts from the new-chat default.
        val default = prefs.getDefaultChatSettings().systemMessage
        val defaultIndex = systemMessages
            .indexOfFirst { it.title == default.title && it.prompt == default.prompt }
            .coerceAtLeast(0)

        val viewModel = ViewModelProvider(this)[ChatViewModel::class.java]
        val model = viewModel.getModelDisplayName(viewModel.activeChatModel.value ?: "")

        val binding = SheetShareBinding.inflate(layoutInflater)
        binding.sharedTextPreview.text = sharedText.trim()
        val options = bindChooserOptions(
            binding.root,
            getString(R.string.share_subtitle, model),
            systemMessages.map { it.title },
            defaultIndex
        )

        fun deliver(send: Boolean) {
            val chosen = systemMessages.getOrNull(options.checkedIndex()) ?: systemMessages[defaultIndex]
            startActivity(Intent(this, MainActivity::class.java).apply {
                putExtra(InternalIntents.EXTRA_SHARED_TEXT, sharedText)
                putExtra(InternalIntents.EXTRA_SYSTEM_MESSAGE, Json.encodeToString(chosen))
                putExtra(if (send) InternalIntents.EXTRA_AUTOSEND else InternalIntents.EXTRA_INPUT_ONLY, true)
                markInternal()
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            })
            finish()
        }
        binding.shareSendButton.setOnClickListener { deliver(send = true) }
        binding.shareEditButton.setOnClickListener { deliver(send = false) }
        binding.shareCancelButton.setOnClickListener { finish() }

        sheet = BottomSheetDialog(this).apply {
            setContentView(binding.root)
            // Open at full height: the buttons are at the bottom of the sheet.
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
            behavior.skipCollapsed = true
            setOnDismissListener { finish() }
            show()
        }
    }

    override fun onDestroy() {
        sheet?.setOnDismissListener(null)
        sheet?.dismiss()
        sheet = null
        super.onDestroy()
    }
}
