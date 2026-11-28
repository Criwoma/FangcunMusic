package com.fangcun.music.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.fangcun.music.R
import com.fangcun.music.model.Song
import com.fangcun.music.player.PlaylistManager

/**
 * 歌曲列表适配器。
 * @param onItemClick 点击歌曲时的回调，携带被点击的位置与歌曲
 * @param onItemLongClick 长按歌曲时的回调（音乐管理：删除到回收站）
 */
class SongAdapter(
    private val onItemClick: (position: Int, song: Song) -> Unit,
    private val onItemLongClick: ((position: Int, song: Song) -> Unit)? = null
) : RecyclerView.Adapter<SongAdapter.ViewHolder>() {

    private val songs = mutableListOf<Song>()

    /** 刷新列表数据 */
    fun submit(list: List<Song>) {
        songs.clear()
        songs.addAll(list)
        notifyDataSetChanged()
    }

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val imgArt: ImageView = itemView.findViewById(R.id.img_art)
        val textTitle: TextView = itemView.findViewById(R.id.text_title)
        val textArtist: TextView = itemView.findViewById(R.id.text_artist)
        val textDuration: TextView = itemView.findViewById(R.id.text_duration)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_song, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val song = songs[position]
        val context = holder.itemView.context
        val isCurrent = song.data == PlaylistManager.current?.data
        holder.textTitle.text = song.title.ifEmpty { context.getString(R.string.unknown_title) }
        holder.textArtist.text = song.artist.ifEmpty { context.getString(R.string.unknown_artist) }
        // 当前播放中的歌曲：标题用主色强调（注意复用时重置默认色）
        // 标题色走语义 attr（skin_primary / skin_on_surface），随 MD3 / MIMUX 自动换肤
        val ta = context.obtainStyledAttributes(R.styleable.SkinAttrs)
        val cPrimary = ta.getColor(R.styleable.SkinAttrs_skin_primary, 0)
        val cOnSurface = ta.getColor(R.styleable.SkinAttrs_skin_on_surface, 0)
        ta.recycle()
        holder.textTitle.setTextColor(if (isCurrent) cPrimary else cOnSurface)
        // 右侧时长：毫秒转 mm:ss
        holder.textDuration.text = formatDuration(song.duration)
        // 封面：先显示占位图，再异步加载内嵌封面（AlbumArtLoader 带内存缓存）；
        // 用 tag 做复用校验，避免滑动时旧回调污染新条目
        holder.imgArt.tag = song.data
        holder.imgArt.setImageResource(R.drawable.ic_music_note)
        val pad = (10 * holder.itemView.resources.displayMetrics.density).toInt()
        holder.imgArt.setPadding(pad, pad, pad, pad)
        holder.imgArt.clipToOutline = false
        AlbumArtLoader.load(song) { bitmap ->
            if (bitmap != null && holder.imgArt.tag == song.data) {
                holder.imgArt.setImageBitmap(bitmap)
                holder.imgArt.setPadding(0, 0, 0, 0)
                holder.imgArt.clipToOutline = true
            }
        }
        holder.itemView.setOnClickListener { onItemClick(position, song) }
        // 长按：音乐管理（删除到回收站）
        holder.itemView.setOnLongClickListener {
            onItemLongClick?.invoke(position, song) ?: false
            true
        }
    }

    override fun getItemCount(): Int = songs.size

    /** 毫秒转为 mm:ss */
    private fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        return String.format("%02d:%02d", totalSec / 60, totalSec % 60)
    }
}
