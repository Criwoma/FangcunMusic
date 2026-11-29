package com.fangcun.music.ui

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.LayoutInflater
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.fangcun.music.R
import com.fangcun.music.player.SpeakerVolume

/**
 * 音量浮窗（0.10.5 新增）。
 *
 * 交互与「设置 → 播放器样式」的下拉一致：点入口弹出一个居中浮层，拖动即时生效、
 * 点「完成」关闭。外放时浮层底部提示建议不超过 50%（扬声器保护）。
 *
 * ★ 主题必须用完整的 MIMUX AlertDialog 主题：ThemeOverlay 缺少 alertDialogStyle，
 *   show() 时 inflate 按钮会崩（交接指南 2.8 的坑，别再用 overlay）。
 */
object VolumeDialog {

    fun show(activity: Activity) {
        val am = activity.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        var current = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)

        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_volume, null, false)
        val valueText = view.findViewById<TextView>(R.id.volume_value)
        val bar = view.findViewById<SeekBar>(R.id.volume_bar)
        val hint = view.findViewById<TextView>(R.id.volume_hint)

        val render = { v: Int ->
            val percent = v * 100 / max
            valueText.text = "$percent%"
            hint.text = when {
                !SpeakerVolume.isGuardEnabled(activity) -> "扬声器保护已关闭"
                percent > SpeakerVolume.SAFE_PERCENT -> "外放建议不超过 ${SpeakerVolume.SAFE_PERCENT}%（扬声器保护已开启）"
                else -> "音量安全，长时间外放也不易损伤喇叭"
            }
        }

        bar.max = max
        bar.progress = current
        render(current)
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                current = progress
                // 拖动即时生效：手表扬声器很轻，用户需要边拖边听
                try {
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0)
                } catch (e: Exception) {
                    // 个别系统会限制写音量：忽略，界面仍跟随
                }
                render(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        AlertDialog.Builder(activity, R.style.Theme_WatchMusic_Mimux_AlertDialog)
            .setTitle("音量")
            .setView(view)
            .setPositiveButton("完成", null)
            .show()
    }
}
