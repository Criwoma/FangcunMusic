package com.fangcun.music.ui

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.LayoutInflater
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.fangcun.music.R
import com.fangcun.music.player.AppVolume
import com.fangcun.music.player.SpeakerVolume
import kotlin.math.roundToInt

/**
 * 音量浮窗（0.10.6 更新）。
 *
 * 两个变化：
 * - 滑杆按 **0–100%** 建模，并按设置里的「细度」吸附（1%–10%，默认 7%），
 *   不再是系统那十几格；实际出声仍写系统媒体流，按比例映射（硬件档位会量化）。
 * - 浮层底部提示扬声器保护状态与当前步进。
 *
 * 主题必须用完整 MIMUX AlertDialog（overlay 会崩，见交接指南 2.8）。
 */
object VolumeDialog {

    fun show(activity: Activity) {
        val am = activity.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val step = AppVolume.step(activity).coerceIn(1, 10)

        var current = ((am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max).roundToInt())
            .coerceIn(0, 100)

        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_volume, null, false)
        val valueText = view.findViewById<TextView>(R.id.volume_value)
        val bar = view.findViewById<SeekBar>(R.id.volume_bar)
        val hint = view.findViewById<TextView>(R.id.volume_hint)

        fun snap(v: Int): Int = ((v + step / 2) / step * step).coerceIn(0, 100)

        fun apply(percent: Int) {
            current = snap(percent)
            valueText.text = "$current%"
            if (bar.progress != current) bar.progress = current
            // 映射到系统档位；四舍五入后可能落回相邻档，这是硬件限制
            val streamValue = (current / 100f * max).roundToInt().coerceIn(0, max)
            try {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, streamValue, 0)
            } catch (_: Exception) {
                // 个别系统限制写音量：界面仍跟随
            }
            AppVolume.setLevel(activity, current)
            hint.text = buildString {
                append("步进 $step%")
                if (!SpeakerVolume.isGuardEnabled(activity)) {
                    append(" · 扬声器保护已关闭")
                } else if (current > SpeakerVolume.SAFE_PERCENT) {
                    append(" · 外放建议不超过 ${SpeakerVolume.SAFE_PERCENT}%")
                }
            }
        }

        bar.max = 100
        apply(current)
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                apply(progress)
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
