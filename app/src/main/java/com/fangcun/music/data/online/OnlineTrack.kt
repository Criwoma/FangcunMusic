package com.fangcun.music.data.online

/**
 * 在线音源的一条可播放结果（0.10.8 扩展：电台 / 单曲 / 30 秒试听统一用这个模型）。
 *
 * [url] 必须能直接交给 MediaPlayer；国内源的播放地址在搜索时就已解析好。
 */
data class OnlineTrack(
    val id: String,
    val title: String,
    val artist: String,
    val url: String,
    val source: String,
    val detail: String = "",
    val cover: String = "",
    val durationMs: Long = 0L
)
