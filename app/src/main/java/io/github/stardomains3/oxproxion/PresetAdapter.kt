package io.github.stardomains3.oxproxion

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/** Rows of the presets list. [describe] gives the summary line under a preset's title. */
class PresetAdapter(
    private val describe: (Preset) -> String,
    private val onItemClicked: (Preset) -> Unit,
    private val onMenuClicked: (View, Preset) -> Unit
) : RecyclerView.Adapter<PresetAdapter.PresetVH>() {

    private val items = mutableListOf<Preset>()

    fun update(list: List<Preset>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun move(from: Int, to: Int) {
        if (from == to) return
        items.add(to, items.removeAt(from))
        notifyItemMoved(from, to)
    }

    fun getItems(): List<Preset> = items.toList()

    class PresetVH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val title: TextView = itemView.findViewById(R.id.textPresetTitle)
        val subtitle: TextView = itemView.findViewById(R.id.textPresetSubtitle)
        val menu: ImageView = itemView.findViewById(R.id.menu_button)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PresetVH =
        PresetVH(LayoutInflater.from(parent.context).inflate(R.layout.list_item_preset, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: PresetVH, position: Int) {
        val preset = items[position]
        holder.title.text = preset.title
        holder.subtitle.text = describe(preset)
        holder.itemView.setOnClickListener { onItemClicked(preset) }
        holder.menu.setOnClickListener { onMenuClicked(holder.menu, preset) }
    }
}
