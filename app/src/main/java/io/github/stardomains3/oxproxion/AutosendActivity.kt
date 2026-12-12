package io.github.stardomains3.oxproxion

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import io.github.stardomains3.oxproxion.InternalIntents.markInternal

class AutosendActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (sharedText != null) {
                val mainIntent = Intent(this, MainActivity::class.java).apply {
                    putExtra(InternalIntents.EXTRA_AUTOSEND, true)
                    putExtra(InternalIntents.EXTRA_SHARED_TEXT, sharedText)
                    markInternal()
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                startActivity(mainIntent)
            }
        }
        finish()  // Close this activity immediately after forwarding
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onPause() {
        super.onPause()
        finish()  // Ensure it closes quickly
    }
}
