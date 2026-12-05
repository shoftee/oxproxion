package io.github.stardomains3.oxproxion

import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

class SavedChatsAdapter(
    private val onClick: (ChatSession) -> Unit,
    /** Long-press on the row or a tap on its overflow button; the view anchors the menu. */
    private val onOptions: (ChatSession, View) -> Unit
) : ListAdapter<ChatSession, SavedChatsAdapter.ChatSessionViewHolder>(ChatSessionDiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChatSessionViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_saved_chat, parent, false)
        return ChatSessionViewHolder(view, onClick, onOptions)
    }

    override fun onBindViewHolder(holder: ChatSessionViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class ChatSessionViewHolder(
        itemView: View,
        val onClick: (ChatSession) -> Unit,
        val onOptions: (ChatSession, View) -> Unit
    ) : RecyclerView.ViewHolder(itemView) {
        private val titleTextView: TextView = itemView.findViewById(R.id.savedChatTitle)
        private val timestampTextView: TextView = itemView.findViewById(R.id.savedChatTimestamp)
        private val pinIcon: ImageView = itemView.findViewById(R.id.pinIcon)
        private val optionsButton: ImageView = itemView.findViewById(R.id.iconEditt)
        private var currentSession: ChatSession? = null

        init {
            itemView.setOnClickListener { currentSession?.let(onClick) }
            itemView.setOnLongClickListener {
                currentSession?.let { onOptions(it, optionsButton) }
                true
            }
            optionsButton.setOnClickListener { currentSession?.let { onOptions(it, optionsButton) } }
        }

        fun bind(session: ChatSession) {
            currentSession = session
            titleTextView.text = session.title
            val now = System.currentTimeMillis()
            timestampTextView.text =
                if (now - session.timestamp < DateUtils.MINUTE_IN_MILLIS) "Just now"
                else DateUtils.getRelativeTimeSpanString(
                    session.timestamp, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE
                )
            pinIcon.visibility = if (session.pinned) View.VISIBLE else View.GONE
        }
    }
}

class ChatSessionDiffCallback : DiffUtil.ItemCallback<ChatSession>() {
    override fun areItemsTheSame(oldItem: ChatSession, newItem: ChatSession): Boolean {
        return oldItem.id == newItem.id
    }

    override fun areContentsTheSame(oldItem: ChatSession, newItem: ChatSession): Boolean {
        return oldItem == newItem
    }
}
