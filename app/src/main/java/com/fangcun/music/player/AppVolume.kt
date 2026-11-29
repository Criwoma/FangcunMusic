package com.fangcun.music.player

import android.content.Context

/**
 * 应用侧音量设置（0.10.6 新增）。
 *
 * 目前只落地「细度」（滑杆步进，1%–10%，默认 7%）；音量等级先沿用系统媒体流。
 * 下一步会把它扩展成软件增益（MediaPlayer/AudioTrack 的 setVolume），
 * 那时这里的 level 才会真正生效 —— 现在保留字段是为了避免再改一次存储结构。
 *
 * 为什么需要：系统媒体流在这块表上只有十几档（每档约 6–7%），
 * 直接把 SeekBar 绑到系统档位，拖动会一格一格跳；先按 1% 建模，
 * 真正出声的精度再由软件增益补上。
 */
object AppVolume {

    private const val PREFS_NAME = "player_prefs"
    private const val KEY_LEVEL = "app_volume_level"
    private const val KEY_STEP = "app_volume_step"

    /** 允许的细度档位（百分比） */
    val STEP_OPTIONS = intArrayOf(1, 2, 5, 7, 10)

    /** 默认 7%：手感接近系统档位，又不至于拖一次跳太多 */
    const val DEFAULT_STEP = 7

    fun level(context: Context): Int = prefs(context).getInt(KEY_LEVEL, 50).coerceIn(0, 100)

    fun setLevel(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_LEVEL, percent.coerceIn(0, 100)).apply()
    }

    fun step(context: Context): Int =
        prefs(context).getInt(KEY_STEP, DEFAULT_STEP).coerceIn(1, 10)

    fun setStep(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_STEP, percent.coerceIn(1, 10)).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
