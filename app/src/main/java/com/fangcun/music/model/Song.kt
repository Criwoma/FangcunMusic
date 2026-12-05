package com.fangcun.music.model

import java.io.Serializable

/**
 * 歌曲信息模型。
 * 实现 Serializable 以便在广播中通过 putExtra 传递给 Activity（框架阶段）。
 */
data class Song(
    val id: Long,            // 媒体库中的音频 ID
    val title: String,       // 歌曲名
    val artist: String,      // 艺术家
    val album: String,       // 专辑
    val duration: Long,      // 时长（毫秒）
    val data: String,        // 文件绝对路径
    val albumId: Long = 0,   // 所属专辑 ID（MediaStore.ALBUM_ID，可据此加载专辑封面）
    // 在线曲目的精确歌词来源（"netease" / "kugou"）；本地歌曲为空，走在线搜索
    val lyricSource: String = "",
    val lyricId: String = ""
) : Serializable
