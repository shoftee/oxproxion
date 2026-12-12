package io.github.stardomains3.oxproxion

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.media.MediaRecorder
import android.speech.RecognizerIntent
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import io.github.stardomains3.oxproxion.databinding.FragmentChatBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.time.Duration.Companion.milliseconds

/** Push to Talk replaces the text box with one large hold-to-speak button. */
fun SharedPreferencesHelper.isPushToTalkMode(): Boolean =
    getPushToTalkEnabled() && getVoiceInputProvider() != "off"

/**
 * Speaking instead of typing, in its three forms: the system speech recogniser (a tap on the
 * microphone), a recording that the transcription model turns into text (a long press on the
 * microphone, holding the Push to Talk button, or holding the robot of an empty chat), and
 * the button that offers a finished transcription for copying. Lives as long as the view;
 * call [release] when the view is destroyed.
 *
 * @param scope cancelled with the view, since a transcription ends up in the text box.
 * @param onPttModeChanged Push to Talk was switched on or off, or may have been.
 * @param collapseInput leaves the expanded input, if "Expand Input on Focus" is in use.
 */
class VoiceInputController(
    private val binding: FragmentChatBinding,
    private val viewModel: ChatViewModel,
    private val prefs: SharedPreferencesHelper,
    private val scope: CoroutineScope,
    private val speechLauncher: ActivityResultLauncher<Intent>,
    private val micPermissionLauncher: ActivityResultLauncher<String>,
    private val onPttModeChanged: () -> Unit,
    private val collapseInput: () -> Unit,
) {
    private val context: Context = binding.root.context

    private var mediaRecorder: MediaRecorder? = null
    private var voiceRecordFile: File? = null
    private var isRecording = false
    private var recordStartMs = 0L

    // Which control started the recording in progress; they differ in what happens to its text.
    private var fromPtt = false
    private var fromWater = false

    private var pttRestIconPx: Int = 0
    private var iconAnimator: ValueAnimator? = null
    private var tempCopyHideJob: Job? = null

    init {
        setupSpeechButton()
        setupPttButton()
        setupWatermarkTouchToTalk()
    }

    /** Stops what is bound to the view: a recording in progress and the button animation. */
    fun release() {
        iconAnimator?.cancel()
        iconAnimator = null
        mediaRecorder?.release()
        mediaRecorder = null
        isRecording = false
        voiceRecordFile?.delete()
        voiceRecordFile = null
    }

    private fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    private fun hasMicPermission(): Boolean = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    // ---- System speech recognition ----

    /** Starts the system speech recogniser, asking for the microphone first if need be. */
    fun requestSpeechRecognition() {
        if (!hasMicPermission()) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            startSpeechRecognition()
        }
    }

    fun onMicPermissionResult(isGranted: Boolean) {
        if (isGranted) {
            startSpeechRecognition()
        } else {
            toast("Microphone permission needed for voice input")
        }
    }

    private fun startSpeechRecognition() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak now...")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            speechLauncher.launch(intent)
        } catch (e: Exception) {
            toast("Speech recognition not supported")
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

    // ---- The microphone button ----

    private fun setupSpeechButton() {
        binding.speechButton.setOnClickListener {
            hideTempCopyButton()

            // In Push to Talk mode this button's only job is turning the mode off.
            if (prefs.isPushToTalkMode()) {
                prefs.savePushToTalkEnabled(false)
                updatePttButtonVisibility()
                toast("Push to Talk off")
                collapseInput()
                binding.chatEditText.clearFocus()
                return@setOnClickListener
            }

            if (isRecording) {
                stopVoiceRecording()
            } else {
                requestSpeechRecognition()
            }
        }

        binding.speechButton.setOnLongClickListener {
            hideTempCopyButton()
            if (isRecording) {
                stopVoiceRecording()
            } else {
                startVoiceRecording()
            }
            true
        }
    }

    // ---- Push to Talk ----

    // Holding is the whole gesture: recording starts on touch and stops on release, so
    // there is no click for the listener to report.
    @SuppressLint("ClickableViewAccessibility")
    private fun setupPttButton() {
        binding.pttButton.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    if (!hasMicPermission()) {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        startVoiceRecording()
                        fromPtt = true
                        animatePttIcon(scaleUp = true, targetColor = "#ff0002".toColorInt())
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    animatePttIcon(
                        scaleUp = false,
                        targetColor = context.getColor(R.color.icon_secondary)
                    )
                    if (isRecording) stopVoiceRecording()
                    true
                }

                else -> false
            }
        }
        // Consumed so that holding the button does not also start a long-press action.
        binding.pttButton.setOnLongClickListener { true }
    }

    /** Shows the Push to Talk button in place of the text box, or the other way round. */
    fun updatePttButtonVisibility() {
        val ptt = prefs.isPushToTalkMode()

        binding.pttButton.visibility = if (ptt) View.VISIBLE else View.GONE

        // Push to Talk owns the whole input area, collapsed (it fills the row) or expanded
        // (it fills the screen), so the text box is hidden whenever it is on.
        binding.chatEditText.visibility = if (ptt) View.GONE else View.VISIBLE
        if (ptt) applyPttRestIconSize()

        onPttModeChanged()
    }

    private fun applyPttRestIconSize() {
        // Posted: the size depends on the button's own, known once it has been laid out.
        binding.pttButton.post {
            val shortestSide = minOf(binding.pttButton.width, binding.pttButton.height)
            // Icon = ~45% of the button, but never smaller than 64dp
            val minPx = (64 * context.resources.displayMetrics.density).toInt()
            pttRestIconPx = (shortestSide * 0.45f).toInt().coerceAtLeast(minPx)
            binding.pttButton.iconSize = pttRestIconPx
        }
    }

    private fun animatePttIcon(scaleUp: Boolean, @ColorInt targetColor: Int) {
        iconAnimator?.cancel()

        val startSize = binding.pttButton.iconSize
        val endSize = if (scaleUp) {
            (pttRestIconPx * 1.4f).toInt()          // pressed: 40% bigger
        } else {
            if (pttRestIconPx > 0) pttRestIconPx     // released: back to computed rest size
            else (64 * context.resources.displayMetrics.density).toInt()
        }

        val pttButton = binding.pttButton
        iconAnimator = ValueAnimator.ofInt(startSize, endSize).apply {
            duration = 180
            addUpdateListener { animator ->
                pttButton.iconSize = animator.animatedValue as Int
            }
            start()
        }
        pttButton.iconTint = ColorStateList.valueOf(targetColor)
    }

    // ---- The robot of an empty chat ----

    // Holding is the whole gesture here too: the robot records while it is held.
    @SuppressLint("ClickableViewAccessibility")
    private fun setupWatermarkTouchToTalk() {
        binding.centerWatermarkIcon.setOnTouchListener { v, event ->
            val isFeatureEnabled = prefs.getWatermarkSttEnabled()
            val isChatEmpty = viewModel.chatMessages.value.isNullOrEmpty()

            if (!isFeatureEnabled || !isChatEmpty || !prefs.isWatermarkIconVisible()) {
                return@setOnTouchListener false
            }

            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    // Prevent parent scroll views from stealing the gesture
                    v.parent?.requestDisallowInterceptTouchEvent(true)

                    if (!hasMicPermission()) {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        startVoiceRecording()
                        fromWater = true
                        v.animate().scaleX(2.6f).scaleY(2.6f).setDuration(300).start()
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    // Keep disallowing parent intercept while finger is moving/holding
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    // Release parent lock and stop recording
                    v.parent?.requestDisallowInterceptTouchEvent(false)

                    if (isRecording) {
                        stopVoiceRecording()
                        v.animate().scaleX(1.0f).scaleY(1.0f).setDuration(300).start()
                    }
                    true
                }

                else -> false
            }
        }
        // Consumed so that the long press does not compete with the touch listener.
        binding.centerWatermarkIcon.setOnLongClickListener { true }
    }

    // ---- Recording ----

    // The permission is checked on the first line; lint does not follow the helper.
    @SuppressLint("MissingPermission")
    private fun startVoiceRecording() {
        if (!hasMicPermission()) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }

        try {
            voiceRecordFile =
                File(context.cacheDir, "voice_input_${System.currentTimeMillis()}.opus")

            mediaRecorder = MediaRecorder(context).apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.OGG)
                setOutputFile(voiceRecordFile!!.absolutePath)
                setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
                setAudioSamplingRate(16000)
                setAudioEncodingBitRate(32000)
                prepare()
                start()
            }

            isRecording = true
            recordStartMs = System.currentTimeMillis()
            if (!prefs.isPushToTalkMode()) {
                binding.speechButton.setIconResource(R.drawable.ic_stop_circle)
                binding.speechButton.isSelected = true
            }

        } catch (e: Exception) {
            toast("Recording failed: ${e.message}")
            voiceRecordFile?.delete()
            voiceRecordFile = null
        }
    }

    private fun stopVoiceRecording() {
        val duration = System.currentTimeMillis() - recordStartMs
        val recorder = mediaRecorder

        mediaRecorder = null
        isRecording = false

        var stopSuccessful = true

        try {
            if (duration >= MIN_RECORDING_MS) { // Ignore accidental taps
                recorder?.stop()
            } else {
                stopSuccessful = false
            }
        } catch (e: Exception) {
            stopSuccessful = false
        } finally {
            // Release the native recorder even if stop() threw.
            try {
                recorder?.release()
            } catch (e: Exception) {
            }
        }

        if (!prefs.isPushToTalkMode()) {
            binding.speechButton.setIconResource(R.drawable.ic_mic)
            binding.speechButton.isSelected = false
        }

        val file = voiceRecordFile
        voiceRecordFile = null

        if (stopSuccessful && duration >= MIN_RECORDING_MS && file != null && file.exists() && file.length() > 1024) {
            processVoiceRecording(file)
        } else {
            file?.delete()
            if (duration < MIN_RECORDING_MS) {
                toast("Hold button to speak")
            } else {
                toast("Recording failed or was empty")
            }
        }
    }

    // The app's text is English only and not in string resources.
    @SuppressLint("SetTextI18n")
    private fun processVoiceRecording(file: File) {
        scope.launch {
            try {
                val audioBytes = withContext(Dispatchers.IO) {
                    file.readBytes()
                }
                if (!fromWater) {
                    toast("Transcribing...")
                }
                val transcribedText = viewModel.transcribeAudioForInput(
                    audioBytes = audioBytes,
                    audioFormat = "opus",
                    fileName = file.name
                )

                if (!transcribedText.isNullOrBlank()) {
                    binding.chatEditText.setText(transcribedText)
                    binding.chatEditText.setSelection(transcribedText.length)
                    if (fromPtt) {
                        hideTempCopyButton()
                        binding.sendChatButton.performClick()   // PTT: transcribe then auto-send
                    } else {
                        showCopyButton(transcribedText)
                    }
                } else {
                    toast("Transcription failed")
                }
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                withContext(Dispatchers.Main) {
                    binding.chatEditText.setText("Error: ${e.message}")
                }
                toast("Error: ${e.message}")
            } finally {
                if (file.exists()) {
                    file.delete()
                }
                voiceRecordFile = null
                fromWater = false
                fromPtt = false
            }
        }
    }

    /** Deletes recordings a previous session left behind, for instance when it was killed mid-recording. */
    fun clearStaleVoiceFiles() {
        try {
            context.cacheDir.listFiles { file ->
                file.name.startsWith("voice_input_") && file.name.endsWith(".opus")
            }?.forEach { file ->
                file.delete()
            }
        } catch (e: Exception) {
            // Cache cleanup is never worth a crash.
        }
    }

    // ---- Copying a transcription ----

    /**
     * Offers [text], just transcribed, for copying: a tap copies it, a long press copies it
     * and empties the text box. The button goes away by itself after a few seconds.
     */
    private fun showCopyButton(text: String) {
        // The timer of an earlier transcription must not hide this one's button.
        tempCopyHideJob?.cancel()
        tempCopyHideJob = null

        val tempCopyButton = binding.tempCopyButton
        tempCopyButton.visibility = View.VISIBLE

        tempCopyButton.setOnClickListener {
            context.copyToClipboard("Transcribed Text", text)
            hideTempCopyButton()
        }

        tempCopyButton.setOnLongClickListener {
            context.copyToClipboard("Transcribed Text", text)

            binding.chatEditText.text.clear()

            hideTempCopyButton()
            true
        }

        tempCopyHideJob = scope.launch {
            delay(6000.milliseconds)
            tempCopyButton.visibility = View.GONE
            tempCopyHideJob = null
        }
    }

    fun hideTempCopyButton() {
        tempCopyHideJob?.cancel()
        tempCopyHideJob = null
        binding.tempCopyButton.visibility = View.GONE
    }

    private companion object {
        /** Anything shorter is taken for an accidental tap. */
        const val MIN_RECORDING_MS = 400
    }
}
