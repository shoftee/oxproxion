package io.github.stardomains3.oxproxion
import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.os.bundleOf
import androidx.lifecycle.DEFAULT_ARGS_KEY
import androidx.lifecycle.viewmodel.MutableCreationExtras

class AssistantActivity : AppCompatActivity() {

    private var snapshot: AssistantSettings.Snapshot? = null

    /** Its own chat, apart from the app's open chat (see ChatViewModel.ARG_ASSISTANT_SESSION). */
    private val vm: ChatViewModel by viewModels(extrasProducer = {
        MutableCreationExtras(defaultViewModelCreationExtras).apply {
            set(DEFAULT_ARGS_KEY, bundleOf(ChatViewModel.ARG_ASSISTANT_SESSION to true))
        }
    })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw behind the system bars on every API level (forced from Android 15); the
        // fragments pad themselves with applyEdgeToEdgeInsets().
        enableEdgeToEdge()

        val prefs = SharedPreferencesHelper(this)
        if (prefs.getAssistantMode() == SharedPreferencesHelper.ASSISTANT_TRANSCRIPTION) {
            // startActivity + finish so the user doesn't "go back" into the assistant
            startActivity(Intent(this, Transactivity::class.java))
            finish()
            return
        }

        setContentView(R.layout.activity_main)
        // The assistant's settings while it is open; onStop puts the app's chat's back.
        if (savedInstanceState == null) snapshot = AssistantSettings.begin(this, vm)
        loadChatFragment()
    }

    private fun loadChatFragment() {
        if (supportFragmentManager.findFragmentById(R.id.fragment_container) == null) {
            val chatFragment = ChatFragment().apply {
                arguments = Bundle().apply {
                    putBoolean("start_stt_on_launch", true)
                }
            }
            supportFragmentManager.beginTransaction()
                .add(R.id.fragment_container, chatFragment, "ChatFragment")
                .commitNow()
        }
    }

    override fun onStop() {
        super.onStop()
        // Done here, not in onDestroy: by then the view model is cleared and cannot save.
        snapshot?.let { AssistantSettings.end(this, vm, it) }
        snapshot = null
        finish()
    }
}
