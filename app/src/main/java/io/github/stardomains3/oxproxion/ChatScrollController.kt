package io.github.stardomains3.oxproxion

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.serialization.json.JsonPrimitive

/**
 * Where the chat list is scrolled to: at its end when a chat opens, following a reply while it
 * streams, held at the start of a reply that outgrows the screen, and wherever the user
 * takes it with the scroll buttons. Lives as long as the list's view; call [release] when
 * that view is destroyed.
 *
 * @param onReplyFollowed runs each time the list has been moved to keep up with a streaming
 *   reply, once the reply's new text is laid out.
 */
class ChatScrollController(
    private val recyclerView: RecyclerView,
    private val layoutManager: LinearLayoutManager,
    private val adapter: ChatAdapter,
    private val scrollToTopButton: View,
    private val scrollToBottomButton: View,
    private val progressBar: View,
    private val viewModel: ChatViewModel,
    private val prefs: SharedPreferencesHelper,
    private val onReplyFollowed: () -> Unit,
) {
    /** True until the chat this screen was opened for has been shown at its end. */
    var isOpeningChat = true
        private set

    private var lastContentLength = 0

    /** The list no longer follows the streaming reply: the user took over, or the reply outgrew the screen. */
    private var hasScrolled = false

    // Cached so that scrolling reads neither preferences nor the view model.
    private var scrollersEnabled = false
    private var scrollProgressEnabled = false

    private var released = false

    private val scrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if ((newState == RecyclerView.SCROLL_STATE_DRAGGING && !hasScrolled) &&
                viewModel.isAwaitingResponse.value == true
            ) {
                hasScrolled = true
                viewModel.setUserScrolledDuringStream(true)
            }
        }

        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            super.onScrolled(recyclerView, dx, dy)
            onScrollPositionChanged()
        }
    }

    init {
        progressBar.pivotX = 0f
        recyclerView.addOnScrollListener(scrollListener)
        listenForTouchDuringReply()
        setupScrollButtons()
    }

    /** Detaches from the list; nothing posted earlier acts after this. */
    fun release() {
        released = true
        recyclerView.removeOnScrollListener(scrollListener)
    }

    // The listener only notes that a touch began; it never consumes one, so clicks and
    // accessibility actions on the list work as without it.
    @SuppressLint("ClickableViewAccessibility")
    private fun listenForTouchDuringReply() {
        recyclerView.setOnTouchListener { _, event ->
            // ACTION_DOWN catches a tap as well as the start of a scroll.
            if (viewModel.isAwaitingResponse.value == true &&
                (event.actionMasked == MotionEvent.ACTION_DOWN && !hasScrolled)
            ) {
                hasScrolled = true
                viewModel.setUserScrolledDuringStream(true)
            }
            false
        }
    }

    private fun setupScrollButtons() {
        scrollToTopButton.setOnClickListener {
            recyclerView.post {
                recyclerView.scrollToPosition(0)
                updateScrollButtonsVisibility()
            }
        }
        scrollToBottomButton.setOnClickListener {
            recyclerView.post {
                val lastIndex = adapter.itemCount - 1
                if (lastIndex >= 0) {
                    layoutManager.scrollToPositionWithOffset(lastIndex, -1000000)  // Bottom-align
                }
                updateScrollButtonsVisibility()
            }
        }
        scrollToTopButton.setOnLongClickListener {
            scrollToPreviousScreen()
            true
        }
        scrollToBottomButton.setOnLongClickListener {
            scrollToNextScreen()
            true
        }
    }

    /** A chat opens at its latest message, like any messenger. */
    fun scrollToEndOnOpen() {
        if (!isOpeningChat || adapter.itemCount == 0) return
        isOpeningChat = false
        positionChatAtEnd()
    }

    /**
     * Sets where the list will be laid out, without scrolling: called before the first
     * layout of new messages, the chat simply appears at its end.
     */
    private fun positionChatAtEnd() {
        val last = adapter.itemCount - 1
        // A large negative offset puts the END of the last item at the bottom edge.
        if (last >= 0) layoutManager.scrollToPositionWithOffset(last, -1_000_000)
    }

    /**
     * The adapter has just been given [messages]. Opens the chat at its end, or keeps up
     * with the reply that is streaming into the last message.
     */
    fun onMessagesChanged(messages: List<FlexibleMessage>) {
        if (messages.isNotEmpty()) {
            val lastMessage = messages.last()
            if (isOpeningChat && viewModel.isAwaitingResponse.value != true) {
                // Opening a chat is not a new reply: do not run the "show the start of the
                // new reply" scrolling below; go to the end instead.
                lastContentLength =
                    (lastMessage.content as? JsonPrimitive)?.content?.length ?: 0
                positionChatAtEnd()   // before these items are first laid out
                if (viewModel.isChatLoading.value != true) scrollToEndOnOpen()
            }
            if (lastMessage.role == "assistant" && lastMessage.content is JsonPrimitive) {
                followReply(lastMessage.content.content)
            }
        }
        updateScrollButtonsVisibility()
    }

    private fun followReply(contentStr: String) {
        val currentLen = contentStr.length
        if (contentStr == "working...") {
            lastContentLength = 0
            recyclerView.post {
                recyclerView.post {
                    val lastPos = adapter.itemCount - 1
                    val lastVh =
                        recyclerView.findViewHolderForAdapterPosition(lastPos)
                    if (lastVh != null) {
                        // Exact: Bottom-align (RV height - item height)
                        val offset = -(recyclerView.height - lastVh.itemView.height)
                        layoutManager.scrollToPositionWithOffset(lastPos, offset)
                    } else {
                        // Fallback: smooth scroll
                        layoutManager.scrollToPositionWithOffset(lastPos, -1000000)
                    }
                }
            }
        } else if (currentLen > lastContentLength && !hasScrolled) {
            lastContentLength = currentLen
            recyclerView.post {
                recyclerView.post {
                    recyclerView.post {  // Triple post handles layout/draw timing
                        onReplyFollowed()
                        val lastPos = adapter.itemCount - 1
                        val lastVh =
                            recyclerView.findViewHolderForAdapterPosition(lastPos)

                        if (lastVh != null) {
                            val bubbleTop = lastVh.itemView.top

                            // Fix the jitter: use more conservative threshold
                            // Only stop when we're really getting close to going off-screen
                            if (bubbleTop >= -8) {
                                // Still OK → keep auto-scrolling with fixed offset
                                layoutManager.scrollToPositionWithOffset(lastPos, FOLLOW_OFFSET)
                            } else {
                                // Too high! Stop here and lock position
                                hasScrolled = true
                                viewModel.setUserScrolledDuringStream(true)
                                layoutManager.scrollToPositionWithOffset(lastPos, FOLLOW_OFFSET)
                            }

                        } else {
                            // Fallback until view is ready
                            recyclerView.smoothScrollToPosition(lastPos)
                        }
                    }
                }
            }
        } else {
            lastContentLength = currentLen
        }
    }

    /** A request has started or ended. */
    fun onAwaitingResponseChanged(isAwaiting: Boolean) {
        if (isAwaiting) {
            isOpeningChat = false    // from here on the reply-following scroll takes over
            // No item animations while a reply arrives. Streaming rebinds the reply every 50 ms,
            // and each rebind during the follow-scroll starts a move animation from the item's
            // current offset, so the offsets pile up and the reply is drawn hundreds of pixels
            // below the message it answers until the stream ends.
            // They come back once the finished reply has been drawn (see finishReply).
            recyclerView.itemAnimator = null
        }
    }

    /**
     * The reply has had its final render requested. Its action row is revealed after that
     * request and, if the list was following the reply, one short animated scroll brings the
     * row into view after the layout that includes it. Done in this order so the list moves
     * once, by a known amount.
     */
    fun finishReply(following: Boolean) {
        recyclerView.post {
            if (released) return@post
            val replyView = adapter.revealActions(recyclerView)
            recyclerView.post inner@{
                if (released) return@inner
                if (following && replyView != null && replyView.parent === recyclerView) {
                    val end = recyclerView.height - recyclerView.paddingBottom
                    val overflow = layoutManager.getDecoratedBottom(replyView) - end
                    // A reply longer than the list stays where the follow pinned it, at its
                    // start: move only as far as its top can go without leaving that place.
                    val pinnedTop = recyclerView.paddingTop + FOLLOW_OFFSET
                    val room = layoutManager.getDecoratedTop(replyView) - pinnedTop
                    val distance = minOf(overflow, room)
                    if (distance > 0) recyclerView.smoothScrollBy(0, distance)
                }
                if (recyclerView.itemAnimator == null) {
                    recyclerView.itemAnimator = DefaultItemAnimator()
                }
            }
        }
    }

    /** The next reply is followed again, whatever happened during the last one. */
    fun resetFollowLock() {
        hasScrolled = false
    }

    /** The request has ended without the user having scrolled away: show the latest message. */
    fun onScrollToBottomRequested() {
        recyclerView.post {
            val position = adapter.itemCount - 1
            if (position >= 0) {
                hasScrolled = false
                layoutManager.scrollToPositionWithOffset(position, FOLLOW_OFFSET)
                updateScrollButtonsVisibility()
            }
        }
    }

    /** Runs [updateScrollProgress] once the list has been laid out. */
    fun updateScrollProgressAfterLayout() {
        recyclerView.post { updateScrollProgress() }
    }

    /** Puts the start of the last message at the top of the list. */
    fun showLastMessage() {
        val lastPos = adapter.itemCount - 1
        if (lastPos >= 0) {
            layoutManager.scrollToPositionWithOffset(lastPos, FOLLOW_OFFSET)
        }
    }

    /** Brings the last message into view once the list has been laid out again. */
    fun revealLastMessage() {
        recyclerView.post {
            if (adapter.itemCount > 0) {
                layoutManager.scrollToPosition(adapter.itemCount - 1)
            }
        }
    }

    fun scrollToPreviousScreen() {
        recyclerView.post {
            val height = recyclerView.height
            recyclerView.smoothScrollBy(0, -height)
            updateScrollButtonsVisibility()
        }
    }

    fun scrollToNextScreen() {
        recyclerView.post {
            val height = recyclerView.height
            recyclerView.smoothScrollBy(0, height)
            updateScrollButtonsVisibility()
        }
    }

    /** The list scrolled, or a message changed height under it. */
    fun onScrollPositionChanged() {
        if (scrollProgressEnabled) {
            updateScrollProgress()
        }
        if (scrollersEnabled) postScrollButtonsVisibility()
    }

    fun setScrollersEnabled(enabled: Boolean) {
        scrollersEnabled = enabled
        if (enabled) {
            // Not updateScrollButtonsVisibility(): the view model announces the change before
            // it saves the preference that function checks.
            postScrollButtonsVisibility()
        } else {
            scrollToTopButton.visibility = View.INVISIBLE
            scrollToBottomButton.visibility = View.INVISIBLE
        }
    }

    fun setScrollProgressEnabled(enabled: Boolean) {
        scrollProgressEnabled = enabled
        progressBar.visibility = if (enabled) View.VISIBLE else View.GONE
    }

    /** Shows each scroll button only while there is somewhere to scroll to, if the buttons are turned on. */
    fun updateScrollButtonsVisibility() {
        if (!prefs.getScrollersPreference()) return
        postScrollButtonsVisibility()
    }

    // Posted so that the list has been laid out with whatever just changed.
    private fun postScrollButtonsVisibility() {
        recyclerView.post {
            val canScrollUp = recyclerView.canScrollVertically(-1)
            val canScrollDown = recyclerView.canScrollVertically(1)
            scrollToTopButton.visibility = if (canScrollUp) View.VISIBLE else View.INVISIBLE
            scrollToBottomButton.visibility = if (canScrollDown) View.VISIBLE else View.INVISIBLE
        }
    }

    /** The bar across the top grows from the left with how far down the chat is scrolled. */
    fun updateScrollProgress() {
        if (!scrollProgressEnabled) {
            progressBar.visibility = View.GONE
            return
        }
        val offset = recyclerView.computeVerticalScrollOffset()
        val extent = recyclerView.computeVerticalScrollExtent()
        val range = recyclerView.computeVerticalScrollRange() - extent

        if (range > 0f) {
            val progress = (offset.toFloat() / range).coerceIn(0f, 1f)
            progressBar.visibility = View.VISIBLE
            progressBar.scaleX = progress
        } else {
            progressBar.visibility = View.GONE
        }
    }

    private companion object {
        /**
         * Where the follow puts the top of the reply, relative to the list's top padding:
         * slightly above it, so the reply starts right under the toolbar.
         */
        const val FOLLOW_OFFSET = -12
    }
}
