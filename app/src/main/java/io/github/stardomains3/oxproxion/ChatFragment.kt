package io.github.stardomains3.oxproxion

import android.animation.Animator
import android.animation.ValueAnimator
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StrictMode
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.PopupMenu
import androidx.core.animation.doOnEnd
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.isGone
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import io.github.stardomains3.oxproxion.databinding.DialogToolApprovalBinding
import io.github.stardomains3.oxproxion.databinding.FragmentChatBinding
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import java.io.File

interface OnKeyboardShortcutListener {
    fun handleKeyDown(keyCode: Int, event: KeyEvent?): Boolean
}

/**
 * The chat screen. It wires its parts together: the message list and where it is scrolled to
 * ([ChatScrollController]), attachments ([ChatAttachmentsController]), voice input
 * ([VoiceInputController]) and reading aloud ([ChatTextToSpeech]). What is left here is the
 * input bar, the top bar, and passing the view model's state on to those parts.
 */
class ChatFragment : Fragment(R.layout.fragment_chat), OnKeyboardShortcutListener {

    companion object {
        // Fragment results other screens send to the chat, with the keys of their bundles.
        const val UI_REQUEST_KEY = "chat_ui_request"
        const val UI_REQUEST_ACTION = "action"
        const val UI_ACTION_FONT_DIALOG = "font_dialog"
        const val UI_ACTION_FONT_SIZE = "font_size"
        const val WATERMARK_VISIBILITY_KEY = "watermark_icon_visibility"
        const val WATERMARK_VISIBLE = "visible"
        const val PROMPT_REQUEST_KEY = "prompt_request"
        const val PROMPT_TEXT = "prompt"

        // Arguments the activity passes when it opens the chat.
        const val ARG_START_STT = "start_stt_on_launch"
    }

    private val viewModel: ChatViewModel by activityViewModels()
    private lateinit var sharedPreferencesHelper: SharedPreferencesHelper
    private lateinit var tts: ChatTextToSpeech
    private val pendingAttachments = PendingAttachments()
    private val promptVariables = PromptVariables()

    // ---- What exists only while the view does. All of it is dropped in onDestroyView. ----

    private var _binding: FragmentChatBinding? = null
    private val binding get() = checkNotNull(_binding) { "The chat has no view" }

    private var _chatAdapter: ChatAdapter? = null
    private val chatAdapter get() = checkNotNull(_chatAdapter) { "The chat has no view" }

    private var _scroll: ChatScrollController? = null
    private val scroll get() = checkNotNull(_scroll) { "The chat has no view" }

    private var _attachments: ChatAttachmentsController? = null
    private val attachments get() = checkNotNull(_attachments) { "The chat has no view" }

    private var _voice: VoiceInputController? = null
    private val voice get() = checkNotNull(_voice) { "The chat has no view" }

    private var originalSendIcon: Drawable? = null

    /** The "a reply has arrived" flashes still running, so they can be stopped with the view. */
    private val viewAnimators = mutableListOf<Animator>()

    // ---- Screen state ----

    private var toolApprovalDialog: AlertDialog? = null
    private var wasAwaitingResponse = false
    private var isInputExpanded = false

    /** The message being answered was shared into the app and sent by itself. */
    private var isShare = false
    private var doVolScroll: Boolean = false

