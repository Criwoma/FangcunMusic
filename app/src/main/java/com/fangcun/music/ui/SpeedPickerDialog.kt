package com.fangcun.music.ui

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.fangcun.music.R
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlaybackPrefs
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 倍速选择弹层（0.10.5 新增）。
 *
 * ★ 为什么不再用「点一下切一档」：
 *   用户要在 0.5×–8× 之间自由取值，档位循环既慢又选不准。这里改成滑杆。
 *
 * ★ 实验性 200×：
 *   200 的长度上用滑杆根本没法精确划，所以开关打开后**隐藏滑杆、换成数字输入框**
 *   （上限 200）。开关在「设置 → 实验性」里，默认关闭。
 *
 * ★ 对话框主题：必须用完整主题 Theme.WatchMusic.Mimux.AlertDialog。
 *   曾经把 ThemeOverlay 当基础主题，show() 时 inflate 按钮直接崩（见交接指南 2.8）。
 */
object SpeedPickerDialog {

    fun show(activity: Activity, current: Float, onPick: (Float) -> Unit) {
        // >8× 静音快进已停用：只保留滑杆（0.5–8×，真实出声）
        val turbo = false
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_speed, null, false)
        val valueText = view.findViewById<TextView>(R.id.speed_value)
        val bar = view.findViewById<SeekBar>(R.id.speed_bar)
        val input = view.findViewById<EditText>(R.id.speed_input)
        val hint = view.findViewById<TextView>(R.id.speed_hint)

        val picked = floatArrayOf(current.coerceIn(0.5f, if (turbo) 200f else 8f))

        if (turbo) {
            bar.visibility = View.GONE
            input.visibility = View.VISIBLE
            input.setText(trimNumber(picked[0]))
            input.setSelection(input.text.length)
            hint.text = "实验性 60×：直接输入 0.5 – 60"
            valueText.text = format(picked[0])
            input.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    parse(input.text.toString())?.let {
                        picked[0] = it
                        valueText.text = format(it)
                    }
                    true
                } else false
            }
        } else {
            bar.visibility = View.VISIBLE
            input.visibility = View.GONE
            hint.text = "0.5× – 8×，拖动选择"
            bar.max = 150
            bar.progress = (((picked[0] - 0.5f) / 7.5f) * 150f).roundToInt().coerceIn(0, 150)
            valueText.text = format(picked[0])
            bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val v = 0.5f + progress / 150f * 7.5f
                    // 0.05 步进取整，避免出现 3.2837× 这种数字
                    picked[0] = (v * 20f).roundToInt() / 20f
                    valueText.text = format(picked[0])
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }

        AlertDialog.Builder(activity, R.style.Theme_WatchMusic_Mimux_AlertDialog)
            .setTitle(if (turbo) "倍速（最高 60×）" else "倍速")
            .setView(view)
            .setPositiveButton("应用") { _, _ ->
                if (turbo) {
                    val typed = parse(input.text.toString())
                    if (typed == null) {
                        android.widget.Toast.makeText(activity, "请输入 0.5 – 200 之间的数字", android.widget.Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    picked[0] = typed
                }
                onPick(picked[0])
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 解析输入并夹到 0.5 – 200；非法返回 null */
    private fun parse(text: String): Float? {
        val v = text.trim().toFloatOrNull() ?: return null
        if (v.isNaN() || v <= 0f) return null
        return v.coerceIn(0.5f, MusicService.MAX_TURBO_SPEED)
    }

    private fun format(v: Float): String = String.format(Locale.US, "%.2f×", v)

    private fun trimNumber(v: Float): String {
        val s = String.format(Locale.US, "%.2f", v)
        return s.trimEnd('0').trimEnd('.')
    }
}
