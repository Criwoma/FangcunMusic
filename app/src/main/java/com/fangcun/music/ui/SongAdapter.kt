package com.fangcun.music.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.fangcun.music.R
import com.fangcun.music.data.FavoriteStore
import com.fangcun.music.model.Song
import com.fangcun.music.player.PlaylistManager

/**
 * 歌曲列表适配器（0.10.3：新增右滑操作与收藏标记）。
 *
 * @param onItemClick 点击歌曲时的回调，携带被点击的位置与歌曲
 * @param onItemLongClick 长按歌曲时的回调（保留：音乐管理删除到回收站）
 * @param onFavorite 右滑后点「收藏/取消收藏」的回调
 * @param onDelete 右滑后点「删除」的回调
 * @param favorites 当前收藏路径集合，用于渲染星标与「收藏/取消收藏」文案
 */
class SongAdapter(
    private val onItemClick: (position: Int, song: Song) -> Unit,
    private val onItemLongClick: ((position: Int, song: Song) -> Unit)? = null,
    private val onFavorite: ((position: Int, song: Song) -> Unit)? = null,
    private val onDelete: ((position: Int, song: Song) -> Unit)? = null,
    private var favorites: Set<String> = emptySet()
) : RecyclerView.Adapter<SongAdapter.ViewHolder>() {

    private val songs = mutableListOf<Song>()

    /** 当前展开的右滑项：保证同时只有一项展开，避免满屏都是操作按钮 */
    private var openedItem: SwipeRevealLayout? = null

    /** 刷新列表数据 */
    fun submit(list: List<Song>) {
        songs.clear()
        songs.addAll(list)
        openedItem = null
        notifyDataSetChanged()
    }

    /** 收藏集合变化时刷新星标（只重绘可见项，不整表重建） */
    fun updateFavorites(newFavorites: Set<String>) {
        favorites = newFavorites
        notifyDataSetChanged()
    }

    /** 收起当前展开项（例如开始滚动列表时） */
    fun closeOpened() {
        openedItem?.close()
        openedItem = null
    }

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        /** 右滑容器（itemView 本身） */
        val swipe: SwipeRevealLayout = itemView as SwipeRevealLayout
        val content: View = itemView.findViewById(R.id.song_item_content)
        val imgArt: ImageView = itemView.findViewById(R.id.img_art)
        val textTitle: TextView = itemView.findViewById(R.id.text_title)
        val textArtist: TextView = itemView.findViewById(R.id.text_artist)
        val textDuration: TextView = itemView.findViewById(R.id.text_duration)
        val imgFavorite: ImageView = itemView.findViewById(R.id.img_favorite)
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
        val isFavorite = favorites.contains(song.data)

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
        // 收藏星标：已收藏才显示（避免未收藏时占视觉空间）
        holder.imgFavorite.visibility = if (isFavorite) View.VISIBLE else View.GONE
        holder.imgFavorite.setColorFilter(cPrimary)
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

        // 右滑容器：绑定本条的键、操作按钮与展开协调
        holder.swipe.itemKey = song.data
        holder.swipe.setupActions(
            favorited = isFavorite,
            onFav = {
                // 位置可能因复用而过期，交给外层按 song 定位
                onFavorite?.invoke(holder.bindingAdapterPosition, song)
            },
            onDel = {
                onDelete?.invoke(holder.bindingAdapterPosition, song)
            }
        )
        holder.swipe.onOpenChanged = { layout, open ->
            if (open) {
                // 收起上一个展开项，保持同一时刻只有一项展开
                if (openedItem !== layout) openedItem?.close()
                openedItem = layout
            } else if (openedItem === layout) {
                openedItem = null
            }
        }
        // 复用归位：条目被滚出屏幕再回来时，必须收起并清掉上一首的绑定状态，
        // 否则会出现「A 歌的展开态挂在 B 歌上」。
        if (holder.swipe.isOpen) holder.swipe.close()

        holder.content.setOnClickListener {
            // 展开状态下点击内容 = 先收起，不触发播放（防误触）
            if (holder.swipe.isOpen) holder.swipe.close() else onItemClick(position, song)
        }
        // 长按：音乐管理（删除到回收站），保留原有入口
        holder.content.setOnLongClickListener {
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
