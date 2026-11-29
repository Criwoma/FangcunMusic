package com.fangcun.music.data

import android.content.Context

/**
 * 歌词校正偏移（0.10.5 新增）。
 *
 * 为什么需要：在线歌词（LRCLIB）与部分 .lrc 的时间轴本身就有偏差，
 * 表现为「已经唱到下一句，屏幕上还停在上句」。不同歌曲偏差不同，所以**按歌曲路径**存，
 * 单位毫秒，正值 = 歌词提前（高亮更早切到下一句），负值 = 延后。
 *
 * 存在 player_prefs 里（与播放器其它偏好同一个文件），键名带路径，卸载即清。
 */
object LyricOffsetStore {

    private const val PREFS_NAME = "player_prefs"
    private const val KEY_PREFIX = "lyric_offset_ms:"

    /** 单曲允许的校正范围（±10 秒，足够覆盖常见的歌词轴偏差） */
    const val MAX_OFFSET_MS = 10_000

    fun offset(context: Context, songPath: String): Int =
        prefs(context).getInt(KEY_PREFIX + songPath, 0).coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)

    fun setOffset(context: Context, songPath: String, offsetMs: Int) {
        val clamped = offsetMs.coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)
        prefs(context).edit().putInt(KEY_PREFIX + songPath, clamped).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
