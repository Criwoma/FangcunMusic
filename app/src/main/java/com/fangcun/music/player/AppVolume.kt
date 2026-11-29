package com.fangcun.music.player

import android.content.Context

/**
 * 应用侧音量设置（0.10.6 新增；播放队列版本起落地为真正的软件增益）。
 *
 * - [level]：0–100 的应用音量等级。MusicService 把它换算成增益 g = level / 100，
 *   对 MediaPlayer.setVolume(g, g) 与倒放 AudioTrack.setVolume(g) 生效，
 *   每次 player.start() 之后、以及收到 ACTION_SET_VOLUME 时都会套用。
 *   静音 = 0，恢复 = g（不再是写死的 1.0）。
 * - [step]：滑杆吸附步进（1%–10%，默认 7%）。
 *
 * 为什么需要：系统媒体流在这块表上只有十几档（每档约 6–7%），
 * 直接把 SeekBar 绑到系统档位，拖动会一格一格跳；软件增益不经过硬件档位，
 * 所以能做到真正的 1% 细度。它叠加在系统音量之上（系统音量仍是总上限）。
 */
object AppVolume {

    private const val PREFS_NAME = "player_prefs"
    private const val KEY_LEVEL = "app_volume_level"
    private const val KEY_STEP = "app_volume_step"

    /** 允许的细度档位（百分比） */
    val STEP_OPTIONS = intArrayOf(1, 2, 5, 7, 10)

    /** 默认 7%：手感接近系统档位，又不至于拖一次跳太多 */
    const val DEFAULT_STEP = 7

    /** 默认 100%：不衰减。这样软件增益生效后，没调过音量的用户听起来和以前一样响 */
    const val DEFAULT_LEVEL = 100

    fun level(context: Context): Int = prefs(context).getInt(KEY_LEVEL, DEFAULT_LEVEL).coerceIn(0, 100)

    fun setLevel(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_LEVEL, percent.coerceIn(0, 100)).apply()
    }

    /** 把 [level] 换算成播放器增益（0.0–1.0，线性标度），供 MediaPlayer / AudioTrack 的 setVolume 使用 */
    fun gain(context: Context): Float = level(context) / 100f

    fun step(context: Context): Int =
        prefs(context).getInt(KEY_STEP, DEFAULT_STEP).coerceIn(1, 10)

    fun setStep(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_STEP, percent.coerceIn(1, 10)).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
