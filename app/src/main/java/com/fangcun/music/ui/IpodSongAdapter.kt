package com.fangcun.music.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.fangcun.music.R
import com.fangcun.music.model.Song
import com.fangcun.music.player.PlaylistManager
import java.util.Locale

/**
 * iPod 歌曲列表适配器（0.10.1：LinearLayout 逐行 addView 改为 RecyclerView 虚拟化，
 * 几百首歌时只构建屏幕内可见的行，滚动与内存开销不再随列表长度线性增长）。
 * 行结构：第 0 行 = 「‹ 返回」回主菜单；其后为歌曲行；歌曲为空时追加一行「没有找到音乐文件」占位。
 * 行观感对齐经典 iPod：白底黑字、右侧灰色箭头 ›、底部细分割线、按压蓝色高亮白字
 * （按压背景 @drawable/ipod_row_bg + 文字色 @color/ipod_row_text）；
 * 右侧补时长（观感对齐主列表 SongAdapter 的 mm:ss 次要文字样式），
 * 正在播放的歌曲标题用经典 iPod 蓝强调。
 */
class IpodSongAdapter(
    private val onBack: () -> Unit,
    private val onPlay: (position: Int) -> Unit
) : RecyclerView.Adapter<IpodSongAdapter.ViewHolder>() {

    private val songs = mutableListOf<Song>()

    /** 刷新列表数据 */
    fun submit(list: List<Song>) {
        songs.clear()
        songs.addAll(list)
        notifyDataSetChanged()
    }

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val textLabel: TextView = itemView.findViewById(R.id.text_ipod_row_label)
        val textDuration: TextView = itemView.findViewById(R.id.text_ipod_row_duration)
        val textChevron: TextView = itemView.findViewById(R.id.text_ipod_row_chevron)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_ipod_song, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val context = holder.itemView.context
        if (position == 0) {
            // 「‹ 返回」行：无时长与箭头；文字色也复位回行文字色状态列表
            // （ViewHolder 可能从“正在播放蓝字”歌曲行回收复用，颜色属于可选件）
            holder.textLabel.setText(R.string.back_label)
            holder.textLabel.setTextColor(
                ContextCompat.getColorStateList(context, R.color.ipod_row_text)
            )
            holder.textDuration.visibility = View.GONE
            holder.textChevron.visibility = View.GONE
            holder.itemView.setOnClickListener { onBack() }
            return
        }
        if (songs.isEmpty()) {
            // 空列表占位行（不可点）：提示无音乐文件；文字色复位同上（防蓝字残留）
            holder.textLabel.setText(R.string.no_songs)
            holder.textLabel.setTextColor(
                ContextCompat.getColorStateList(context, R.color.ipod_row_text)
            )
            holder.textDuration.visibility = View.GONE
            holder.textChevron.visibility = View.GONE
            holder.itemView.setOnClickListener(null)
            return
        }
        val song = songs[position - 1]
        // 行文本：标题 + 艺术家（经典 iPod 列表样式）
        holder.textLabel.text = if (song.artist.isBlank()) song.title
        else "${song.title} - ${song.artist}"
        holder.textDuration.visibility = View.VISIBLE
        // 右侧时长：毫秒转 mm:ss
        holder.textDuration.text = formatDuration(song.duration)
        holder.textChevron.visibility = View.VISIBLE
        // 正在播放的歌曲标题用经典 iPod 蓝强调；用带按压态的状态列表资源，
        // 按压蓝底高亮时标题同为白字（置纯蓝会出现蓝字蓝底不可读）
        val isCurrent = song.data == PlaylistManager.current?.data
        holder.textLabel.setTextColor(
            ContextCompat.getColorStateList(
                context,
                if (isCurrent) R.color.ipod_row_text_playing else R.color.ipod_row_text
            )
        )
        holder.itemView.setOnClickListener { onPlay(position - 1) }
    }

    override fun getItemCount(): Int =
        songs.size + 1 + if (songs.isEmpty()) 1 else 0

    /** 毫秒转为 mm:ss */
    private fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)
    }
}
