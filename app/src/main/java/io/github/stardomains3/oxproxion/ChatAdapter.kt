package io.github.stardomains3.oxproxion

import android.animation.ObjectAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.LineHeightSpan
import android.util.Base64
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.recyclerview.widget.RecyclerView
import coil.imageLoader
import coil.request.ImageRequest
import io.noties.markwon.Markwon
import io.noties.markwon.ext.tables.TableRowSpan
import io.noties.markwon.utils.NoCopySpannableFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    private val scope: CoroutineScope, // REQUIRED: Pass viewLifecycleOwner.lifecycleScope here
    private val markwon: Markwon,
    private val onSpeakText: (String, Int) -> Unit,
    private val onSynthesizeToWavFile: (String, Int) -> Unit,
    private val ttsAvailable: () -> Boolean,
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
    private data class CachedRender(
        val textSizePx: Float,
        val textColor: Int,
        val maxWidthPx: Int,
        val content: Spanned
    )

    private val renderCache = HashMap<FlexibleMessage, CachedRender>()

    // User bubbles are rebound whenever the list is redrawn; without these, each rebind
    // parsed the markdown again and decoded an attached image on the main thread.
    private val userTextCache = LruCache<String, CachedRender>(64)
    private val inlineImageCache = LruCache<FlexibleMessage, Bitmap>(6)

    private val noCopyFactory = NoCopySpannableFactory.getInstance()
    var isSpeaking = false
    var currentSpeakingPosition = -1
    private var currentTypeface: Typeface = Typeface.DEFAULT
    private val messages = mutableListOf<FlexibleMessage>()
    private var currentFontScale: Int = 100

    // 2. OPTIMIZATION: Conflated Channel for throttling
    // Signals that the streaming item has new text to draw; the text itself is already in
    // [messages], so a late signal can never write into whatever item is last by then.
    private val updateChannel = Channel<Unit>(Channel.CONFLATED)

    /** The item being updated with the lightweight streaming bind, or -1. It still needs a full bind. */
    private var streamingIndex = -1

    /**
     * The reply whose action row is withheld until it is complete: the buttons act on the
     * finished text, and adding them last lets the list make one deliberate move to show them.
     */
    private var pendingActionsIndex = -1



    init {
        // 3. OPTIMIZATION: Consumer loop
        scope.launch(Dispatchers.Main) {
            for (signal in updateChannel) {
                // The payload asks for the lightweight text-only bind.
                if (streamingIndex >= 0 && streamingIndex == messages.lastIndex) {
                    notifyItemChanged(streamingIndex, "STREAMING")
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
    /**
     * Markwon's table rows do not know their height until they are first drawn: they are laid
     * out as one line each, drawn, and then ask the TextView for a second layout at their real
     * height. In a list that means every message with a table grows a frame after it appears,
     * after any scroll to it has been computed. Drawing the rows once into a canvas of the
     * TextView's width gives them their height before the first layout instead.
     */
    private fun sizeTableRows(content: Spanned, textView: TextView) {
        val rows = content.getSpans(0, content.length, TableRowSpan::class.java)
        if (rows.isEmpty()) return
        val width = LatexPreprocessor.styleFor(textView).maxWidthPx
        val canvas = Canvas(createBitmap(width, 1, Bitmap.Config.ALPHA_8))
        // A copy: a row changes the paint it draws with, as it may with the scratch paint
        // the text layout normally hands it.
        val paint = TextPaint(textView.paint).apply { color = textView.currentTextColor }
        for (row in rows) {
            row.draw(canvas, content, content.getSpanStart(row), content.getSpanEnd(row), 0f, 0, 0, 0, paint)
        }
    }

    /**
     * A table row is one line of text, and every row but the last is followed by a line
     * break. The break is ordinary text, so its descent is added to the row's line. A table
     * that ends the message has no break after its last row, which is then shorter than the
     * others by that descent. This gives the last row the same extra.
     */
    private fun evenOutLastTableRow(content: Spanned, textView: TextView) {
        if (content !is Spannable) return
        val lastRow = content.getSpans(0, content.length, TableRowSpan::class.java)
            .maxByOrNull { content.getSpanEnd(it) } ?: return
        val end = content.getSpanEnd(lastRow)
        if (end != content.length) return
        val descent = textView.paint.fontMetricsInt.descent
        val addDescent = LineHeightSpan { _, _, _, _, _, fm ->
            fm.descent += descent
            fm.bottom += descent
        }
        content.setSpan(addDescent, content.getSpanStart(lastRow), end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun renderMarkdown(
        rawText: String,
        textView: TextView
    ): Spanned {
        return try {
            LatexPreprocessor.render(markwon, rawText, textView).also {
                sizeTableRows(it, textView)
                evenOutLastTableRow(it, textView)
            }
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
        val style = LatexPreprocessor.styleFor(textView)
        val cached = userTextCache.get(rawText)?.takeIf {
            it.textSizePx == style.textSizePx &&
                    it.textColor == style.textColor &&
                    it.maxWidthPx == style.maxWidthPx
        }
        val content = cached?.content ?: renderMarkdown(rawText, textView).also {
            userTextCache.put(rawText, CachedRender(style.textSizePx, style.textColor, style.maxWidthPx, it))
        }
        markwon.setParsedMarkdown(textView, content)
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



    fun clearCache() {
        renderCache.clear()
        userTextCache.evictAll()
        inlineImageCache.evictAll()
        collapsedStates.clear()
    }
    fun getLatestPlainText(): String? {
        return messages.lastOrNull()?.let { getMessageText(it.content) }
    }



    // --- PUBLIC METHODS ---

    fun updateTtsState(speaking: Boolean, position: Int) {
        isSpeaking = speaking
        currentSpeakingPosition = position
    }

    fun updateFont(newTypeface: Typeface?) {
        currentTypeface = newTypeface ?: Typeface.DEFAULT
        notifyDataSetChanged()
    }

    /**
     * Gives the reply its final render once it has stopped streaming. [afterRebind] runs when
     * that render has been requested; it usually changes the item's height.
     */
    fun finalizeStreaming(afterRebind: () -> Unit = {}) {
        scope.launch(Dispatchers.Main) {
            delay(100.milliseconds)

            if (messages.isNotEmpty()) {
                // The full bind performs and caches the final Markdown/LaTeX render.
                streamingIndex = -1
                notifyItemChanged(messages.lastIndex)
                afterRebind()
            } else {
                pendingActionsIndex = -1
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
        streamingIndex = -1
        pendingActionsIndex = -1
        messages.clear()
        messages.addAll(newMessages)
        notifyDataSetChanged()
    }

    fun addMessage(message: FlexibleMessage) {
        finishStreamingItem()
        messages.add(message)
        notifyItemInserted(messages.size - 1)
    }

    /**
     * The streamed item is about to stop being the last one (a tool step followed by its
     * results, say). It has only had text-only binds, so its tool row, buttons and rendered
     * markdown are stale; bind it fully now, because nothing will later.
     */
    private fun finishStreamingItem() {
        val index = streamingIndex
        streamingIndex = -1
        pendingActionsIndex = -1
        if (index in messages.indices) notifyItemChanged(index)
    }

    /**
     * Shows the finished reply's action row, fading it in. Call once its final render has
     * been laid out. Returns the reply's view when it is on screen, so the caller can bring
     * the new row into view.
     */
    fun revealActions(recyclerView: RecyclerView): View? {
        val index = pendingActionsIndex
        pendingActionsIndex = -1
        val holder = recyclerView.findViewHolderForAdapterPosition(index) as? AssistantViewHolder
        if (holder == null) {
            // Not on screen: the next bind shows the row.
            if (index in messages.indices) notifyItemChanged(index)
            return null
        }
        holder.fadeInActions()
        return holder.itemView
    }

    // 4. OPTIMIZATION: Send to channel instead of direct update
    fun updateLastMessage(newMessage: FlexibleMessage) {
        if (messages.isEmpty()) return
        renderCache.remove(messages.last())
        messages[messages.lastIndex] = newMessage
        streamingIndex = messages.lastIndex
        pendingActionsIndex = messages.lastIndex
        updateChannel.trySend(Unit)

    }

    // --- VIEW HOLDER LOGIC ---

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
            VIEW_TYPE_HIDDEN -> {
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
            }
            else -> {
                val view = inflater.inflate(R.layout.item_message_ai, parent, false)
                // Gives the text its real width before the first bind, which sizes tables and
                // formulas to it (see LatexPreprocessor.styleFor).
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(parent.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                )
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
            messageTextView.setTextColor(customUserTextColor ?: itemView.context.resolveTextColorPrimary())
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
                    itemView.context.imageLoader.enqueue(request)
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
                itemView.context.copyToClipboard("Copied Text", rawUserContent)
            }
            copyButtonuser.setOnLongClickListener {
                itemView.context.copyToClipboard("Copied Markdown", rawUserContent)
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
                val bytes = Base64.decode(base64, Base64.DEFAULT)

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
            inlineImageCache.get(message)?.let { cached ->
                imageView.setImageBitmap(cached)
                imageView.visibility = View.VISIBLE
                return
            }
            val base64 = getImageBase64(message.content)
            if (base64 != null) {
                try {
                    val bytes = Base64.decode(base64, Base64.DEFAULT)
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bitmap != null) inlineImageCache.put(message, bitmap)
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
        fun fadeInActions() {
            if (messageContainer.visibility != View.VISIBLE) return   // a tool step has no row
            buttonScrollView.alpha = 0f
            buttonScrollView.visibility = View.VISIBLE
            buttonScrollView.animate().alpha(1f).setDuration(200).start()
        }

        // 6. OPTIMIZATION: Lightweight bind for streaming
        fun bindTextOnly(message: FlexibleMessage) {
            messageTextView.text = getMessageText(message.content)
            bindReasoning(message)

        }

        fun bind(message: FlexibleMessage, position: Int, isSpeaking: Boolean, currentPosition: Int) {
            ensureBubbleColors(itemView.context)
            messageTextView.setTextColor(customAiTextColor ?: itemView.context.resolveTextColorPrimary())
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
            buttonScrollView.animate().cancel()
            buttonScrollView.alpha = 1f
            // No actions on the "working..." placeholder or on a reply that is still arriving.
            buttonScrollView.visibility =
                if (position == pendingActionsIndex || text == "working...") View.GONE else textVisibility

            // COLLAPSE LOGIC (INSTANT, NO POST DELAY)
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
            ttsButton.visibility = if (ttsAvailable()) View.VISIBLE else View.GONE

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
                    itemView.context.imageLoader.enqueue(request)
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
                itemView.context.copyToClipboard("Copied Text", text)
            }
            copyButton.setOnLongClickListener {


                itemView.context.copyToClipboard("Copied Markdown", fullRawMarkdown)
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
            messageTextView.ellipsize = if (isCollapsed) TextUtils.TruncateAt.END else null
        }
        private fun bindReasoning(message: FlexibleMessage) {
            val reasoning = getCleanReasoning(message)
            val prefs = SharedPreferencesHelper(itemView.context)
            val suppress = prefs.getAdvancedReasoningEnabled() && prefs.getReasoningExclude()
            if (reasoning.isBlank() || suppress) {
                reasoningBlock.hide()
                return
            }
            reasoningBlock.show("reasoning_${reasoning.hashCode()}", collapsedByDefault = true, italic = true) { reasoning }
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

    /**
     * Redraws with the current settings; called every time the chat is shown again. Cheap
     * because rendered text and decoded images are cached.
     */
    fun refreshBubbleColors() {
        bubbleColorsLoaded = false
        notifyDataSetChanged()
    }

    private fun bubbleDrawable(context: Context, color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(color)
        cornerRadius = 16f * context.resources.displayMetrics.density
    }


    inner class HiddenViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView)

}