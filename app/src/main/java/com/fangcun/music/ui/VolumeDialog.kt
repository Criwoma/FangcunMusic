package com.fangcun.music.ui

import android.app.Activity
import android.view.LayoutInflater
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.fangcun.music.R
import com.fangcun.music.player.AppVolume
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.SpeakerVolume

/**
 * 音量浮窗（软件增益版）。
 *
 * - 滑杆 0–100% 是**应用音量**（[AppVolume.level]），按设置里的「细度」吸附（1%–10%，默认 7%）；
 * - 拖动时下发 [MusicService.ACTION_SET_VOLUME]，由 MusicService 套到
 *   MediaPlayer.setVolume(g, g) —— 不再写系统媒体流，所以不受手表十几档硬件音量的量化限制，
 *   是真正的 1% 细度；
 * - 应用音量叠加在系统音量之上：系统音量仍是总上限（扬声器保护仍然作用在系统音量上）。
 *
 * 主题必须用完整 MIMUX AlertDialog（overlay 会崩，见交接指南 2.8）。
 */
object VolumeDialog {

    fun show(activity: Activity) {
        val step = AppVolume.step(activity).coerceIn(1, 10)

        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_volume, null, false)
        val valueText = view.findViewById<TextView>(R.id.volume_value)
        val bar = view.findViewById<SeekBar>(R.id.volume_bar)
        val hint = view.findViewById<TextView>(R.id.volume_hint)

        /** 按 step 吸附到最近的档位，并限制在 0–100（100% 始终可达） */
        fun snap(v: Int): Int = ((v + step / 2) / step * step).coerceIn(0, 100)

        var current = -1

        /** 渲染百分比 / 滑杆 / 提示；fromUser = 用户拖动，此时才落盘并下发给播放服务 */
        fun apply(percent: Int, fromUser: Boolean) {
            val snapped = snap(percent)
            if (fromUser) {
                // 吸附后没变化就不重复下发（拖动时避免每像素一次 startService）
                if (snapped == current) return
                AppVolume.setLevel(activity, snapped)
                MusicService.send(activity, MusicService.ACTION_SET_VOLUME) {
                    putExtra(MusicService.EXTRA_VOLUME_LEVEL, snapped)
                }
            }
            current = snapped
            valueText.text = activity.getString(R.string.volume_percent_fmt, current)
            if (bar.progress != current) bar.progress = current
            hint.text = buildString {
                append(activity.getString(R.string.volume_step_fmt, step))
                if (!SpeakerVolume.isGuardEnabled(activity)) {
                    append(" · ").append(activity.getString(R.string.volume_guard_off))
                } else if (current > SpeakerVolume.SAFE_PERCENT) {
                    append(" · ").append(activity.getString(R.string.volume_guard_hint_fmt, SpeakerVolume.SAFE_PERCENT))
                }
            }
        }

        bar.max = 100
        // 打开浮窗只渲染存储值、不下发：播放服务每次起播都会自己套用 AppVolume.level，
        // 没必要为了对齐而把服务拉起来
        apply(AppVolume.level(activity), fromUser = false)
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                apply(progress, fromUser = true)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        AlertDialog.Builder(activity, R.style.Theme_WatchMusic_Mimux_AlertDialog)
            .setTitle(R.string.volume_dialog_title)
            .setView(view)
            .setPositiveButton(R.string.volume_done, null)
            .show()
    }
}
