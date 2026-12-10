package io.github.stardomains3.oxproxion

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/** Rows of the system prompt list. Tapping a row picks it; the trailing buttons edit or delete it. */
class SystemMessageAdapter(
    private val systemMessages: MutableList<SystemMessage>,
    var selectedMessage: SystemMessage,
    private val onItemClick: (SystemMessage) -> Unit,
    private val onEdit: (SystemMessage) -> Unit,
    private val onDelete: (SystemMessage) -> Unit
) : RecyclerView.Adapter<SystemMessageAdapter.ViewHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.list_item_system_message, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val systemMessage = systemMessages[position]
        holder.title.text = systemMessage.title
        val prompt = systemMessage.prompt.trim().replace(Regex("\\s+"), " ")
        holder.prompt.text = when {
            prompt.isEmpty() -> "No prompt"
            // Say which one is the default only when its title no longer does.
            systemMessage.isDefault && !systemMessage.title.equals("Default", ignoreCase = true) -> "Default · $prompt"
            else -> prompt
        }
        holder.selected.visibility = if (isSelected(systemMessage)) View.VISIBLE else View.GONE

        holder.itemView.setOnClickListener {
            selectedMessage = systemMessage
            notifyDataSetChanged()
            onItemClick(systemMessage)
        }
        holder.editButton.setOnClickListener { onEdit(systemMessage) }
        holder.deleteButton.visibility = if (systemMessage.isDefault) View.INVISIBLE else View.VISIBLE
        holder.deleteButton.setOnClickListener { onDelete(systemMessage) }
    }

    private fun isSelected(message: SystemMessage) =
        message.title == selectedMessage.title && message.prompt == selectedMessage.prompt

    override fun getItemCount() = systemMessages.size

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.system_message_title)
        val prompt: TextView = view.findViewById(R.id.system_message_prompt)
        val selected: ImageView = view.findViewById(R.id.iconSelected)
        val editButton: ImageView = view.findViewById(R.id.editButton)
        val deleteButton: ImageView = view.findViewById(R.id.deleteButton)
    }
}
