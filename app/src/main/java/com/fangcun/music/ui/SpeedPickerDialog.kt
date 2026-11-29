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
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 倍速弹层（0.10.6 重写）。
 *
 * 三轮实测后的最终形态：
 * - **上限 4×**：这块表的播放引擎在 5× 及以上会失效（用户实测），所以 5× 以上直接去掉；
 *   4× 以内是真实出声的变速，没有静音快进这种假功能。
 * - **滑杆 + 输入框同时可用**：滑杆快，输入精确（1.25 这种值拖不准）。
 * - **还原 1.0×**：听播客/有声书临时拉快后一键回原速。
 * - 主题必须用完整 MIMUX AlertDialog（overlay 会在 inflate 按钮时崩，见交接指南 2.8）。
 */
object SpeedPickerDialog {

    /** 0.5×–4×，滑杆 140 格（0.025 一格），显示时按 0.05 取整 */
    private const val MIN_SPEED = 0.5f
    private const val SLIDER_MAX = 140

    fun show(activity: Activity, current: Float, onPick: (Float) -> Unit) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_speed, null, false)
        val valueText = view.findViewById<TextView>(R.id.speed_value)
        val bar = view.findViewById<SeekBar>(R.id.speed_bar)
        val input = view.findViewById<EditText>(R.id.speed_input)
        val hint = view.findViewById<TextView>(R.id.speed_hint)

        val picked = floatArrayOf(current.coerceIn(MIN_SPEED, MusicService.MAX_NORMAL_SPEED))

        // 把 0.5–4 映射到 0–140
        fun toProgress(v: Float): Int =
            (((v - MIN_SPEED) / (MusicService.MAX_NORMAL_SPEED - MIN_SPEED)) * SLIDER_MAX)
                .roundToInt().coerceIn(0, SLIDER_MAX)

        fun toSpeed(progress: Int): Float =
            (MIN_SPEED + progress / SLIDER_MAX.toFloat() * (MusicService.MAX_NORMAL_SPEED - MIN_SPEED))
                .let { (it * 20f).roundToInt() / 20f }
                .coerceIn(MIN_SPEED, MusicService.MAX_NORMAL_SPEED)

        val render = { raw: Float ->
            picked[0] = ((raw.coerceIn(MIN_SPEED, MusicService.MAX_NORMAL_SPEED)) * 20f).roundToInt() / 20f
            valueText.text = format(picked[0])
            val p = toProgress(picked[0])
            if (bar.progress != p) bar.progress = p
            if (!input.hasFocus()) input.setText(trimNumber(picked[0]))
        }

        bar.max = SLIDER_MAX
        input.visibility = View.VISIBLE
        hint.text = "拖动或直接输入 0.5 – 4×"
        render(picked[0])

        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                picked[0] = toSpeed(progress)
                valueText.text = format(picked[0])
                input.setText(trimNumber(picked[0]))
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        val commitInput = {
            val parsed = input.text.toString().trim().toFloatOrNull()
            if (parsed == null || parsed.isNaN() || parsed <= 0f) {
                render(picked[0])
            } else {
                val clamped = parsed.coerceIn(MIN_SPEED, MusicService.MAX_NORMAL_SPEED)
                if (clamped != parsed) {
                    android.widget.Toast.makeText(
                        activity,
                        "倍速范围 0.5 – 4×，已按 ${format(clamped)} 应用",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
                render(clamped)
            }
        }
        input.setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) commitInput() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                commitInput()
                true
            } else false
        }

        AlertDialog.Builder(activity, R.style.Theme_WatchMusic_Mimux_AlertDialog)
            .setTitle("倍速")
            .setView(view)
            .setPositiveButton("应用") { _, _ ->
                commitInput()
                onPick(picked[0])
            }
            .setNeutralButton("还原 1.0×") { _, _ -> onPick(1.0f) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun format(v: Float): String = String.format(Locale.US, "%.2f×", v)

    /** 输入框里不带「×」，去掉末尾多余的 0（1.50 → 1.5） */
    private fun trimNumber(v: Float): String =
        String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
}
