package io.github.stardomains3.oxproxion

import android.content.ContentValues
import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Reads chat messages aloud and saves them as WAV files, with the device's text-to-speech
 * engine. One message is spoken at a time; asking for the one being spoken stops it.
 *
 * The engine belongs to the screen, not to its view. Whatever shows which message is being
 * spoken registers itself as [display] while it exists.
 *
 * @param context the screen's context while it has one; toasts are shown with it.
 * @param saveScope runs the copy of a finished WAV file to Downloads. It must outlive the
 *   view, since the engine can finish a file after the view is gone.
 * @param postToUi runs a block on the main thread if the screen still has a view by then.
 *   The engine reports progress on its own thread.
 * @param onUnavailable the engine failed to start; speak buttons already drawn should go.
 */
class ChatTextToSpeech(
    private val context: () -> Context?,
    private val saveScope: CoroutineScope,
    private val postToUi: (() -> Unit) -> Unit,
    private val onUnavailable: () -> Unit,
) {
    /** Shows which message is being spoken. Positions are adapter positions. */
    interface SpeakingDisplay {
        fun showSpeaking(position: Int)

        /** Nothing is being spoken any more; [position] is the message that was, or -1. */
        fun showStopped(position: Int)
    }

    var display: SpeakingDisplay? = null

    /** False once the engine has reported that it could not start. */
    var isAvailable = true
        private set

    var isSpeaking = false
        private set

    var speakingPosition = -1
        private set

    // Called on the engine's thread; anything touching the UI has to be posted.
    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}

        override fun onDone(utteranceId: String?) {
            if (utteranceId?.startsWith(SAVE_UTTERANCE_PREFIX) == true) {
                onWavFileSynthesized(utteranceId)
            } else {
                postToUi { onSpeechFinished() }
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            if (utteranceId?.startsWith(SAVE_UTTERANCE_PREFIX) == true) {
                postToUi { toast("TTS synthesis error") }
            } else {
                postToUi {
                    toast("TTS error: Check TTS settings or engine")
                    onSpeechFinished()
                }
            }
        }
    }

    // With no engine installed the constructor reports failure before it returns, so everything
    // the callback touches is declared above this.
    private val engine: TextToSpeech = TextToSpeech(checkNotNull(context())) { status -> onEngineReady(status) }

    private fun onEngineReady(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            engine.setOnUtteranceProgressListener(progressListener)
            isAvailable = true
        } else {
            context()?.let { Toast.makeText(it, "TTS failed", Toast.LENGTH_SHORT).show() }
            isAvailable = false
            onUnavailable()
        }
    }

    /** Speaks [text], the message at [position]; if that message is being spoken, stops instead. */
    fun speak(text: String, position: Int) {
        if (isSpeaking) {
            val wasSpeakingThis = position == speakingPosition
            engine.stop()
            onSpeechFinished()
            if (wasSpeakingThis) return
        }
        isSpeaking = true
        speakingPosition = position
        display?.showSpeaking(position)
        engine.speak(truncated(text), TextToSpeech.QUEUE_FLUSH, null, "tts_utterance")
    }

    /**
     * Has the engine write [text] to a WAV file. The file is copied to Downloads when the
     * engine reports it done, which is announced with a toast.
     */
    fun synthesizeToWavFile(text: String, position: Int) {
        val context = context() ?: return
        val safeText = truncated(text)

        try {
            val timestamp = System.currentTimeMillis()
            val utteranceId = "$SAVE_UTTERANCE_PREFIX${timestamp}_${position}"
            val tempFile = File(context.cacheDir, "temp_tts_${timestamp}.wav")

            val params = Bundle().apply {
                putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            }

            when (val result = engine.synthesizeToFile(safeText, params, tempFile, utteranceId)) {
                TextToSpeech.SUCCESS -> toast("Audio generating...")
                else -> toast("TTS wav failed (code: $result)")
            }
        } catch (e: Exception) {
            toast("Error queuing TTS: ${e.message}")
        }
    }

    fun shutdown() {
        engine.stop()
        engine.shutdown()
    }

    private fun onSpeechFinished() {
        isSpeaking = false
        val position = speakingPosition
        speakingPosition = -1
        display?.showStopped(position)
    }

    /** The engine rejects longer input; says so when it has to cut. */
    private fun truncated(text: String): String {
        val safeText = text.take(MAX_UTTERANCE_CHARS)
        if (safeText.length < text.length) toast("Text truncated for TTS (too long)")
        return safeText
    }

    /** Called on the engine's thread, possibly after the screen is gone. */
    private fun onWavFileSynthesized(utteranceId: String) {
        val parts = utteranceId.split("_")
        if (parts.size != 4 || parts[0] != "TTS" || parts[1] != "SAVE") return
        val timestamp = parts[2].toLongOrNull() ?: return
        val position = parts[3].toIntOrNull() ?: return
        val appContext = context()?.applicationContext ?: return
        val tempFile = File(appContext.cacheDir, "temp_tts_${timestamp}.wav")
        val fileName = "TTS_${timestamp}_msg${position}.wav"

        saveScope.launch(Dispatchers.IO) {
            val success = try {
                copyToDownloads(appContext, tempFile, fileName)
                true
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                false
            } finally {
                tempFile.delete()
            }

            withContext(Dispatchers.Main) {
                val message = if (success) "Saved to Downloads: $fileName" else "Save failed"
                Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun copyToDownloads(context: Context, tempFile: File, fileName: String) {
        if (!tempFile.exists() || tempFile.length() == 0L) {
            throw Exception("TTS file empty (0 bytes)")
        }

        // MediaStore's Downloads collection needs no storage permission.
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/oxproxion")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
            ?: throw Exception("Failed to create MediaStore URI")

        resolver.openOutputStream(uri)?.use { outputStream ->
            tempFile.inputStream().use { inputStream ->
                inputStream.copyTo(outputStream)
            }
        } ?: throw Exception("Failed to open OutputStream")

        contentValues.clear()
        contentValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, contentValues, null, null)
    }

    private fun toast(message: String) {
        context()?.let { Toast.makeText(it, message, Toast.LENGTH_SHORT).show() }
    }

    private companion object {
        const val SAVE_UTTERANCE_PREFIX = "TTS_SAVE_"

        const val MAX_UTTERANCE_CHARS = 3900
    }
}

/**
 * Shows the speaking state on the chat list: the adapter is told, for messages bound later,
 * and the speak button of the message concerned changes its icon.
 */
class ChatListSpeakingDisplay(
    private val recyclerView: RecyclerView,
    private val adapter: ChatAdapter,
) : ChatTextToSpeech.SpeakingDisplay {
    override fun showSpeaking(position: Int) {
        adapter.updateTtsState(true, position)
        setSpeakIcon(position, R.drawable.ic_stop_circle)
    }

    override fun showStopped(position: Int) {
        adapter.updateTtsState(false, -1)
        if (position != -1) setSpeakIcon(position, R.drawable.ic_volume_up)
    }

    private fun setSpeakIcon(position: Int, @DrawableRes iconRes: Int) {
        val layoutManager = recyclerView.layoutManager as? LinearLayoutManager ?: return
        val holder = layoutManager.findViewByPosition(position)?.let { recyclerView.getChildViewHolder(it) }
        if (holder is ChatAdapter.AssistantViewHolder && holder.itemView.isAttachedToWindow) {
            // Rebinding the whole item to change one icon makes it flash.
            holder.ttsButton.setImageResource(iconRes)
        } else {
            adapter.notifyItemChanged(position)
        }
    }
}
