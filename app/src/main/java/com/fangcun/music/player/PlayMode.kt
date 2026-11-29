package com.fangcun.music.player

import androidx.annotation.StringRes
import com.fangcun.music.R

/**
 * 播放模式：顺序播放 / 列表循环 / 单曲循环 / 随机播放。
 * 默认列表循环，与历史版本行为一致；持久化（SharedPreferences）由 MusicService 负责。
 */
enum class PlayMode {
    ORDER,   // 顺序播放：播完列表最后一首即停止
    LOOP,    // 列表循环：播完回到第一首
    ONE,     // 单曲循环：当前曲目结束后重播
    SHUFFLE  // 随机播放：下一首从列表中随机挑选
    ;

    /** 切换到下一种模式（播放页模式按钮按此顺序循环切换） */
    fun next(): PlayMode = entries[(ordinal + 1) % entries.size]

    /** 模式按钮上显示的文案 */
    @StringRes
    fun labelRes(): Int = when (this) {
        ORDER -> R.string.repeat_order
        LOOP -> R.string.repeat_all
        ONE -> R.string.repeat_one
        SHUFFLE -> R.string.repeat_shuffle
    }

    companion object {
        /** 从持久化的名称恢复模式；非法或缺失时回退为列表循环 */
        fun fromName(name: String?): PlayMode =
            entries.firstOrNull { it.name == name } ?: LOOP
    }
}
