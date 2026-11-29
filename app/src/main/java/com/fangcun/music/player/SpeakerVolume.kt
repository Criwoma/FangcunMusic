package com.fangcun.music.player

import android.content.Context
import android.media.AudioManager
import kotlin.math.roundToInt

/**
 * 扬声器音量保护（0.10.5 新增）。
 *
 * 为什么需要：这块表的喇叭长时间 100% 外放容易烧坏，而系统默认音量往往是满的。
 * 规则：**只在「外放」（没有有线耳机、也没有蓝牙 A2DP）且用户开启保护时**，
 * 把媒体音量降到 50%（只下调、不反向调大），耳机 / 蓝牙下保持用户自己的设置。
 *
 * 默认开启，可在设置 → 音量里关闭。
 */
object SpeakerVolume {

    private const val PREFS_NAME = "player_prefs"
    private const val KEY_GUARD = "speaker_guard_enabled"

    /** 外放时的安全音量百分比 */
    const val SAFE_PERCENT = 50

    fun isGuardEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_GUARD, true)

    fun setGuardEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_GUARD, enabled).apply()
    }

    /**
     * 当前是否走手表自带喇叭：没有有线耳机、也没有蓝牙 A2DP。
     * 两个 API 在新系统上已标记废弃，但在 API 27 的目标设备上仍是唯一可靠判据。
     */
    @Suppress("DEPRECATION")
    fun isSpeakerActive(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return !am.isWiredHeadsetOn && !am.isBluetoothA2dpOn
    }

    /** 满足条件时把媒体音量压到 50%（高于才降；不调大） */
    fun applyGuardIfNeeded(context: Context) {
        if (!isGuardEnabled(context)) return
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (!isSpeakerActive(context)) return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return
        val target = (max * SAFE_PERCENT / 100f).roundToInt()
        val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (current > target) {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