    // Back is only intercepted while the expanded input is showing; otherwise the system
    // handles it (fragment back stack, or predictive back-to-home on the root screen).
    private val closeMenuOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            onBackPressed()
        }
    }

    // ---- Activity results. Registered once per fragment, in this order: the order numbers
    // them, and a result pending across a restart is delivered by number. ----

    private val speechLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            voice.onSpeechResult(result)
        }
    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            voice.onMicPermissionResult(isGranted)
        }
    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            attachments.onCameraPermissionResult(isGranted)
        }
    private val localNetworkPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                Toast.makeText(requireContext(), "Local Network access granted", Toast.LENGTH_SHORT)
                    .show()
            } else {
                Toast.makeText(
                    requireContext(),
                    "Local Network permission is required to talk to local LLMs",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    private val cameraLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            attachments.onCameraResult(result)
        }
    private val audioPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            attachments.onAudioPicked(uri)
        }
    private val imagePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            attachments.onImagePicked(result)
        }
    private val pdfPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            attachments.onPdfPicked(uri)
        }
    private val textFilePicker =
        registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
            attachments.onTextFilesPicked(uris)
        }

    /** Runs [block] on the main thread if the fragment still has a view by then. */
    private fun postToUi(block: () -> Unit) {
        view?.post { if (isAdded && view != null) block() }
    }

    // ---- Lifecycle ----

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sharedPreferencesHelper = SharedPreferencesHelper(requireContext())
        tts = ChatTextToSpeech(
            context = { context },
            saveScope = lifecycleScope,
            postToUi = ::postToUi,
            // The adapter may already have drawn speak buttons; redraw without them.
            onUnavailable = { _chatAdapter?.notifyDataSetChanged() },
        )
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = FragmentChatBinding.bind(view).also { _binding = it }
        keepRootClearOfSideInsets()
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, closeMenuOnBack)
        originalSendIcon = binding.sendChatButton.icon
        if (!sharedPreferencesHelper.isWatermarkIconVisible()) {
            binding.centerWatermarkIcon.visibility = View.GONE
        }

        setupMessageList()
        setupAttachmentsAndVoice()
        setupInputField()
        setupClickListeners()
        updateSystemMessageButtonState()
        updateInitialUI()

        observeViewModel()

        startSpeechIfAskedTo()
        applySavedFont()
        if (sharedPreferencesHelper.getKeepScreenOnPreference()) {
            requireActivity().window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        voice.updatePttButtonVisibility()
        deleteObsoleteNotificationChannel()
        listenForFragmentResults()
        scroll.updateScrollProgressAfterLayout()

        updateExtendedTopBarVisibility(sharedPreferencesHelper.getExtendedTopBarEnabled())
        updateModelSourceIndicator()
        chatAdapter.updateFontSize(sharedPreferencesHelper.getFontSizeCh())
        // The saved Light/Dark/System choice is applied in MainApplication.onCreate (AppTheme).
        if (viewModel.activeModelIsLan()) {
            checkLocalNetworkPermission()
        }
        maybeShowLanTlsMigrationNotice()
        voice.clearStaleVoiceFiles()
        clearStaleViewedImages()
        extendBarsBehindSystemBars()
    }

    override fun onDestroyView() {
        val binding = binding
        tts.display = null
        voice.release()
        scroll.release()
        // Copied: an animator leaves the list as it ends, cancelled or not.
        viewAnimators.toList().forEach { it.cancel() }
        viewAnimators.clear()
        binding.centerWatermarkIcon.animate().cancel()
        // Detaching lets the adapter recycle its rows and frees the list from the adapter's observers.
        binding.chatRecyclerView.adapter = null
        chatAdapter.clearCache()

        _voice = null
        _attachments = null
        _scroll = null
        _chatAdapter = null
        originalSendIcon = null
        _binding = null

        // A new view starts collapsed, and what it first hears from the view model is not a reply.
        isInputExpanded = false
        closeMenuOnBack.isEnabled = false
        wasAwaitingResponse = false
        super.onDestroyView()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::tts.isInitialized) tts.shutdown()
        toolApprovalDialog = null
        val notificationManager =
            requireContext().getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(2)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _binding != null) {
            updateSystemMessageButtonState()
            voice.updatePttButtonVisibility()
            chatAdapter.refreshBubbleColors()
            viewModel.checkAdvancedReasoningStatus()
        }
    }

    override fun onStop() {
        super.onStop()
        binding.backButton.visibility = View.GONE
        binding.backcopyButton.visibility = View.GONE
        updateHomeButtonVisibility()
    }

    override fun onResume() {
        super.onResume()
        updateSystemMessageButtonState()
        viewModel.checkAdvancedReasoningStatus()
        ForegroundService.dismissNotificationIfNotSpeaking()
    }

    // ---- Setting up the view ----

    private fun setupMessageList() {
        val binding = binding
        val layoutManager = NonScrollingOnFocusLayoutManager(requireContext()).apply {
            stackFromEnd = false
        }
        val adapter = ChatAdapter(
            viewLifecycleOwner.lifecycleScope,
            buildChatMarkwon(requireContext()),
            { text, position -> tts.speak(text, position) },
            { text, position -> tts.synthesizeToWavFile(text, position) },
            { tts.isAvailable },
            onEditMessage = { position, text -> confirmEditMessage(position, text) },
            onRedoMessage = { position, _ -> confirmResendMessage(position) },
            onDeleteMessage = { position -> confirmDeleteMessage(position) },
            onCollapse = { _scroll?.onScrollPositionChanged() },
            onSaveAsFile = { content ->
                showSaveFileDialog(requireContext(), layoutInflater, content) { fileName, extension ->
                    viewModel.saveFileWithName(fileName, extension, content)
                }
            },
        )
        _chatAdapter = adapter
        binding.chatRecyclerView.adapter = adapter
        binding.chatRecyclerView.layoutManager = layoutManager
        _scroll = ChatScrollController(
            recyclerView = binding.chatRecyclerView,
            layoutManager = layoutManager,
            adapter = adapter,
            scrollToTopButton = binding.scrollToTopButton,
            scrollToBottomButton = binding.scrollToBottomButton,
            progressBar = binding.progressBar,
            viewModel = viewModel,
            prefs = sharedPreferencesHelper,
            onReplyFollowed = {
                // The reply to a shared message has started to show: offer the way back.
                if (isShare) {
                    binding.homeButton.visibility = View.GONE
                    binding.backcopyButton.visibility = View.VISIBLE
                    isShare = false
                }
            },
        )
        adapter.updateTtsState(tts.isSpeaking, tts.speakingPosition)
        tts.display = ChatListSpeakingDisplay(binding.chatRecyclerView, adapter)
    }

    private fun setupAttachmentsAndVoice() {
        _attachments = ChatAttachmentsController(
            binding = binding,
            pending = pendingAttachments,
            launchers = AttachmentLaunchers(
                textFiles = textFilePicker,
                audio = audioPicker,
                image = imagePicker,
                pdf = pdfPicker,
                camera = cameraLauncher,
                cameraPermission = cameraPermissionLauncher,
            ),
            viewModel = viewModel,
            scope = viewLifecycleOwner.lifecycleScope,
            hideKeyboard = ::hideKeyboard,
        )
        _voice = VoiceInputController(
            binding = binding,
            viewModel = viewModel,
            prefs = sharedPreferencesHelper,
            scope = viewLifecycleOwner.lifecycleScope,
            speechLauncher = speechLauncher,
            micPermissionLauncher = permissionLauncher,
            onPttModeChanged = ::updateButtonVisibility,
            collapseInput = {
                if (viewModel.isExpandableInputEnabled.value == true) {
                    setInputExpandedState(false)
                }
            },
        )
    }

    private fun setupInputField() {
        val chatEditText = binding.chatEditText
        chatEditText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            }

            override fun afterTextChanged(s: Editable?) {
                viewModel.saveInputDraft(s?.toString().orEmpty())
                updateButtonVisibility()
                // After the buttons' own visibility change has been laid out.
                chatEditText.post { updateInputStacking() }
            }
        })
        // Bring back what was typed into this chat but not sent.
        viewModel.getInputDraft().takeIf { it.isNotEmpty() && chatEditText.text.isNullOrEmpty() }
            ?.let {
                chatEditText.setText(it)
                chatEditText.setSelection(it.length)
            }
        chatEditText.setOnReceiveContentListener(arrayOf("text/*")) { _, payload ->
            val text = payload.clip.getItemAt(0).text?.toString() ?: ""
            chatEditText.editableText.replace(chatEditText.selectionStart, chatEditText.selectionEnd, text)
            null
        }
    }

    /**
     * Edge to edge: the top bar and the input bar are the screen's chrome and extend behind
     * the status and navigation bars themselves (see [extendBarsBehindSystemBars]), so the
     * root only keeps clear of side insets (cutout, landscape navigation bar).
     */
    private fun keepRootClearOfSideInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootLayout) { v, insets ->
            val sides = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(sides.left, 0, sides.right, 0)
            insets
        }
    }

    private fun extendBarsBehindSystemBars() {
        val binding = binding
        val barPadding = binding.topBarLayout.paddingBottom   // the bars' own padding, from the layout
        val inputBarPadding = binding.chatInputContainer.paddingBottom
        // Rotation or a window resize changes how much fits on one line.
        binding.inputFieldBox.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) binding.inputFieldBox.post { updateInputStacking() }
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.topBarLayout) { v, insets ->
            val statusBars = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            v.setPadding(
                v.paddingLeft,
                statusBars.top + barPadding,
                v.paddingRight,
                v.paddingBottom
            )
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.chatInputContainer) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(
                v.paddingLeft,
                v.paddingTop,
                v.paddingRight,
                maxOf(ime.bottom, bars.bottom) + inputBarPadding   // whichever is on top right now
            )
            insets
        }
    }

    private fun setupClickListeners() {
        val binding = binding
        binding.overflowButton.setOnClickListener { showOverflowMenu() }
        binding.chatSettingsButton.setOnClickListener { openOnTop(ChatSettingsFragment()) }
        binding.modelNameTextView.setOnClickListener { openOnTop(BotModelPickerFragment()) }
        // Up: back to the chat list (the chat itself is saved automatically).
        binding.openSavedChatsButton.setOnClickListener {
            hideKeyboard()
            parentFragmentManager.showChatList()
        }
        binding.genButton.setOnClickListener { showImageGenOptions() }

        binding.sendChatButton.setOnClickListener { onSendClicked() }
        binding.sendChatButton.setOnLongClickListener {
            scroll.showLastMessage()
            true
        }

        binding.btnIncreaseFont.setOnClickListener {
            val newScale = (sharedPreferencesHelper.getFontSizeCh() + 5).coerceAtMost(300)
            sharedPreferencesHelper.saveFontSizeCh(newScale)
            chatAdapter.updateFontSize(newScale)
        }
        binding.btnDecreaseFont.setOnClickListener {
            val newScale = (sharedPreferencesHelper.getFontSizeCh() - 5).coerceAtLeast(50)
            sharedPreferencesHelper.saveFontSizeCh(newScale)
            chatAdapter.updateFontSize(newScale)
        }
        binding.btnDoneFont.setOnClickListener {
            binding.fontSizeControlsContainer.visibility = View.GONE
        }

        binding.backcopyButton.setOnClickListener {
            copyLatestMessage()
            leaveToPreviousApp()
        }
        binding.backButton.setOnClickListener { leaveToPreviousApp() }
        binding.homeButton.setOnClickListener {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(homeIntent)
        }

        binding.utilityButton.setOnClickListener {
            voice.hideTempCopyButton()
            pasteClipboardText()
        }
        binding.utilityButton.setOnLongClickListener {
            if (pasteClipboardText()) binding.sendChatButton.performClick()
            true
        }

        binding.clearButton.setOnClickListener {
            voice.hideTempCopyButton()
            binding.chatEditText.text.clear()
        }
        binding.clearButton.setOnLongClickListener {
            val textToCopy = binding.chatEditText.text.toString()
            if (textToCopy.isNotEmpty()) {
                requireContext().copyToClipboard("Chat Message", textToCopy)
                true
            } else {
                // Nothing to copy: let the system treat the long press as usual.
                false
            }
        }

        setupErrorBanner()
    }

    /** A failed request is shown in a banner above the input instead of as a chat message. */
    private fun setupErrorBanner() {
        val binding = binding
        binding.chatErrorText.setOnClickListener {
            // The banner shows three lines; server errors can be longer.
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Error")
                .setMessage(viewModel.chatError.value)
                .setPositiveButton("Close", null)
                .show()
        }
        binding.chatErrorDismiss.setOnClickListener { viewModel.clearChatError() }
        binding.chatErrorRetry.setOnClickListener {
            val index = viewModel.lastUserMessageIndex() ?: return@setOnClickListener
            viewModel.clearChatError()
            viewModel.truncateHistory(index + 1)
            viewModel.resendExistingPrompt(index, selectedSystemPrompt())
        }
    }

    /** Stacks [screen] on top of the chat, which stays underneath with its view. */
    private fun openOnTop(screen: Fragment) {
        hideKeyboard()
        parentFragmentManager.beginTransaction()
            .hide(this)
            .add(R.id.fragment_container, screen)
            .addToBackStack(null)
            .commit()
    }

    /** The system message in use, or null when it is empty: then no system role is sent. */
    private fun selectedSystemPrompt(): String? =
        sharedPreferencesHelper.getSelectedSystemMessage().prompt.trim().takeIf { it.isNotBlank() }

    // ---- The view model's state ----

    private fun observeViewModel() {
        val binding = binding
        viewModel.pendingToolApproval.observe(viewLifecycleOwner) { event ->
            event.getContentIfNotHandled()?.let { pending -> showToolApprovalDialog(pending) }
        }
        viewModel.activeChatModel.observe(viewLifecycleOwner) { model -> onActiveModelChanged(model) }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.sharedText.filterNotNull().collect { text ->
                    setSharedText(text)
                    viewModel.textConsumed()
                }
            }
        }
        viewModel.isExtendedDockEnabled.observe(viewLifecycleOwner) { isEnabled ->
            showDockButtons(isEnabled)
        }
        viewModel.chatMessages.observe(viewLifecycleOwner) { messages ->
            chatAdapter.setMessages(messages)
            updateWatermark(messages.isNotEmpty(), openingChat = scroll.isOpeningChat)
            scroll.onMessagesChanged(messages)
        }
        viewModel.chatError.observe(viewLifecycleOwner) { error ->
            binding.chatErrorBanner.visibility = if (error == null) View.GONE else View.VISIBLE
            binding.chatErrorText.text = error
            // Nothing to retry if the failed turn's message is gone.
            binding.chatErrorRetry.visibility =
                if (viewModel.lastUserMessageIndex() == null) View.GONE else View.VISIBLE
        }
        viewModel.isAwaitingResponse.observe(viewLifecycleOwner) { isAwaiting ->
            onAwaitingResponseChanged(isAwaiting)
        }
        viewModel.modelPreferenceToSave.observe(viewLifecycleOwner) { model ->
            model?.let {
                sharedPreferencesHelper.savePreferenceModelnewchat(it)
                viewModel.onModelPreferenceSaved()
            }
        }
        viewModel.autosendEvent.observe(viewLifecycleOwner) { event ->
            event.getContentIfNotHandled()?.let {
                binding.sendChatButton.performClick()
                binding.homeButton.visibility = View.GONE
                binding.backButton.visibility = View.VISIBLE
                isShare = true
                if (sharedPreferencesHelper.getAutoBack()) {
                    activity?.moveTaskToBack(true)
                }
            }
        }
        viewModel.creditsResult.observe(viewLifecycleOwner) { event ->
            event.getContentIfNotHandled()?.let { resultMessage ->
                Toast.makeText(requireContext(), resultMessage, Toast.LENGTH_LONG).show()
            }
        }
        viewModel.isExpandableInputEnabled.observe(viewLifecycleOwner) { isEnabled ->
            if (isEnabled) {
                attachExpandableInputListeners()
            } else {
                detachExpandableInputListeners()
            }
        }
        viewModel.isScrollersEnabled.observe(viewLifecycleOwner) { isEnabled ->
            scroll.setScrollersEnabled(isEnabled)
        }
        viewModel.reasoningVisibilityRefresh.observe(viewLifecycleOwner) { event ->
            event.getContentIfNotHandled()?.let {
                chatAdapter.notifyDataSetChanged()
            }
        }
        viewModel.isExtendedTopBarEnabled.observe(viewLifecycleOwner) { isTopBarEnabled ->
            updateExtendedTopBarVisibility(isTopBarEnabled)
        }
        viewModel.isVolumeScrollEnabled.observe(viewLifecycleOwner) { isEnabled ->
            doVolScroll = isEnabled
        }
        viewModel.isScrollProgressEnabled.observe(viewLifecycleOwner) { enabled ->
            scroll.setScrollProgressEnabled(enabled)
        }
        viewModel.isChatLoading.observe(viewLifecycleOwner) { isLoading ->
            if (isLoading) {
                chatAdapter.clearCache()
            } else {
                scroll.scrollToEndOnOpen()
            }
        }
        viewModel.toastUiEvent.observe(viewLifecycleOwner) { event ->
            event.getContentIfNotHandled()?.let { message ->
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
            }
        }
        viewModel.toolUiEvent.observe(viewLifecycleOwner) { event ->
            event.getContentIfNotHandled()?.let { message ->
                Snackbar.make(requireView(), message, Snackbar.LENGTH_LONG)
                    .setAction("Open Folder") { openDownloadsFolder() }
                    .show()
            }
        }
        viewModel.chatSettingsAppliedEvent.observe(viewLifecycleOwner) { event ->
            event.getContentIfNotHandled()?.let {
                updateSystemMessageButtonState()
            }
        }
        viewModel.scrollToBottomEvent.observe(viewLifecycleOwner) { event ->
            event.getContentIfNotHandled()?.let { scroll.onScrollToBottomRequested() }
        }
    }

    private fun showToolApprovalDialog(pending: ChatViewModel.PendingToolApproval) {
        val dialogBinding = DialogToolApprovalBinding.inflate(layoutInflater)

        pending.toolCalls.forEach { tc ->
            dialogBinding.toolNamesContainer.addView(
                TextView(requireContext()).apply {
                    text = "•  ${tc.function.name}"
                    textSize = 15f
                    setTextColor(
                        MaterialColors.getColor(
                            this,
                            androidx.appcompat.R.attr.colorPrimary
                        )
                    )
                }
            )
        }

        // Each tool's parameters are capped separately, so that one huge payload cannot push
        // the other tools' parameters out of view. Only what is shown is cut: approving or
        // denying acts on the complete calls.
        dialogBinding.toolParamsText.text = pending.toolCalls.joinToString("\n\n") { tc ->
            val pretty = runCatching {
                Json.parseToJsonElement(tc.function.arguments)
                    .toString()
            }.getOrDefault(tc.function.arguments)
            "«${tc.function.name}»\n${truncateForDisplay(pretty)}"
        }

        toolApprovalDialog = MaterialAlertDialogBuilder(requireContext())
            .setView(dialogBinding.root)
            // Tapping outside denies: the request must never be left waiting for an answer.
            .setOnCancelListener { viewModel.denyPendingTools() }
            .create()

        dialogBinding.approveButton.setOnClickListener {
            toolApprovalDialog?.dismiss()
            viewModel.approvePendingTools()
        }
        dialogBinding.denyButton.setOnClickListener {
            toolApprovalDialog?.dismiss()
            viewModel.denyPendingTools()
        }

        toolApprovalDialog?.show()
    }

    private fun truncateForDisplay(s: String, maxChars: Int = 400): String {
        if (s.length <= maxChars) return s
        return s.take(maxChars) + "\n…(truncated for display, +${s.length - maxChars} chars)"
    }

    private fun onActiveModelChanged(model: String?) {
        if (model != null) {
            binding.modelNameTextView.text = viewModel.getModelDisplayName(model)
            if (model.contains("google/lyria", ignoreCase = true)) {
                // Only when it is off, so that the toast is not repeated.
                if (viewModel.isStreamingEnabled.value == false) {
                    viewModel.toggleStreaming()
                    Toast.makeText(
                        requireContext(),
                        "Streaming enabled: Required for music generation",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }

            binding.genButton.visibility =
                if (viewModel.isImageGenerationModel(model)) View.VISIBLE else View.GONE

            // Web search is not available with a LAN model.
            if (viewModel.activeModelIsLan() && viewModel.isWebSearchEnabled.value == true) {
                viewModel.toggleWebSearch()
            }

            attachments.onModelChanged(model)
        }

        updateExtendedTopBarVisibility(sharedPreferencesHelper.getExtendedTopBarEnabled())
        updateModelSourceIndicator()
    }

    /** The paste button and, in the same place, either the microphone or the clear button. */
    private fun showDockButtons(extended: Boolean) {
        val binding = binding
        binding.utilityButton.visibility = if (extended) View.VISIBLE else View.GONE

        val hasText = !binding.chatEditText.text.isNullOrEmpty()
        if (extended) {
            binding.clearButton.visibility = if (hasText) View.VISIBLE else View.GONE
            binding.speechButton.visibility = if (hasText) View.GONE else View.VISIBLE
        } else {
            binding.clearButton.visibility = View.GONE
            binding.speechButton.visibility = View.GONE
        }
    }

    private fun updateInitialUI() {
        showDockButtons(sharedPreferencesHelper.getExtPreference())
    }

    /**
     * The robot of an empty chat. It can be held to talk only while the chat is empty, the
     * option is on and the robot is shown at all.
     */
    private fun updateWatermark(hasMessages: Boolean, openingChat: Boolean) {
        val watermark = binding.centerWatermarkIcon
        val isFeatureEnabled = sharedPreferencesHelper.getWatermarkSttEnabled()
        watermark.isClickable =
            !(hasMessages || !isFeatureEnabled || !sharedPreferencesHelper.isWatermarkIconVisible())
        if (hasMessages) {
            if (openingChat) {
                // An existing chat being opened: the empty-chat watermark was never
                // meant to be seen, so do not fade it out over the messages.
                watermark.animate().cancel()
                watermark.alpha = 0f
                watermark.visibility = View.GONE
            } else {
                watermark.animate()
                    .alpha(0f)
                    .setDuration(800)
                    .withEndAction { watermark.visibility = View.GONE }
                    .start()
            }
        } else if (viewModel.isChatLoading.value != true &&  // not while a chat is being read
            sharedPreferencesHelper.isWatermarkIconVisible()
        ) {
            watermark.visibility = View.VISIBLE
            watermark.animate()
                .alpha(0.50f)
                .setDuration(800)
                .start()
        }
    }

    private fun onAwaitingResponseChanged(isAwaiting: Boolean) {
        if (isAwaiting) viewModel.clearChatError()   // a new attempt supersedes the old error
        scroll.onAwaitingResponseChanged(isAwaiting)
        // This observer also fires once when the screen opens. "A reply has arrived"
        // effects (flash, speaking it aloud) are only for a reply that just finished.
        val replyJustFinished = wasAwaitingResponse && !isAwaiting
        wasAwaitingResponse = isAwaiting
        // If the request chain died (stop button, timeout) while the approval dialog was
        // open, close the orphaned dialog.
        if (!isAwaiting && toolApprovalDialog != null) {
            toolApprovalDialog?.dismiss()
            toolApprovalDialog = null
        }

        if (replyJustFinished && sharedPreferencesHelper.getConversationModeEnabled()) {
            val messages = viewModel.chatMessages.value ?: return
            speakFinishedReply(messages)
        }
        if (replyJustFinished) {
            // Re-binds the last message for its final render. Doing this when the screen
            // merely opens cross-fades a message that was already fully drawn.
            // Unless the user scrolled away, or the reply outgrew the screen and is held
            // at its start, the list ends up showing the end of the reply.
            val following = !viewModel.userScrolledDuringStream
            val scroll = scroll
            chatAdapter.finalizeStreaming { scroll.finishReply(following) }
        }
        binding.sendChatButton.isEnabled = true
        if (isAwaiting) {
            binding.sendChatButton.setIconResource(R.drawable.ic_stop)
        } else {
            binding.sendChatButton.icon = originalSendIcon
            if (replyJustFinished) flashReplyArrived()
        }

        if (!isAwaiting &&
            sharedPreferencesHelper.getDisableWebSearchAfterSend() &&
            viewModel.isWebSearchEnabled.value == true
        ) {
            viewModel.toggleWebSearch()   // it is on, so this turns it off and saves that
            Toast.makeText(
                requireContext(),
                "Web search auto-disabled (one-time use)",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    /** Conversation mode: the reply that has just finished is read aloud. */
    private fun speakFinishedReply(messages: List<FlexibleMessage>) {
        if (messages.isEmpty()) return
        val lastMessage = messages.last()
        if (lastMessage.role == "assistant" &&
            viewModel.getMessageText(lastMessage.content) != "working..." &&
            lastMessage.toolCalls == null
        ) {
            // Spoken from here rather than through the message's own button, so that it
            // works when the user has scrolled away and the message is off screen.
            binding.chatRecyclerView.post {
                if (view == null) return@post
                val position = messages.size - 1
                val text = viewModel.getMessageText(lastMessage.content)
                if (text.isNotEmpty()) {
                    ForegroundService.stopTtsSpeaking()
                    tts.speak(text, position)
                }
            }
        }
    }

    /** The model name, and optionally the screen's edge, flash once: red for an error. */
    private fun flashReplyArrived() {
        val messages = viewModel.chatMessages.value
        if (messages.isNullOrEmpty()) return
        val lastMessage = messages.last()
        if (lastMessage.role != "assistant") return

        val modelName = binding.modelNameTextView
        val originalColor = modelName.currentTextColor
        val isError = lastMessage.content
            .let { it as? JsonPrimitive }?.content?.startsWith("**Error:**") == true
        val targetColor = if (isError) "#8c1911".toColorInt()
        else "#222f3d".toColorInt()
        modelName.animateColor(originalColor, targetColor, 1000)
        modelName.animateColor(targetColor, originalColor, 3000)
        if (sharedPreferencesHelper.getAnimateBarOnError()) {
            binding.borderOverlayView.animateOutlineFlash(
                targetColorStr = if (isError) "#8c1911" else "#6D2E0F",
                glowDuration = 600,
                stayDuration = 1600,
                fadeDuration = 600,
                maxStrokeWidth = 12
            )
        }
    }

    private fun openDownloadsFolder() {
        val path = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "oxproxion"
        )
        if (!path.exists()) path.mkdirs()
        val intent = Intent(Intent.ACTION_VIEW)

        // File managers take the folder as a file:// URI, which StrictMode would otherwise
        // refuse to let leave the app.
        try {
            val m =
                StrictMode::class.java.getMethod("disableDeathOnFileUriExposure")
            m.invoke(null)
        } catch (e: Exception) {
            e.printStackTrace()
        }

        intent.setDataAndType(
            "file://${path.absolutePath}".toUri(),
            "resource/folder"
        )
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        startActivity(Intent.createChooser(intent, "Open with File Manager"))
    }

    // ---- Requests from the activity and from other screens ----

    private fun startSpeechIfAskedTo() {
        val shouldStartStt = arguments?.getBoolean(ARG_START_STT, false) ?: false
        if (shouldStartStt) {
            arguments?.remove(ARG_START_STT)  // so that it happens once
            startSpeechRecognitionSafely()
        }
    }

    fun startSpeechRecognitionSafely() {
        hideKeyboard()
        voice.requestSpeechRecognition()
    }

    fun onOpenedFromNotification() {
        binding.homeButton.visibility = View.GONE
        binding.backButton.visibility = View.VISIBLE
        binding.backcopyButton.visibility = View.VISIBLE
    }

    private fun listenForFragmentResults() {
        val binding = binding
        // Launched from Settings → Display & Theme (font / font size buttons)
        parentFragmentManager.setFragmentResultListener(
            UI_REQUEST_KEY,
            viewLifecycleOwner
        ) { _, bundle ->
            when (bundle.getString(UI_REQUEST_ACTION)) {
                UI_ACTION_FONT_DIALOG -> showFontPicker()
                UI_ACTION_FONT_SIZE -> binding.fontSizeControlsContainer.visibility = View.VISIBLE
            }
        }

        // Settings → Display → Robot on Empty Chats, changed while this chat is open underneath
        parentFragmentManager.setFragmentResultListener(
            WATERMARK_VISIBILITY_KEY,
            viewLifecycleOwner
        ) { _, bundle ->
            val visible = bundle.getBoolean(WATERMARK_VISIBLE, true)
            val isChatEmpty = viewModel.chatMessages.value.isNullOrEmpty()
            val watermark = binding.centerWatermarkIcon
            watermark.animate().cancel()
            if (visible && isChatEmpty) {
                watermark.visibility = View.VISIBLE
                watermark.isClickable = sharedPreferencesHelper.getWatermarkSttEnabled()
                watermark.animate().alpha(0.50f).setDuration(300).start()
            } else if (!visible) {
                watermark.isClickable = false
                watermark.alpha = 0f
                watermark.visibility = View.GONE
            }
        }

        // The model picked in BotModelPickerFragment for this chat.
        parentFragmentManager.setFragmentResultListener(
            BotModelPickerFragment.CHAT_MODEL_REQUEST,
            viewLifecycleOwner
        ) { _, bundle ->
            val modelString = bundle.getString(BotModelPickerFragment.RESULT_MODEL)
                ?: return@setFragmentResultListener
            val newModelSupportsWebp = viewModel.supportsWebp(modelString)
            val isStagedImageWebp = pendingAttachments.imageMime == "image/webp"
            val historyHasWebp = viewModel.hasWebpInHistory()
            val hasImagesInCurrentChat = viewModel.hasImagesInChat()
            if (!newModelSupportsWebp && (isStagedImageWebp || historyHasWebp)) {
                Toast.makeText(
                    requireContext(),
                    "Cannot switch: Model does not support WebP image in chat.",
                    Toast.LENGTH_LONG
                ).show()
            } else if (hasImagesInCurrentChat && !viewModel.isVisionModel(modelString)) {
                Toast.makeText(
                    requireContext(),
                    "Cannot switch: Model does not support images and current chat has images.",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                viewModel.setModel(modelString)
                if (viewModel.activeModelIsLan()) {
                    checkLocalNetworkPermission()
                }
            }
        }
        parentFragmentManager.setFragmentResultListener(PROMPT_REQUEST_KEY, viewLifecycleOwner) { _, bundle ->
            val prompt = bundle.getString(PROMPT_TEXT)
            prompt?.let {
                binding.chatEditText.text.clear()
                binding.chatEditText.setText(it)
            }
        }
    }

    private fun setSharedText(sharedText: String) {
        val chatEditText = binding.chatEditText
        if (sharedText.isBlank()) {
            chatEditText.setText("")
            return
        }

        chatEditText.setText(sharedText.trim())
        chatEditText.setSelection(chatEditText.length())
    }

    // ---- Sending ----

    private fun onSendClicked() {
        voice.hideTempCopyButton()
        if (viewModel.isAwaitingResponse.value == true) {
            scroll.resetFollowLock()
            viewModel.cancelCurrentRequest()
            return
        }
        if (!canReachModel()) return
        if (viewModel.isTranscriptionModel(viewModel.activeChatModel.value) && pendingAttachments.audioBytes != null) {
            sendAudioForTranscription()
            return
        }
        sendMessage()
    }

    /** Whether there is somewhere to send to: a LAN endpoint, or an API key. Says so if not. */
    private fun canReachModel(): Boolean {
        if (viewModel.activeModelIsLan()) {
            if (viewModel.getLanEndpoint().isNullOrBlank()) {
                Toast.makeText(requireContext(), "LAN endpoint is not configured.", Toast.LENGTH_SHORT).show()
                return false
            }
        } else if (viewModel.activeChatApiKey.isBlank()) {
            Toast.makeText(requireContext(), "API Key is not set.", Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    private fun sendAudioForTranscription() {
        hideKeyboard()
        scroll.resetFollowLock()

        val audioBytes = pendingAttachments.audioBytes ?: return
        val audioFormat = pendingAttachments.audioFormat ?: "wav"

        if (viewModel.activeModelIsLan()) {
            viewModel.sendTranscriptionLan(
                audioBytes,
                audioFormat,
                "audio.$audioFormat"
            )
        } else {
            viewModel.sendTranscriptionOpenRouter(audioBytes, audioFormat)
        }

        attachments.clearSentAudio()
    }

    private fun sendMessage() {
        hideKeyboard()
        scroll.resetFollowLock()
        val chatEditText = binding.chatEditText
        val prompt = promptVariables.substitute(
            pendingAttachments.promptWithFiles(chatEditText.text.toString().trim())
        )
        val systemPrompt = promptVariables.substitute(sharedPreferencesHelper.getSelectedSystemMessage().prompt)
            .trim()
            .takeIf { it.isNotBlank() }   // null if empty → no system role sent
        val imageUrl = pendingAttachments.imageDataUrl()
        if (prompt.isBlank() && imageUrl == null) return

        chatEditText.setText("")
        chatEditText.text.clear()

        val userContent = if (imageUrl != null) {
            buildJsonArray {
                if (prompt.isNotBlank()) {
                    add(
                        JsonObject(
                            mapOf(
                                "type" to JsonPrimitive("text"),
                                "text" to JsonPrimitive(prompt)
                            )
                        )
                    )
                }
                add(
                    JsonObject(
                        mapOf(
                            "type" to JsonPrimitive("image_url"),
                            "image_url" to JsonObject(
                                mapOf(
                                    "url" to JsonPrimitive(imageUrl)
                                )
                            )
                        )
                    )
                )
            }
        } else {
            JsonPrimitive(prompt)
        }
        viewModel.sendUserMessage(userContent, systemPrompt)
        attachments.clearSentMessageAttachments()
    }

    /** Pastes the clipboard's text over the selection. False, with a toast, if there is none. */
    private fun pasteClipboardText(): Boolean {
        val chatEditText = binding.chatEditText
        val clipboard =
            requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip
        if (clip == null || clip.itemCount == 0) {
            Toast.makeText(requireContext(), "Nothing to paste", Toast.LENGTH_SHORT).show()
            return false
        }
        // Null when the clipboard holds something else: an image, a URI.
        val text = clip.getItemAt(0).text
        if (text == null) {
            Toast.makeText(
                requireContext(),
                "Clipboard does not contain text",
                Toast.LENGTH_SHORT
            ).show()
            return false
        }
        chatEditText.text.replace(chatEditText.selectionStart, chatEditText.selectionEnd, text.toString())
        return true
    }

    // ---- Acting on a message ----

    private fun confirmEditMessage(position: Int, text: String) {
        val chatEditText = binding.chatEditText
        val attachments = attachments
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Edit this message?")
            .setMessage(
                "This will load the message into the prompt box for editing and remove it along with " +
                        "all following messages (AI responses and later prompts) from the chat history. " +
                        "This action cannot be undone.\n\nProceed?"
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Edit") { _, _ ->
                attachments.discardImage()
                viewModel.truncateHistory(position)
                chatEditText.setText(text)
                chatEditText.setSelection(text.length)
                chatEditText.showKeyboard()
            }
            .setCancelable(true)
            .show()
    }

    private fun confirmResendMessage(position: Int) {
        val scroll = scroll
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Resend this message?")
            .setMessage(
                "This will remove all following messages from the chat, then resend the prompt " +
                        "automatically to generate a new response. This action cannot be undone.\n\nProceed?"
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Resend") { _, _ ->
                // The message itself stays; everything after it goes.
                viewModel.truncateHistory(position + 1)
                viewModel.resendExistingPrompt(position, selectedSystemPrompt())
                scroll.revealLastMessage()
            }
            .setCancelable(true)
            .show()
    }

    private fun confirmDeleteMessage(position: Int) {
        val scroll = scroll
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Delete this message?")
            .setMessage(
                "This will remove the message and all following responses from the chat. " +
                        "This action cannot be undone.\n\nProceed?"
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                viewModel.deleteMessageAt(position)
                scroll.revealLastMessage()
            }
            .setCancelable(true)
            .show()
    }

    fun copyLatestMessage() {
        chatAdapter.getLatestPlainText()?.let { text ->
            if (text.isNotBlank()) {
                requireContext().copyToClipboard("Copied", text)
                requireContext().toastCopied("Copied")
            }
        }
    }

    // ---- The input bar ----

    private fun updateSystemMessageButtonState() {
        updateChatEditTextHint()
    }

    private fun updateChatEditTextHint() {
        val selectedMessage = sharedPreferencesHelper.getSelectedSystemMessage()
        val isDefault = selectedMessage.isDefault
        val title = selectedMessage.title.trim()
        if (isDefault) {
            binding.chatEditText.hint = "Type a message..."
        } else {
            binding.chatEditText.hint = "($title) Type a message..."
        }
    }

    private fun updateButtonVisibility() {
        val binding = binding
        val clearButton = binding.clearButton
        val speechButton = binding.speechButton
        if (clearButton.isGone && speechButton.isGone) return

        val hasText = !binding.chatEditText.text.isNullOrEmpty()

        if (sharedPreferencesHelper.isPushToTalkMode()) {
            // In Push to Talk mode the microphone button is the way back to typing, always shown.
            speechButton.setIconResource(R.drawable.ic_keyboard)
            speechButton.visibility = View.VISIBLE
            clearButton.visibility = if (hasText) View.VISIBLE else View.GONE
        } else {
            speechButton.setIconResource(R.drawable.ic_mic)
            if (hasText) {
                clearButton.visibility = View.VISIBLE
                speechButton.visibility = View.GONE
            } else {
                clearButton.visibility = View.GONE
                speechButton.visibility = View.VISIBLE
            }
        }
    }

    /**
     * "Expand Input on Focus": the input takes over the screen while it is being typed in.
     * The buttons then sit in the row under the text, as they do whenever the text wraps.
     */
    private fun setInputExpandedState(expanded: Boolean) {
        val binding = binding
        isInputExpanded = expanded
        updateBackCallback()

        fun View.fillHeight(fill: Boolean) {
            val lp = layoutParams as LinearLayout.LayoutParams
            lp.height = if (fill) 0 else LinearLayout.LayoutParams.WRAP_CONTENT
            lp.weight = if (fill) 1f else 0f
            layoutParams = lp
        }
        binding.chatInputContainer.layoutParams = binding.chatInputContainer.layoutParams.apply {
            height =
                if (expanded) LinearLayout.LayoutParams.MATCH_PARENT else LinearLayout.LayoutParams.WRAP_CONTENT
        }
        binding.inputFieldBox.fillHeight(expanded)
        binding.chatInputRow.fillHeight(expanded)
        val fillOrWrap =
            if (expanded) LinearLayout.LayoutParams.MATCH_PARENT else LinearLayout.LayoutParams.WRAP_CONTENT
        binding.chatEditText.layoutParams = binding.chatEditText.layoutParams.apply { height = fillOrWrap }
        binding.pttButton.layoutParams = binding.pttButton.layoutParams.apply {
            height = if (expanded) LinearLayout.LayoutParams.MATCH_PARENT
            else resources.getDimensionPixelSize(R.dimen.touch_target_size)
        }
        binding.chatEditText.maxLines = if (expanded) Integer.MAX_VALUE else 5
        binding.chatFrameView.visibility = if (expanded) View.GONE else View.VISIBLE
        updateInputStacking()
    }

    /**
     * Places the button groups beside the text while it fits on one line, and in the row
     * underneath once it needs more (or while the input is expanded).
     */
    private fun updateInputStacking() {
        // Also reached from posted callbacks, which can outlive the view.
        val binding = _binding ?: return
        val chatEditText = binding.chatEditText
        val inputFieldBox = binding.inputFieldBox
        val leftButtonContainer = binding.leftButtonContainer
        val rightButtonContainer = binding.rightButtonContainer
        val text = chatEditText.text?.toString().orEmpty()
        // Judge by the width the text has when the buttons are beside it. Using the current
        // line count would flip back and forth, since stacking itself makes the text wider.
        val besideWidth =
            inputFieldBox.width - inputFieldBox.paddingLeft - inputFieldBox.paddingRight -
                    leftButtonContainer.width - rightButtonContainer.width -
                    chatEditText.paddingLeft - chatEditText.paddingRight
        val fitsOnOneLine = besideWidth <= 0 || // not laid out yet
                ('\n' !in text && chatEditText.paint.measureText(text) <= besideWidth)
        val stacked = isInputExpanded || !fitsOnOneLine
        val target = if (stacked) binding.inputButtonRow else binding.chatInputRow
        if (leftButtonContainer.parent === target) return

        (leftButtonContainer.parent as ViewGroup).removeView(leftButtonContainer)
        (rightButtonContainer.parent as ViewGroup).removeView(rightButtonContainer)
        target.addView(leftButtonContainer, 0)
        target.addView(rightButtonContainer)
        binding.inputButtonRow.visibility = if (stacked) View.VISIBLE else View.GONE
    }

    private fun attachExpandableInputListeners() {
        val binding = binding
        // Typing expands the input.
        binding.chatEditText.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                setInputExpandedState(true)
            }
        }
        // The keyboard closing (Back, or hideKeyboard()) collapses it again.
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val isKeyboardVisible = insets.isVisible(WindowInsetsCompat.Type.ime())

            // The flag, not hasFocus(): the text box can keep focus with the keyboard closed.
            if (!isKeyboardVisible && isInputExpanded) {
                setInputExpandedState(false)
                binding.chatEditText.clearFocus()
            }
            insets
        }
    }

    private fun detachExpandableInputListeners() {
        // The option may have been turned off while the input was expanded.
        setInputExpandedState(false)
        binding.chatEditText.onFocusChangeListener = null
        ViewCompat.setOnApplyWindowInsetsListener(binding.root, null)
    }

    private fun updateBackCallback() {
        if (view == null) return
        closeMenuOnBack.isEnabled = isInputExpanded
    }

    fun onBackPressed(): Boolean {
        if (isInputExpanded) {
            setInputExpandedState(false)
        }
        binding.chatEditText.clearFocus()
        updateBackCallback()
        return false
    }

    private fun View.showKeyboard() {
        doOnPreDraw {
            if (!isFocusable || !isFocusableInTouchMode) return@doOnPreDraw
            requestFocus()
            windowInsetsController?.show(WindowInsets.Type.ime())
        }
    }

    private fun hideKeyboard() {
        val view = view ?: return
        val imm = activity?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    // ---- The top bar ----

    /** The quick toggles that lived here are in Chat Settings now; only the Home button is left. */
    private fun updateExtendedTopBarVisibility(extendedEnabled: Boolean) {
        binding.homeButton.visibility = if (extendedEnabled) View.VISIBLE else View.GONE
    }

    private fun updateHomeButtonVisibility() {
        updateExtendedTopBarVisibility(sharedPreferencesHelper.getExtendedTopBarEnabled())
    }

    /** Back to the app the message was shared from: this one goes to the background. */
    private fun leaveToPreviousApp() {
        binding.backButton.visibility = View.GONE
        binding.backcopyButton.visibility = View.GONE
        updateHomeButtonVisibility()
        activity?.moveTaskToBack(true)
    }

    private fun updateModelSourceIndicator() {
        val isLan = viewModel.activeModelIsLan()
        val iconRes = if (isLan) R.drawable.ic_lan2 else R.drawable.ic_cloudnew2
        val description = if (isLan) "LAN Model" else "Cloud Model"

        binding.modelNameTextView.setCompoundDrawablesRelativeWithIntrinsicBounds(
            null,
            null,
            ContextCompat.getDrawable(requireContext(), iconRes),
            null
        )
        binding.modelNameTextView.contentDescription = description
    }

    /** Whole-chat actions that are not settings: copy, export, print, plus app settings. */
    private fun showOverflowMenu() {
        hideKeyboard()
        val hasMessages = !viewModel.chatMessages.value.isNullOrEmpty()
        PopupMenu(requireContext(), binding.overflowButton).apply {
            fun item(title: String, enabled: Boolean = true, action: () -> Unit) {
                menu.add(title).apply {
                    isEnabled = enabled
                    setOnMenuItemClickListener { action(); true }
                }
            }
            item("Copy chat", hasMessages) { copyChat() }
            item("Copy chat as Markdown", hasMessages) { copyChatAsMarkdown() }
            item("Save as HTML", hasMessages) { saveChatHtml() }
            item("Print", hasMessages) { printChat() }
            item("Correct typed text", !binding.chatEditText.text.isNullOrBlank()) { correctInputText() }
            if (viewModel.hasWgTunnelName()) {
                item("Start WireGuard tunnel") { viewModel.startWireGuardTunnelManually() }
                item("Stop WireGuard tunnel") { viewModel.stopWireGuardTunnelManually() }
            }
            item("Settings") { openOnTop(SettingsFragment()) }
        }.show()
    }

    private fun copyChatAsMarkdown() {
        val chatText = viewModel.getFormattedChatHistory()
        if (chatText.isNotBlank()) {
            requireContext().copyToClipboard("Chat History (Markdown)", chatText)
            requireContext().toastCopied("Chat copied as Markdown!")
        } else {
            Toast.makeText(requireContext(), "Nothing to Copy", Toast.LENGTH_SHORT).show()
        }
    }

    private fun copyChat() {
        val chatText = viewModel.getFormattedChatHistoryPlainText()
        if (chatText.isNotBlank()) {
            requireContext().copyToClipboard("Chat History", chatText)
            requireContext().toastCopied("Chat Copied!")
        } else {
            Toast.makeText(requireContext(), "Nothing to Copy", Toast.LENGTH_SHORT).show()
        }
    }

    // Printing and saving touch no view, so they are not tied to the view's lifetime.
    private fun printChat() {
        lifecycleScope.launch {
            val chatHtml = viewModel.getFormattedChatHistoryStyledHtml()
            if (chatHtml.isNotBlank()) {
                printChatHtml(requireContext(), viewModel.activeChatModel.value ?: "Unknown", chatHtml)
            } else {
                Toast.makeText(requireContext(), "Nothing to print", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun saveChatHtml() {
        lifecycleScope.launch {
            val innerHtml = viewModel.getFormattedChatHistoryStyledHtml()
            if (innerHtml.isNotBlank()) {
                // The view model reports the result itself, through toolUiEvent.
                viewModel.saveHtmlToDownloads(innerHtml)
            } else {
                Toast.makeText(requireContext(), "Nothing to save", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun correctInputText() {
        val chatEditText = binding.chatEditText
        val inputText = chatEditText.text.toString().trim()
        when {
            inputText.isBlank() -> return
            viewModel.activeChatApiKey.isBlank() && !viewModel.utilityModelIsLan() ->
                Toast.makeText(requireContext(), "API Key is not set.", Toast.LENGTH_SHORT).show()

            else -> {
                viewLifecycleOwner.lifecycleScope.launch {
                    val corrected = viewModel.correctText(inputText)
                    if (!corrected.isNullOrBlank()) {
                        chatEditText.setText(corrected)
                        chatEditText.setSelection(corrected.length)
                    } else {
                        Toast.makeText(requireContext(), "Correction failed", Toast.LENGTH_SHORT)
                            .show()
                    }
                }
            }
        }
    }

    private fun showImageGenOptions() {
        val model = viewModel.activeChatModel.value ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val caps = viewModel.getImageGenCapabilities(model)
            ImageGenOptionsDialogs(requireContext(), sharedPreferencesHelper).show(model, caps)
        }
    }

    // ---- Fonts ----

    private fun applySavedFont() {
        val typeface = ChatFonts.typefaceForKey(requireContext(), sharedPreferencesHelper.getSelectedFont())
        binding.chatEditText.typeface = typeface ?: Typeface.DEFAULT
        chatAdapter.updateFont(typeface)
    }

    private fun showFontPicker() {
        val chatEditText = binding.chatEditText
        val chatAdapter = chatAdapter
        showFontPickerDialog(requireContext(), sharedPreferencesHelper) { typeface ->
            chatEditText.typeface = typeface
            chatAdapter.updateFont(typeface)
        }
    }

    // ---- Volume keys ----

    override fun handleKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (tts.isSpeaking) return false // the keys set the volume while a message is read aloud

                val hasMessages = (viewModel.chatMessages.value?.size ?: 0) > 0
                if (doVolScroll && hasMessages) {
                    val scroll = _scroll ?: return false
                    when {
                        event?.isLongPress == true -> {
                            binding.scrollToTopButton.performClick()
                            scroll.scrollToPreviousScreen()
                        }

                        event?.repeatCount == 0 -> scroll.scrollToPreviousScreen()
                    }
                    return true
                }
            }

            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (tts.isSpeaking) return false

                val messages = viewModel.chatMessages.value ?: emptyList()
                if (doVolScroll && messages.isNotEmpty()) {
                    val scroll = _scroll ?: return false
                    when {
                        event?.isLongPress == true -> {
                            binding.scrollToBottomButton.performClick()
                            scroll.scrollToNextScreen()
                        }

                        event?.repeatCount == 0 -> scroll.scrollToNextScreen()
                    }
                    return true
                }
            }
        }
        return false
    }

    // ---- "A reply has arrived" flashes ----

    private fun track(animator: Animator) {
        viewAnimators += animator
        animator.doOnEnd { viewAnimators -= animator }
    }

    private fun TextView.animateColor(from: Int, to: Int, dur: Long) {
        ValueAnimator.ofArgb(from, to).apply {
            duration = dur
            addUpdateListener { setTextColor(it.animatedValue as Int) }
            track(this)
            start()
        }
    }

    /** An outline that glows in, stays for [stayDuration] and fades out again. */
    private fun View.animateOutlineFlash(
        targetColorStr: String,
        glowDuration: Long = 1000,
        stayDuration: Long = 500,
        fadeDuration: Long = 1000,
        maxStrokeWidth: Int = 6
    ) {
        val bgColor = Color.TRANSPARENT

        val outlineDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(bgColor)
            setStroke(maxStrokeWidth, bgColor)
            cornerRadius = 60f
        }

        this.background = outlineDrawable

        val targetColor = targetColorStr.toColorInt()

        val glowAnimator = ValueAnimator.ofArgb(bgColor, targetColor).apply {
            duration = glowDuration
            addUpdateListener { animator ->
                val color = animator.animatedValue as Int
                outlineDrawable.setStroke(maxStrokeWidth, color)
            }
        }

        val fadeAnimator = ValueAnimator.ofArgb(targetColor, bgColor).apply {
            duration = fadeDuration
            startDelay = glowDuration + stayDuration

            addUpdateListener { animator ->
                val color = animator.animatedValue as Int
                outlineDrawable.setStroke(maxStrokeWidth, color)
            }
        }

        track(glowAnimator)
        track(fadeAnimator)
        glowAnimator.start()
        fadeAnimator.start()
    }

    // ---- Housekeeping when the screen opens ----

    private fun checkLocalNetworkPermission() {
        // Android 17 (API 37) requires explicit local network permission
        if (Build.VERSION.SDK_INT >= 37) {
            if (ContextCompat.checkSelfPermission(
                    requireContext(),
                    "android.permission.ACCESS_LOCAL_NETWORK"
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                localNetworkPermissionLauncher.launch("android.permission.ACCESS_LOCAL_NETWORK")
            }
        }
    }

    /** A channel earlier versions created and no longer use. */
    private fun deleteObsoleteNotificationChannel() {
        val notificationManager =
            context?.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (notificationManager != null) {
            val channels = notificationManager.notificationChannels
            val channelIds = channels.map { it.id }
            if (channelIds.contains("SilentUpdatesChannel")) {
                notificationManager.deleteNotificationChannel("SilentUpdatesChannel")
            }
        }
    }

    /** Temp copies made when a message's image was opened in another app. */
    private fun clearStaleViewedImages() {
        try {
            requireContext().cacheDir.listFiles { file ->
                file.name.startsWith("view_") &&
                        (file.name.endsWith(".png") || file.name.endsWith(".jpg") || file.name.endsWith(
                            ".webp"
                        ))
            }?.forEach { file ->
                file.delete()
            }
        } catch (e: Exception) {
            // Never crash on cache cleanup
        }
    }

    private fun maybeShowLanTlsMigrationNotice() {
        // One-time notice for the v3.0 TLS change: https endpoint + insecure toggle off
        val endpoint = sharedPreferencesHelper.getLanEndpoint()?.trim() ?: return
        if (!endpoint.startsWith("https://", ignoreCase = true)) return
        if (sharedPreferencesHelper.getAllowInsecureLanTls()) return
        if (sharedPreferencesHelper.isLanTlsNoticeShown()) return

        sharedPreferencesHelper.saveLanTlsNoticeShown(true)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("LAN security change")
            .setMessage(
                "For better security, this version now validates HTTPS certificates when " +
                        "connecting to your LAN server.\n\n" +
                        "Your endpoint ($endpoint) uses HTTPS. If your server has a valid " +
                        "certificate, nothing changes. If its certificate doesn't validate, " +
                        "for example because it is self-signed, connections will fail until " +
                        "you turn on \"Skip Certificate Checks\" in LAN Settings."
            )
            .setPositiveButton("Open LAN Settings") { _, _ ->
                parentFragmentManager.beginTransaction()
                    .hide(this)
                    .add(R.id.fragment_container, LanSettingsFragment())
                    .addToBackStack(null)
                    .commit()
            }
            .setNegativeButton("Later", null)
            .show()
    }
}
