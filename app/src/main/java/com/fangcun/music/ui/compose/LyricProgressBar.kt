package com.fangcun.music.ui.compose

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 歌词加载进度条（0.10.8）。
 *
 * 三家在线歌词源依次尝试时可能等几秒，进度条给用户「还在获取」的明确反馈，
 * 避免歌词区一片空白被误认为「没有歌词」。用动画原语实现，不引入额外依赖。
 */
@Composable
fun LyricProgressBar(
    modifier: Modifier = Modifier,
    color: Color = MimuTheme.Primary,
    trackColor: Color = Color(0xFFE3E7EE)
) {
    val transition = rememberInfiniteTransition(label = "lyricProgress")
    val progress by transition.animateFloat(
        initialValue = 0.06f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "lyricProgressValue"
    )
    Box(
        modifier
            .width(120.dp)
            .height(3.dp)
            .clip(CircleShape)
            .background(trackColor)
    ) {
        Box(
            Modifier
                .width(120.dp * progress)
                .height(3.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
}
