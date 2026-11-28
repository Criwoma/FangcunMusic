package com.fangcun.music.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.fangcun.music.R
import com.fangcun.music.data.TrashManager

/**
 * 回收站列表适配器：每项展示标题/艺术家，并提供「恢复」「永久删除」两个动作。
 */
class TrashAdapter(
    private val onRestore: (TrashManager.TrashItem) -> Unit,
    private val onDeleteForever: (TrashManager.TrashItem) -> Unit
) : RecyclerView.Adapter<TrashAdapter.ViewHolder>() {

    private val items = mutableListOf<TrashManager.TrashItem>()

    /** 刷新回收站数据 */
    fun submit(list: List<TrashManager.TrashItem>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val textTitle: TextView = itemView.findViewById(R.id.trash_title)
        val textArtist: TextView = itemView.findViewById(R.id.trash_artist)
        val btnRestore: Button = itemView.findViewById(R.id.btn_trash_restore)
        val btnDelete: Button = itemView.findViewById(R.id.btn_trash_delete)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_trash, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        val context: Context = holder.itemView.context
        holder.textTitle.text = item.title.ifEmpty { context.getString(R.string.unknown_title) }
        holder.textArtist.text = item.artist.ifEmpty { context.getString(R.string.unknown_artist) }
        holder.btnRestore.setOnClickListener { onRestore(item) }
        holder.btnDelete.setOnClickListener { onDeleteForever(item) }
    }

    override fun getItemCount(): Int = items.size
}
