package com.fangcun.music.ui.compose

import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed

/**
 * 统一的视觉零件（0.11.2）。
 *
 * 只放「全站共用、且需要保持一致」的小东西，避免各页面各写一份导致观感漂移。
 */

/**
 * 页面级背景：柔和垂直渐变，替代各页面裸写的 `background(c.background)`。
 *
 * 所有页面共用同一条渐变，页面之间切换时背景不会有色差跳变。
 * 注意只用于**整页容器**；卡片、迷你条等内部元素仍用实色，否则会显得脏。
 */
fun Modifier.pageBackground(): Modifier = composed {
    background(MimuTheme.PageGradient)
}
