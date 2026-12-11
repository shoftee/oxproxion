package io.github.stardomains3.oxproxion

import android.animation.ObjectAnimator
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Environment
import android.os.StrictMode
import android.text.SpannableString
import android.text.Spanned
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.recyclerview.widget.RecyclerView
import coil.ImageLoader
import coil.request.ImageRequest
import com.google.android.material.snackbar.Snackbar
import io.noties.markwon.Markwon
import io.noties.markwon.utils.NoCopySpannableFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.time.Duration.Companion.milliseconds

class ChatAdapter(
    private val scope: CoroutineScope, // <--- 1. REQUIRED: Pass viewLifecycleOwner.lifecycleScope here
    private val markwon: Markwon,
    private val onSpeakText: (String, Int) -> Unit,
    private val onSynthesizeToWavFile: (String, Int) -> Unit,
    private val ttsAvailable: Boolean,
    private val onEditMessage: (Int, String) -> Unit,
    private val onRedoMessage: (Int, JsonElement) -> Unit,
    private val onDeleteMessage: (Int) -> Unit,
    private val onCollapse: () -> Unit,
    private val onSaveAsFile: (String) -> Unit





) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private var customUserColor: Int? = null
    private var bubbleColorsLoaded = false
    private var customAiTextColor: Int? = null
    private var customUserTextColor: Int? = null

    private val collapsedStates = mutableMapOf<String, Boolean>()
    /** The Collapse Thinking setting the per-block states in [collapsedStates] were made under. */
    private var thinkingCollapsedByDefault: Boolean? = null
    private data class CachedRender(
        val textSizePx: Float,
        val textColor: Int,
        val maxWidthPx: Int,
        val content: Spanned
    )

    private val renderCache = HashMap<FlexibleMessage, CachedRender>()

    private val noCopyFactory = NoCopySpannableFactory.getInstance()
    var isSpeaking = false
    var currentSpeakingPosition = -1
    private var currentTypeface: Typeface = Typeface.DEFAULT
    private val messages = mutableListOf<FlexibleMessage>()
    private var currentFontScale: Int = 100

    // 2. OPTIMIZATION: Conflated Channel for throttling
    private val updateChannel = Channel<FlexibleMessage>(Channel.CONFLATED)



    init {
        // 3. OPTIMIZATION: Consumer loop
        scope.launch(Dispatchers.Main) {
            for (newMessage in updateChannel) {
                if (messages.isNotEmpty()) {
                    messages[messages.size - 1] = newMessage
                    // Send "STREAMING" payload to avoid full re-bind
                    notifyItemChanged(messages.size - 1, "STREAMING")
                }
                // Throttle updates to ~20fps
                delay(50.milliseconds)
            }
        }
    }

    companion object {
        const val VIEW_TYPE_USER = 1
        const val VIEW_TYPE_ASSISTANT = 2
        const val VIEW_TYPE_THINKING = 3
        const val VIEW_TYPE_HIDDEN = 4
        /** Characters of a tool result shown in the Tool Used details. */
        private const val TOOL_RESULT_PREVIEW = 1500
        private val prettyJsonFormat = Json { prettyPrint = true; prettyPrintIndent = "  " }
    }

    // --- DATA HELPERS ---
    fun updateFontSize(scalePercent: Int) {
        currentFontScale = scalePercent.coerceIn(50, 200) // clamp 50%-200%
        notifyDataSetChanged()
    }
    private fun getMessageText(content: JsonElement): String {
        if (content is JsonPrimitive) return content.content
        if (content is JsonArray) {
            return content.firstNotNullOfOrNull { item ->
                (item as? JsonObject)?.takeIf { it["type"]?.jsonPrimitive?.contentOrNull == "text" }?.get("text")?.jsonPrimitive?.content
            } ?: ""
        }
        return ""
    }
    private fun getImageDataUrl(content: JsonElement): String? {
        if (content is JsonArray) {
            return content.firstNotNullOfOrNull { item ->
                (item as? JsonObject)?.takeIf { it["type"]?.jsonPrimitive?.contentOrNull == "image_url" }
                    ?.get("image_url")?.jsonObject?.get("url")?.jsonPrimitive?.content
            }
        }
        return null
    }

    private fun getImageBase64(content: JsonElement): String? {
        if (content is JsonArray) {
            return content.firstNotNullOfOrNull { item ->
                (item as? JsonObject)?.takeIf { it["type"]?.jsonPrimitive?.contentOrNull == "image_url" }?.get("image_url")?.jsonObject?.get("url")?.jsonPrimitive?.content?.substringAfter(",")
            }
        }
        return null
    }
    private fun renderMarkdown(
        rawText: String,
        textView: TextView
    ): Spanned {
        return try {
            LatexPreprocessor.render(markwon, rawText, textView)
        } catch (e: RuntimeException) {
            if (e.message?.contains("Prism4j") == true ||
                e.message?.contains("entry nodes") == true
            ) {
                SpannableString(rawText)
            } else {
                throw e
            }
        }
    }

    private fun setRenderedMarkdown(
        textView: TextView,
        rawText: String
    ) {
        markwon.setParsedMarkdown(
            textView,
            renderMarkdown(rawText, textView)
        )
    }

    private fun getPreRenderedContent(
        message: FlexibleMessage,
        textView: TextView
    ): Spanned {
        val style = LatexPreprocessor.styleFor(textView)

        renderCache[message]?.let { cached ->
            if (cached.textSizePx == style.textSizePx &&
                cached.textColor == style.textColor &&
                cached.maxWidthPx == style.maxWidthPx
            ) {
                return cached.content
            }
        }

        val text = getMessageText(message.content)

        val rendered = renderMarkdown(text, textView)

        renderCache[message] = CachedRender(
            textSizePx = style.textSizePx,
            textColor = style.textColor,
            maxWidthPx = style.maxWidthPx,
            content = rendered
        )

        return rendered
    }



    /*private fun ensureTableSpacing(md: String): String {
        val pattern = Regex(
            """(^[\t >]*([-+*]|\d+\.)\s+(?:\\\$\\\[ ?[ xX]?\\]\\\s+)?[^\n]*)\n(?=\|)""",
            RegexOption.MULTILINE
        )
        return md.replace(pattern) { "${it.value}\n\n" }
    }*/
    fun clearCache() {
        renderCache.clear()
        collapsedStates.clear()
    }
    fun getLatestPlainText(): String? {
        return messages.lastOrNull()?.let { getMessageText(it.content) }
    }

    /*  ANDROID STUDIO gives issues with this but never had prob. grok 4.1 said above it good private fun ensureTableSpacing(md: String): String {
         // Detect any list marker (unordered, ordered, task) followed by a table start
         val pattern = Regex("""(^[\t >]*([-+*]|\d+\.)\s+(?:$$[ xX]$$\s+)?[^\n]*)\n(?=\|)""")
         return md.replace(pattern) { matchResult ->
             "${matchResult.value}\n\n"
         }
     }*/

    /* old works keep lumo gave above as improvement private fun ensureTableSpacing(markdown: String): String {
        val pattern = Regex("([^\\n])\\n(\\s*\\|.*\\|\\n)(\\s*\\|[\\s:-]+\\|)")
        return markdown.replace(pattern, "$1\n\n$2$3")
    }*/

    // --- PUBLIC METHODS ---

    fun updateTtsState(speaking: Boolean, position: Int) {
        isSpeaking = speaking
        currentSpeakingPosition = position
    }

    fun updateFont(newTypeface: Typeface?) {
        currentTypeface = newTypeface ?: Typeface.DEFAULT
        notifyDataSetChanged()
    }

    fun finalizeStreaming() {
        scope.launch(Dispatchers.Main) {
            delay(100.milliseconds)

            if (messages.isNotEmpty()) {
                // The full bind performs and caches the final Markdown/LaTeX render.
                notifyItemChanged(messages.lastIndex)
            }
        }
    }

    fun setMessages(newMessages: List<FlexibleMessage>) {
        if (newMessages.isEmpty() || (messages.isEmpty() && newMessages.isNotEmpty())) {
            renderCache.clear()
        }

        if (newMessages.isEmpty()) {
            messages.clear()
            notifyDataSetChanged()
            return
        }

        // Case 1: PERFECT - Only 1 new message added
        if (messages.size == newMessages.size - 1 &&
            messages == newMessages.dropLast(1)) {
            addMessage(newMessages.last())
            return
        }

        // Case 2: STREAMING - Same size, only last message content changed
        if (messages.size == newMessages.size &&
            messages.dropLast(1) == newMessages.dropLast(1)) {
            updateLastMessage(newMessages.last())
            return
        }

        // Fallback: Full refresh
        messages.clear()
        messages.addAll(newMessages)
        notifyDataSetChanged()
    }

    fun addMessage(message: FlexibleMessage) {
        messages.add(message)
        notifyItemInserted(messages.size - 1)
    }
    fun removeLastMessage() {
        if (messages.isNotEmpty()) {
            val lastIndex = messages.size - 1
            messages.removeAt(lastIndex)
            notifyItemRemoved(lastIndex)
        }
    }

    // 4. OPTIMIZATION: Send to channel instead of direct update
    fun updateLastMessage(newMessage: FlexibleMessage) {
        if (messages.isNotEmpty()) {
            val oldMessage = messages.last()
            renderCache.remove(oldMessage)
        }
        updateChannel.trySend(newMessage)

    }

    // --- VIEW HOLDER LOGIC ---

    /*override fun getItemViewType(position: Int): Int {
        val message = messages[position]
        return when (message.role) {
            "user" -> VIEW_TYPE_USER
            "assistant" -> {
                val content = (message.content as? JsonPrimitive)?.content ?: ""
                if (content == "working...") VIEW_TYPE_THINKING else VIEW_TYPE_ASSISTANT
            }
            else -> VIEW_TYPE_ASSISTANT
        }
    }*/
    override fun getItemViewType(position: Int): Int {
        val message = messages[position]

        // 1. ONLY hide the raw tool results (the giant data dump)
        if (message.role == "tool") return VIEW_TYPE_HIDDEN

        // 2. Do NOT hide the assistant's tool calls anymore.
        val contentText = getMessageText(message.content)

        return when (message.role) {
            "user" -> VIEW_TYPE_USER
            "assistant" -> {
                if (contentText == "working...") VIEW_TYPE_THINKING else VIEW_TYPE_ASSISTANT
            }
            else -> VIEW_TYPE_ASSISTANT
        }
    }


    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_HIDDEN -> { // <--- ADD THIS BLOCK
                val emptyView = View(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(0, 0)
                    visibility = View.GONE
                }
                HiddenViewHolder(emptyView)
            }
            VIEW_TYPE_USER -> {
                val view = inflater.inflate(R.layout.item_message_user, parent, false)
                view.findViewById<TextView>(R.id.messageTextView)
                    .setSpannableFactory(noCopyFactory)
                UserViewHolder(view, markwon)
                //UserViewHolder(view, markwon)
            }
            else -> {
                val view = inflater.inflate(R.layout.item_message_ai, parent, false)
                // AssistantViewHolder(view, markwon, onSpeakText, onSynthesizeToWavFile)
                view.findViewById<TextView>(R.id.messageTextView)
                    .setSpannableFactory(noCopyFactory)
                AssistantViewHolder(view, markwon, onSpeakText, onSynthesizeToWavFile)
            }
        }
    }

    // 5. OPTIMIZATION: Intercept Payloads for partial updates
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty()) {
            // If we are just streaming text, perform a lightweight update
            if (payloads.first() == "STREAMING" && holder is AssistantViewHolder) {
                holder.bindTextOnly(messages[position])
                return
            }
        }
        // Otherwise do the heavy lifting
        super.onBindViewHolder(holder, position, payloads)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {

        val message = messages[position]
        when (holder) {
            is UserViewHolder -> holder.bind(message)
            is AssistantViewHolder -> {
                holder.bind(message, position, isSpeaking, currentSpeakingPosition)
                joinToolSteps(holder.itemView, position)
            }
        }
    }

    /** An assistant message that calls tools: a step before the turn's final reply. */
    private fun isToolStep(message: FlexibleMessage) =
        message.role == "assistant" && !message.toolCalls.isNullOrEmpty()

    /**
     * A tool-using turn is several messages (steps, hidden tool results, the reply). Drop the
     * spacing between them so the turn reads as one block; its outer spacing stays.
     */
    private fun joinToolSteps(view: View, position: Int) {
        var prev = position - 1
        while (prev >= 0 && messages[prev].role == "tool") prev--
        val joinTop = prev >= 0 && isToolStep(messages[prev])
        val joinBottom = isToolStep(messages[position])
        val gap = view.resources.getDimensionPixelSize(R.dimen.message_vertical_padding)
        view.setPadding(
            view.paddingLeft, if (joinTop) 0 else gap,
            view.paddingRight, if (joinBottom) 0 else gap
        )
    }

    override fun getItemCount(): Int = messages.size

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        super.onViewRecycled(holder)
        holder.itemView.alpha = 1f
        if (holder is AssistantViewHolder) holder.stopPulse()
    }

    // --- VIEW HOLDERS ---

    /** A collapsible row under a reply: chevron and label, the details shown when expanded. */
    private inner class Disclosure(private val root: View, label: String) {
        private val header: View = root.findViewById(R.id.disclosureHeader)
        private val chevron: ImageView = root.findViewById(R.id.disclosureChevron)
        private val labelView: TextView = root.findViewById<TextView>(R.id.disclosureLabel).apply { text = label }
        private val body: TextView = root.findViewById(R.id.disclosureBody)

        fun hide() { root.visibility = View.GONE }

        private var details: () -> String = { "" }

        /** [details] is read when the row is expanded, so it can include what arrived later. */
        fun show(key: String, collapsedByDefault: Boolean, italic: Boolean = false, details: () -> String) {
            this.details = details
            root.visibility = View.VISIBLE
            val scale = currentFontScale / 100f
            labelView.textSize = 13f * scale
            body.textSize = 13f * scale
            body.typeface = if (italic) Typeface.create(currentTypeface, Typeface.ITALIC) else Typeface.MONOSPACE
            apply(collapsedStates.getOrDefault(key, collapsedByDefault))
            header.setOnClickListener {
                val collapsed = !collapsedStates.getOrDefault(key, collapsedByDefault)
                collapsedStates[key] = collapsed
                apply(collapsed)
            }
        }

        private fun apply(collapsed: Boolean) {
            if (!collapsed) body.text = details()
            body.visibility = if (collapsed) View.GONE else View.VISIBLE
            chevron.rotation = if (collapsed) 0f else 90f
            header.contentDescription = labelView.text.toString() + if (collapsed) ", collapsed" else ", expanded"
        }
    }

    inner class UserViewHolder(itemView: View, private val markwon: Markwon) : RecyclerView.ViewHolder(itemView) {
        private val messageTextView: TextView = itemView.findViewById(R.id.messageTextView)
        private val copyButtonuser: ImageButton = itemView.findViewById(R.id.copyButtonuser)
        private val buttonScrollView: HorizontalScrollView = itemView.findViewById(R.id.buttonScrollView)
        private val resendButton: ImageButton = itemView.findViewById(R.id.resendButton)
        val bubbleContainer: ConstraintLayout = itemView.findViewById(R.id.messageContainer)
        private val editButton: ImageButton = itemView.findViewById(R.id.editButton)
        private val imageView: ImageView = itemView.findViewById(R.id.userImageView)
        private val deleteButton: ImageButton = itemView.findViewById(R.id.deleteButton)
        private val collapseToggleButton: ImageButton = itemView.findViewById(R.id.collapseToggleButton)


        fun bind(message: FlexibleMessage) {
            ensureBubbleColors(itemView.context)
            messageTextView.setTextColor(customUserTextColor ?: resolveTextColorPrimary(itemView.context))
            messageTextView.textSize = 16f * currentFontScale / 100f
            messageTextView.typeface = currentTypeface

            val rawUserContent = getMessageText(message.content)

            val pos = bindingAdapterPosition
            collapseToggleButton.visibility = View.GONE

            if (pos >= 0 && message.role == "user") {
                val c = customUserColor
                if (c != null) bubbleContainer.background = bubbleDrawable(itemView.context, c)
                else bubbleContainer.setBackgroundResource(R.drawable.bg_user_message)
                val displayMetrics = itemView.resources.displayMetrics
                val screenWidthDp = displayMetrics.widthPixels / displayMetrics.density
                val isTablet = screenWidthDp >= 600
                val MAX_CHARS_THRESHOLD = if (isTablet) 300 else 150
                val MAX_LINES_THRESHOLD = 3

                val rawLines = rawUserContent.lines().size
                val charLength = rawUserContent.length
                val isLongMessage = rawLines > MAX_LINES_THRESHOLD || charLength > MAX_CHARS_THRESHOLD

                if (isLongMessage) {
                    val msgKey = rawUserContent.hashCode().toString() // Stable!
                    val isCollapsed = collapsedStates.getOrDefault(msgKey, true)  // User: collapsed
                    val displayContent = if (isCollapsed) {
                        if (charLength > MAX_CHARS_THRESHOLD) {
                            // Char-truncate (paragraphs) + word-break
                            val cutOffIndex =
                                rawUserContent.take(MAX_CHARS_THRESHOLD).lastIndexOf(' ')
                            val safeIndex = if (cutOffIndex > 0) cutOffIndex else MAX_CHARS_THRESHOLD
                            rawUserContent.take(safeIndex) + "...(continued)"
                        } else {
                            // Line-truncate (lists/code)
                            rawUserContent.lines().take(MAX_LINES_THRESHOLD).joinToString("\n") + "\n\n**...(continued)**"
                        }
                    } else {
                        rawUserContent
                    }

                    // YOUR original try-catch (Prism4j-safe!)
                    setRenderedMarkdown(messageTextView, displayContent)


                    collapseToggleButton.visibility = View.VISIBLE
                    collapseToggleButton.setImageResource(
                        if (isCollapsed) R.drawable.ic_expand_more else R.drawable.ic_expand_less2
                    )
                    collapseToggleButton.setOnClickListener {
                        collapsedStates[msgKey] = !isCollapsed
                        this@ChatAdapter.notifyItemChanged(bindingAdapterPosition)
                        onCollapse()
                    }
                } else {
                    // Short: full Markwon
                    setRenderedMarkdown(messageTextView, rawUserContent)

                }
            } else {
                // Non-user: full
                setRenderedMarkdown(messageTextView, rawUserContent)

            }

            // Preview: prefer Coil with the cheap content:// URI when available,
            // otherwise decode from base64 in content.
            val imageUriStr = message.imageUri
            if (!imageUriStr.isNullOrEmpty()) {
                try {
                    val userImageUri = imageUriStr.toUri()
                    val request = ImageRequest.Builder(itemView.context)
                        .data(userImageUri)
                        .target(imageView)
                        .build()
                    ImageLoader(itemView.context).enqueue(request)
                    imageView.visibility = View.VISIBLE
                } catch (e: Exception) {
                    showImageFromBase64(message)
                }
            } else {
                showImageFromBase64(message)
            }

            // Tap-to-open: ALWAYS via FileProvider (uniform, works for
            // fresh sends AND restored chats, avoids other apps'
            // content:// handling bugs)
            imageView.setOnClickListener { openImageInExternalViewer(message) }


            copyButtonuser.setOnClickListener { //rawUserContent
                val clipboard = itemView.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = ClipData.newPlainText("Copied Text", rawUserContent)
                clipboard.setPrimaryClip(clip)
            }
            copyButtonuser.setOnLongClickListener {
                val clipboard = itemView.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = ClipData.newPlainText("Copied Markdown", rawUserContent)
                clipboard.setPrimaryClip(clip)
                itemView.context.toastCopied("Raw Markdown copied to clipboard")
                true
            }



            editButton.setOnClickListener {
                if (rawUserContent.isNotBlank()) {
                    onEditMessage(bindingAdapterPosition, rawUserContent)
                }
            }
            resendButton.setOnClickListener {
                onRedoMessage(bindingAdapterPosition, message.content)
            }
            deleteButton.setOnClickListener {
                onDeleteMessage(bindingAdapterPosition)
            }
        }

        private fun openImageInExternalViewer(message: FlexibleMessage) {
            try {
                val dataUrl = getImageDataUrl(message.content) ?: return
                val mime = dataUrl.substringAfter("data:")
                    .substringBefore(";")
                    .ifBlank { "image/png" }
                val base64 = dataUrl.substringAfter(",")
                val bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT)

                val ext = when (mime) {
                    "image/jpeg" -> "jpg"
                    "image/webp" -> "webp"
                    else -> "png"
                }
                val file = File(itemView.context.cacheDir, "view_${System.currentTimeMillis()}.$ext")
                file.writeBytes(bytes)

                val fileUri = FileProvider.getUriForFile(
                    itemView.context,
                    "${itemView.context.packageName}.fileprovider",
                    file
                )

                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(fileUri, mime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                itemView.context.startActivity(intent)
            } catch (e: Exception) {
                Toast.makeText(itemView.context, "Could not open image", Toast.LENGTH_SHORT).show()
            }
        }



        private fun showImageFromBase64(message: FlexibleMessage) {
            val base64 = getImageBase64(message.content)
            if (base64 != null) {
                try {
                    val bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    imageView.setImageBitmap(bitmap)
                    imageView.visibility = View.VISIBLE
                } catch (e: Exception) {
                    imageView.visibility = View.GONE
                }
            } else {
                imageView.visibility = View.GONE
            }
        }

    }


    inner class AssistantViewHolder(
        itemView: View,
        private val markwon: Markwon,
        private val onSpeakText: (String, Int) -> Unit,
        private val onSynthesizeToWavFile: (String, Int) -> Unit
    ) : RecyclerView.ViewHolder(itemView) {
        private val buttonScrollView: HorizontalScrollView = itemView.findViewById(R.id.buttonScrollView)
        private val reasoningBlock = Disclosure(itemView.findViewById(R.id.reasoningBlock), "Thinking")
        private val toolBlock = Disclosure(itemView.findViewById(R.id.toolBlock), "Tool Used")

        private val messageTextView: TextView = itemView.findViewById(R.id.messageTextView)
        private val copyButton: ImageButton = itemView.findViewById(R.id.copyButton)
        val ttsButton: ImageButton = itemView.findViewById(R.id.ttsButton)
        private val generatedImageView: ImageView = itemView.findViewById(R.id.generatedImageView)
        val messageContainer: ConstraintLayout = itemView.findViewById(R.id.messageContainer)
        private var pulseAnimator: ObjectAnimator? = null
        private val collapseToggleButton: ImageButton = itemView.findViewById(R.id.collapseToggleButton)
        private val saveFileButton: ImageButton = itemView.findViewById(R.id.saveFileButton)
        private val CHAR_THRESHOLD = 350
        // 6. OPTIMIZATION: Lightweight bind for streaming
        fun bindTextOnly(message: FlexibleMessage) {
            /*un rleaiable text only
               val text = if (message.role == "assistant" && message.toolCalls != null && getMessageText(message.content).isBlank()) {
                   "Tool Call: ${message.toolCalls.map { it.function.name }.distinct().joinToString()}"
               } else {
                   getMessageText(message.content)
               }

               val reasoningText = message.reasoning?.let { "\n\n$it" } ?: ""
               val rawText = reasoningText + text
               val fullText = ensureTableSpacing(rawText)

               try {
                   markwon.setMarkdown(messageTextView, fullText)
               } catch (e: RuntimeException) {
                   if (e.message?.contains("Prism4j") == true || e.message?.contains("entry nodes") == true) {
                       messageTextView.text = fullText
                   }
               }
                */
            /*val text = getMessageText(message.content)
            val reasoning = message.reasoning
            // Logic: Only add newlines if we actually have reasoning text
            val displayText = if (!reasoning.isNullOrBlank()) {
                "$reasoning\n\n$text"
            } else {
                text
            }
            messageTextView.text = displayText*/
            messageTextView.text = getMessageText(message.content)
            bindReasoning(message)

        }

        fun bind(message: FlexibleMessage, position: Int, isSpeaking: Boolean, currentPosition: Int) {
            ensureBubbleColors(itemView.context)
            messageTextView.setTextColor(customAiTextColor ?: resolveTextColorPrimary(itemView.context))
            bindReasoning(message)
            bindToolUse(message)
            messageTextView.textSize = 16f * currentFontScale / 100f
            messageTextView.typeface = currentTypeface

            // 1. DISPLAY TEXT (Optimized: Uses Cache)
            val finalContent = getPreRenderedContent(message, messageTextView)
            markwon.setParsedMarkdown(messageTextView, finalContent)

            // 2. LOGIC TEXT (Fast extraction)
            val text = getMessageText(message.content)
            // A tool-call step with no text is only its Tool Used row.
            val textVisibility = if (text.isBlank() && !message.toolCalls.isNullOrEmpty()) View.GONE else View.VISIBLE
            messageContainer.visibility = textVisibility
            buttonScrollView.visibility = textVisibility

            // --- NEW COLLAPSE LOGIC (INSTANT, NO POST DELAY) ---
            // We use the raw text length to decide if it's collapsible.
            // This is O(1) speed (instant), vs waiting for layout.
            if (text.length > CHAR_THRESHOLD) {
                // Use a stable key for the map (message content hash is good enough here)
                val msgKey = text.hashCode().toString()

                // Default to FALSE (Expanded) for AI, or TRUE (Collapsed) if you prefer.
                // Your previous code suggested AI starts expanded (false).
                val isCollapsed = collapsedStates.getOrDefault(msgKey, false)

                // Apply state immediately
                applyCollapseState(isCollapsed)

                collapseToggleButton.visibility = View.VISIBLE
                collapseToggleButton.setImageResource(
                    if (isCollapsed) R.drawable.ic_expand_more else R.drawable.ic_expand_less2
                )

                collapseToggleButton.setOnClickListener {
                    val newState = !collapsedStates.getOrDefault(msgKey, false)
                    collapsedStates[msgKey] = newState

                    // Apply change immediately to the view
                    applyCollapseState(newState)
                    collapseToggleButton.setImageResource(
                        if (newState) R.drawable.ic_expand_more else R.drawable.ic_expand_less2
                    )
                    onCollapse()
                    // Note: We do NOT call notifyItemChanged here.
                    // Changing maxLines directly is smoother and doesn't re-trigger Markdown parsing.
                }
            } else {
                // Short message: Always expanded, hide button
                messageTextView.maxLines = Int.MAX_VALUE
                messageTextView.ellipsize = null
                collapseToggleButton.visibility = View.GONE
                collapseToggleButton.setOnClickListener(null)
            }
            // ---------------------------------------------------

            val cleanReasoning = getCleanReasoning(message)
            val reasoningText = cleanReasoning.takeIf { it.isNotBlank() }
                ?.let { "```\n$it\n```\n\n---\n\n" }
                ?: ""
            val fullRawMarkdown = reasoningText + text



            // 3. UI STATE LOGIC
            ttsButton.visibility = if (ttsAvailable) View.VISIBLE else View.GONE

            val isThinking = text == "working..."
            // The placeholder text doubles as a marker elsewhere; only its display is capitalised.
            if (isThinking) messageTextView.text = "Working…"

            // 4. ANIMATIONS
            pulseAnimator?.cancel()
            pulseAnimator = null
            if (isThinking) {
                // 1. Alpha pulse: fades the WHOLE container (bubble + text) in and out.
                //    This always runs — it's the primary "thinking" signal.
                val alphaAnimator = ObjectAnimator.ofFloat(messageContainer, "alpha", 0.2f, 1f).apply {
                    duration = 4000
                    repeatCount = ObjectAnimator.INFINITE
                    repeatMode = ObjectAnimator.REVERSE
                }
                alphaAnimator.start()
                pulseAnimator = alphaAnimator

            }
            else {
                messageContainer.alpha = 1f
            }

            // 5. IMAGE LOADING
            val generatedUriStr = message.imageUri
            if (!generatedUriStr.isNullOrEmpty()) {
                try {
                    val generatedUri = generatedUriStr.toUri()
                    val request = ImageRequest.Builder(itemView.context)
                        .data(generatedUri)
                        .target(generatedImageView)
                        .build()
                    ImageLoader(itemView.context).enqueue(request)
                    generatedImageView.visibility = View.VISIBLE

                    generatedImageView.setOnClickListener {
                        try {
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(generatedUri, "image/*")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            itemView.context.startActivity(intent)
                        } catch (e: Exception) {
                            Toast.makeText(itemView.context, "Could not open image", Toast.LENGTH_SHORT).show()
                        }
                    }
                } catch (e: Exception) {
                    generatedImageView.visibility = View.GONE
                }
            } else {
                generatedImageView.visibility = View.GONE
            }


            // 6. BUTTON LISTENERS (Lazy Calculation)
            copyButton.setOnClickListener {
                val clipboard = itemView.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = ClipData.newPlainText("Copied Text", text)
                clipboard.setPrimaryClip(clip)
            }
            copyButton.setOnLongClickListener {
                // val fullRawMarkdown = ensureTableSpacing(reasoningText + text)


                val clipboard = itemView.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = ClipData.newPlainText("Copied Markdown", fullRawMarkdown)
                clipboard.setPrimaryClip(clip)
                itemView.context.toastCopied("Raw Markdown copied to clipboard")
                true
            }

            val iconRes = if (isSpeaking && position == currentPosition) {
                R.drawable.ic_stop_circle
            } else {
                R.drawable.ic_volume_up
            }
            ttsButton.setImageResource(iconRes)

            ttsButton.setOnClickListener {
                val textToSpeak = text

                if (textToSpeak.isNotEmpty()) {
                    ForegroundService.stopTtsSpeaking()
                    onSpeakText(textToSpeak, position)
                } else {
                    Toast.makeText(itemView.context, "No text to speak", Toast.LENGTH_SHORT).show()
                }
            }

            ttsButton.setOnLongClickListener {
                val textToSpeak = text

                if (textToSpeak.isNotEmpty()) {
                    ForegroundService.stopTtsSpeaking()
                    onSynthesizeToWavFile(textToSpeak, position)
                } else {
                    Toast.makeText(itemView.context, "No text to save", Toast.LENGTH_SHORT).show()
                }
                true
            }

            saveFileButton.setOnClickListener {
                //  onSaveAsFile.invoke(messageTextView.text.toString())
                onSaveAsFile.invoke(text)
            }
        }

        internal fun stopPulse() {
            pulseAnimator?.cancel()
            pulseAnimator = null
            messageContainer.alpha = 1f
            messageContainer.clearAnimation()
        }

        private fun applyCollapseState(isCollapsed: Boolean) {
            messageTextView.maxLines = if (isCollapsed) 4 else Int.MAX_VALUE
            messageTextView.ellipsize = if (isCollapsed) android.text.TextUtils.TruncateAt.END else null
        }
        private fun bindReasoning(message: FlexibleMessage) {
            val reasoning = getCleanReasoning(message)
            val prefs = SharedPreferencesHelper(itemView.context)
            val suppress = prefs.getAdvancedReasoningEnabled() && prefs.getReasoningExclude()
            if (reasoning.isBlank() || suppress) {
                reasoningBlock.hide()
                return
            }
            val collapsedByDefault = prefs.getCollapseThinking()
            if (thinkingCollapsedByDefault != collapsedByDefault) {
                // A changed setting applies to every block, including ones toggled by hand.
                thinkingCollapsedByDefault = collapsedByDefault
                collapsedStates.keys.removeAll { it.startsWith("reasoning_") }
            }
            reasoningBlock.show("reasoning_${reasoning.hashCode()}", collapsedByDefault, italic = true) { reasoning }
        }

        private fun bindToolUse(message: FlexibleMessage) {
            val calls = message.toolCalls
            if (calls.isNullOrEmpty()) {
                toolBlock.hide()
                return
            }
            toolBlock.show("tool_${calls.joinToString { it.id + it.function.name }.hashCode()}", collapsedByDefault = true) {
                toolDetails(calls)
            }
        }

        private fun toolDetails(calls: List<ToolCall>): String =
            calls.joinToString("\n\n") { call ->
                val result = messages.firstOrNull { it.role == "tool" && it.toolCallId == call.id && call.id.isNotEmpty() }
                    ?.let { prettyJson(getMessageText(it.content).trim()) }
                buildString {
                    append(call.function.name)
                    val args = call.function.arguments.trim()
                    if (args.isNotEmpty() && args != "{}") append("\nArguments:\n").append(prettyJson(args))
                    if (result != null) append("\nResult:\n").append(result.take(TOOL_RESULT_PREVIEW).let {
                        if (result.length > TOOL_RESULT_PREVIEW) "$it…" else it
                    })
                }
            }

        /** [text] indented if it is JSON, otherwise unchanged. */
        private fun prettyJson(text: String): String = runCatching {
            prettyJsonFormat.encodeToString(JsonElement.serializer(), Json.parseToJsonElement(text))
        }.getOrDefault(text)

        private fun getCleanReasoning(message: FlexibleMessage): String {
            var r = message.reasoning ?: return ""
            r = r.trim()
            if (r.startsWith("```")) {           // legacy format only
                r = r.removePrefix("```").trim()
                val fence = r.lastIndexOf("```")
                if (fence != -1) r = r.substring(0, fence)
            }
            // raw format (new): untouched, internal backticks preserved
            return r.replace(Regex("\\n*-{3,}\\s*$"), "").trim()
        }





    }
    private fun ensureBubbleColors(context: Context) {
        if (bubbleColorsLoaded) return
        bubbleColorsLoaded = true
        val prefs = SharedPreferencesHelper(context)
        customUserColor = prefs.getUserBubbleColor(context)
        customAiTextColor = prefs.getAiTextColor(context)
        customUserTextColor = prefs.getUserTextColor(context)
    }

    /** Call from ChatFragment.onResume() so returning from settings updates without recreate. */
    fun refreshBubbleColors() {
        bubbleColorsLoaded = false
        notifyDataSetChanged()
    }

    private fun bubbleDrawable(context: Context, color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(color)
        cornerRadius = 16f * context.resources.displayMetrics.density
    }
    private fun resolveTextColorPrimary(context: Context): Int {
        val tv = android.util.TypedValue()
        context.theme.resolveAttribute(android.R.attr.textColorPrimary, tv, true)
        return when {
            // Attr resolved to a plain color — use it directly
            tv.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT &&
                    tv.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT -> tv.data

            // Attr resolved to a ColorStateList resource — get its default color
            tv.resourceId != 0 -> ContextCompat.getColor(context, tv.resourceId)

            // Shouldn't happen, but don't crash on it
            else -> Color.BLACK
        }
    }


    inner class HiddenViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView)

}