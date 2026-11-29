package com.sally.drive

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class FileAdapter(
    private val onClick: (Entry) -> Unit,
    private val onLong: (Entry) -> Unit,
) : RecyclerView.Adapter<FileAdapter.VH>() {

    private var items: List<Entry> = emptyList()

    fun submit(list: List<Entry>) {
        items = list
        notifyDataSetChanged()
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val badge: TextView = view.findViewById(R.id.tvBadge)
        val name: TextView = view.findViewById(R.id.tvName)
        val meta: TextView = view.findViewById(R.id.tvMeta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_file, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val e = items[position]
        holder.badge.text = e.type.emoji
        holder.name.text = e.name
        val parts = if (e.parts.size > 1) " · ${e.parts.size} bagian" else ""
        holder.meta.text = "${e.type.label} · ${humanSize(e.size)} · ${dateText(e.createdAt)}$parts"
        holder.itemView.setOnClickListener { onClick(e) }
        holder.itemView.setOnLongClickListener { onLong(e); true }
    }
}
