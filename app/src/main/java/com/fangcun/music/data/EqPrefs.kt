package com.fangcun.music.data

import android.content.Context

/**
 * 均衡器偏好（0.11.3）。
 *
 * 为什么落盘而不是放在 Service 内存里：界面要在 Service 没在跑的时候也能显示当前设置，
 * 而且切歌会重建 MediaPlayer、音频会话跟着变，EQ 状态必须能跨会话恢复。
 * 频段固定按 5 段存（与绝大多数设备的 Equalizer 频段数一致），
 * 实际下发时按设备真实频段数截断，多余的忽略。
 */
object EqPrefs {

    private const val PREFS_NAME = "player_prefs"
    private const val KEY_ENABLED = "eq_enabled"
    private const val KEY_BANDS = "eq_bands"     // 逗号分隔的毫贝值
    private const val KEY_PRESET = "eq_preset"   // 预设序号；0 = 自定义

    /** 频段数：与内置预设表长度一致 */
    const val BAND_COUNT = 5

    /** 电平范围（毫贝），与 Android Equalizer 的常见量程一致 */
    const val MIN_LEVEL = -1500
    const val MAX_LEVEL = 1500

    /** 频段标签：设备中心频率会略有差异，这里用通用近似值 */
    val BAND_LABELS = arrayOf("60Hz", "230Hz", "910Hz", "3.6k", "14k")

    /** 内置预设：名称 + 5 段电平（毫贝） */
    val PRESETS: List<Pair<String, IntArray>> = listOf(
        "自定义" to intArrayOf(0, 0, 0, 0, 0),
        "流行" to intArrayOf(300, 0, -200, 300, 500),
        "摇滚" to intArrayOf(500, 200, -300, 300, 500),
        "爵士" to intArrayOf(300, 100, -200, 200, 400),
        "古典" to intArrayOf(400, 200, -200, 200, 400),
        "人声" to intArrayOf(-200, 100, 400, 300, 0),
        "重低音" to intArrayOf(700, 400, 0, -100, 200)
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, value).apply()
    }

    fun preset(context: Context): Int = prefs(context).getInt(KEY_PRESET, 0)

    fun setPreset(context: Context, index: Int) {
        prefs(context).edit().putInt(KEY_PRESET, index).apply()
    }

    /** 各频段电平（毫贝）；长度恒为 [BAND_COUNT]，缺失或非法值按 0 处理 */
    fun levels(context: Context): IntArray {
        val out = IntArray(BAND_COUNT)
        val raw = prefs(context).getString(KEY_BANDS, null)
        if (raw.isNullOrBlank()) return out
        val parts = raw.split(",")
        for (i in 0 until BAND_COUNT) {
            out[i] = parts.getOrNull(i)?.trim()?.toIntOrNull()?.coerceIn(MIN_LEVEL, MAX_LEVEL) ?: 0
        }
        return out
    }

    fun setLevels(context: Context, levels: IntArray) {
        val normalized = IntArray(BAND_COUNT) { i ->
            levels.getOrNull(i)?.coerceIn(MIN_LEVEL, MAX_LEVEL) ?: 0
        }
        prefs(context).edit().putString(KEY_BANDS, normalized.joinToString(",")).apply()
    }

    /** 手动调某一格：写入后回到「自定义」预设 */
    fun setLevel(context: Context, band: Int, level: Int) {
        if (band !in 0 until BAND_COUNT) return
        val current = levels(context)
        current[band] = level.coerceIn(MIN_LEVEL, MAX_LEVEL)
        setLevels(context, current)
        setPreset(context, 0)
    }

    fun applyPreset(context: Context, index: Int) {
        val target = PRESETS.getOrNull(index) ?: return
        setLevels(context, target.second)
        setPreset(context, index)
    }

    /** 全部归零并回到「自定义」 */
    fun reset(context: Context) {
        setLevels(context, IntArray(BAND_COUNT))
        setPreset(context, 0)
    }
}
