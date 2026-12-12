package io.github.stardomains3.oxproxion

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.widget.PopupMenu
import androidx.recyclerview.widget.RecyclerView

class BotModelAdapter(
    private var models: MutableList<LlmModel>,
    private var currentModelId: String?,
    private val onItemClicked: (LlmModel) -> Unit,
    private val onItemEdit: (LlmModel) -> Unit,
    private val onItemDelete: (LlmModel) -> Unit
) : RecyclerView.Adapter<BotModelAdapter.ModelViewHolder>() {

    fun updateCurrentModel(newModelId: String?) {
        currentModelId = newModelId
    }

    class ModelViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val modelName: TextView = view.findViewById(R.id.textModelName)
        val modelDetail: TextView = view.findViewById(R.id.textModelDetail)
        val modelIcon: ImageView = view.findViewById(R.id.iconModelType)
        val selectedIcon: ImageView = view.findViewById(R.id.iconSelected)
        val menuButton: ImageView = view.findViewById(R.id.iconEdit)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ModelViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.list_item_model, parent, false)
        return ModelViewHolder(view)
    }

    override fun onBindViewHolder(holder: ModelViewHolder, position: Int) {
        val model = models[position]
        holder.modelName.text = model.displayName
        holder.modelDetail.text = model.apiIdentifier
        holder.selectedIcon.visibility =
            if (model.apiIdentifier == currentModelId) View.VISIBLE else View.GONE
        holder.modelIcon.setImageResource(
            when {
                model.isTranscription -> R.drawable.ic_mic
                model.isVisionCapable -> R.drawable.ic_vision
                else -> R.drawable.ic_person
            }
        )

        holder.itemView.setOnClickListener { onItemClicked(model) }
        holder.menuButton.setOnClickListener { showModelMenu(it, model) }
    }

    override fun getItemCount() = models.size

    private fun showModelMenu(anchor: View, model: LlmModel) {
        val popup = PopupMenu(anchor.context, anchor)
        popup.menu.add("Edit").setOnMenuItemClickListener { onItemEdit(model); true }
        popup.menu.add("Delete").setOnMenuItemClickListener { onItemDelete(model); true }
        popup.show()
    }

    fun updateModels(newModels: MutableList<LlmModel>) {
        models = newModels
        notifyDataSetChanged()
    }
}
