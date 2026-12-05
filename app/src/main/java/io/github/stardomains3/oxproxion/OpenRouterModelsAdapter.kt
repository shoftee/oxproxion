package io.github.stardomains3.oxproxion

import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView

class OpenRouterModelsAdapter(
    private var models: List<LlmModel>,
    private val isAdded: (LlmModel) -> Boolean,
    private val onItemClicked: (LlmModel) -> Unit
) : RecyclerView.Adapter<OpenRouterModelsAdapter.ModelViewHolder>() {

    fun updateModels(newModels: List<LlmModel>) {
        models = newModels
        notifyDataSetChanged()
    }

    fun notifyModelChanged(model: LlmModel) {
        val index = models.indexOfFirst { it.apiIdentifier == model.apiIdentifier }
        if (index != -1) notifyItemChanged(index)
    }

    class ModelViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val modelName: TextView = view.findViewById(R.id.textModelDisplayName)
        val modelDetail: TextView = view.findViewById(R.id.textModelName)
        val modelIcon: ImageView = view.findViewById(R.id.iconModelType)
        val addedIcon: ImageView = view.findViewById(R.id.iconAdded)
        val openIcon: ImageView = view.findViewById(R.id.iconORweb)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ModelViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.list_item_open_router_model, parent, false)
        return ModelViewHolder(view)
    }

    override fun onBindViewHolder(holder: ModelViewHolder, position: Int) {
        val model = models[position]
        holder.modelName.text = model.displayName
        holder.modelDetail.text =
            listOfNotNull("Free".takeIf { model.isFree }, model.apiIdentifier).joinToString(" \u00B7 ")
        holder.modelIcon.setImageResource(
            when {
                model.isTranscription -> R.drawable.ic_mic
                model.isImageGenerationCapable -> R.drawable.ic_palette
                model.isVisionCapable -> R.drawable.ic_vision
                else -> R.drawable.ic_person
            }
        )
        holder.addedIcon.isVisible = isAdded(model)

        holder.itemView.setOnClickListener { onItemClicked(model) }
        holder.openIcon.setOnClickListener {
            try {
                it.context.startActivity(
                    Intent(Intent.ACTION_VIEW).setData("https://openrouter.ai/${model.apiIdentifier}".toUri())
                )
            } catch (e: Exception) {
                Toast.makeText(it.context, "Could not open browser.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun getItemCount() = models.size
}
