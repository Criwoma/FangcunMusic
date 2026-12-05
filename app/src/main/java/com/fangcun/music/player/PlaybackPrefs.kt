package com.fangcun.music.player

import android.content.Context

/**
 * 播放相关偏好的轻量存储（0.10.3）。
 *
 * 为什么需要它：睡眠定时器活在 MusicService 里，而设置页要显示「当前定了几分钟」。
 * Service 用 startService + 广播通信，onBind 返回 null，设置页拿不到实例，
 * 因此把「当前档位」落到 SharedPreferences 作为跨组件共享的单一事实源，
 * 设置页读它渲染，Service 设置/取消时写它。
 */
object PlaybackPrefs {

    private const val PREFS_NAME = "player_prefs"
    private const val KEY_SLEEP_MINUTES = "sleep_timer_minutes"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ---------- 模糊封面背景（0.10.3） ----------

    private const val KEY_BACKDROP_ENABLED = "blur_backdrop_enabled"
    private const val KEY_BACKDROP_RADIUS = "blur_backdrop_radius"

    /** 是否启用模糊封面背景（默认开启） */
    fun isBackdropEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BACKDROP_ENABLED, true)

    fun setBackdropEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BACKDROP_ENABLED, enabled).apply()
    }

    /**
     * 模糊半径（工作分辨率上的像素）。
     * 默认 12（与 StackBlur.DEFAULT_RADIUS 一致，此处刻意不引用 ui 包常量，
     * 避免 player 层反向依赖 ui 层）；范围收敛到 4..24，避免调成看不出效果或糊成一片。
     */
    fun backdropRadius(context: Context): Int =
        prefs(context).getInt(KEY_BACKDROP_RADIUS, DEFAULT_BACKDROP_RADIUS).coerceIn(4, 24)

    /** 默认模糊半径，需与 StackBlur.DEFAULT_RADIUS 保持一致 */
    const val DEFAULT_BACKDROP_RADIUS = 12

    fun setBackdropRadius(context: Context, radius: Int) {
        prefs(context).edit().putInt(KEY_BACKDROP_RADIUS, radius.coerceIn(4, 24)).apply()
    }

    /** 当前睡眠定时档位（分钟）；0 = 未启用 */
    fun sleepMinutes(context: Context): Int =
        prefs(context).getInt(KEY_SLEEP_MINUTES, 0)

    fun setSleepMinutes(context: Context, minutes: Int) {
        prefs(context).edit().putInt(KEY_SLEEP_MINUTES, minutes).apply()
    }

    // ---------- Cover Flow 切歌（0.10.8） ----------

    private const val KEY_COVERFLOW_SKIP_SINGLE = "coverflow_skip_single_album"

    /**
     * Cover Flow 里专辑只有一首歌时，下一首 / 上一首是否跳到相邻专辑。
     *
     * 默认开启：单曲专辑在普通播放列表里「下一首」永远停在原地，
     * 用户会以为切歌坏了；开启后按专辑翻页，操作符合 Cover Flow 的语义。
     */
    fun isCoverFlowSkipSingleAlbum(context: Context): Boolean =
        prefs(context).getBoolean(KEY_COVERFLOW_SKIP_SINGLE, true)

    fun setCoverFlowSkipSingleAlbum(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_COVERFLOW_SKIP_SINGLE, enabled).apply()
    }

    // ---------- 已废弃：高倍速开关（0.10.5 引入，0.10.6 起无调用方） ----------

    private const val KEY_TURBO_SPEED = "turbo_speed_enabled"

    /**
     * 【已废弃，无任何调用方】原本是「实验性：允许倍速超过 8×」的开关。
     *
     * 为什么留着：老用户的偏好里可能已有这个 key，读出来也无害；等确认没人再需要时再连方法一起删。
     * 为什么废弃：0.10.5 已把设置页的「实验性」分组移除，0.10.6 又把倍速上限收到 4×
     * （5× 及以上这块表的引擎不做真实变速，设了没反应），这个开关已经没有任何入口能改到。
     */
    fun isTurboSpeedEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TURBO_SPEED, false)

    fun setTurboSpeedEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TURBO_SPEED, enabled).apply()
    }
}
