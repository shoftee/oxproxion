package io.github.stardomains3.oxproxion
import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity

class AssistantActivity : AppCompatActivity() {

    private var snapshot: AssistantSettings.Snapshot? = null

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
        val vm: ChatViewModel by viewModels()
        // Use the assistant's model and prompt while it is open; onDestroy puts the chat's back.
        if (AssistantSettings.hasOverrides(this)) snapshot = AssistantSettings.apply(this, vm)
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
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        snapshot?.let {
            val vm: ChatViewModel by viewModels()
            AssistantSettings.restore(this, vm, it)
        }
    }
}