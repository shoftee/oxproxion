package io.github.stardomains3.oxproxion

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import io.github.stardomains3.oxproxion.databinding.FragmentChatBinding

/**
 * Speaking instead of typing: the microphone button opens the system speech recogniser, and
 * what it heard goes into the text box. The recogniser does the listening, so the app itself
 * needs no access to the microphone.
 */
class VoiceInputController(
    private val binding: FragmentChatBinding,
    private val prefs: SharedPreferencesHelper,
    private val speechLauncher: ActivityResultLauncher<Intent>,
) {
    private val context: Context = binding.root.context

    init {
        binding.speechButton.setOnClickListener { startSpeechRecognition() }
    }

    fun startSpeechRecognition() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak now...")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            speechLauncher.launch(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "Speech recognition not supported", Toast.LENGTH_SHORT).show()
        }
    }

    fun onSpeechResult(result: ActivityResult) {
        if (result.resultCode != Activity.RESULT_OK) return
        val results = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        if (results.isNullOrEmpty()) return
        binding.chatEditText.setText(results[0])
        binding.chatEditText.setSelection(binding.chatEditText.text.length)
        if (prefs.getConversationModeEnabled()) {
            binding.sendChatButton.performClick()
        }
    }
}
