package com.fangcun.music.ui.compose

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import top.yukonga.miuix.kmp.extra.SuperArrow

/**
 * MIMUX 下拉选择行（0.10.5 新增）。
 *
 * ★ 为什么自己写而不用 miuix 的 SuperDropdown：
 *   0.8.8 的 SuperDropdown 参数表依赖内部 DropdownDefaults / 内联类，源码在离线环境
 *   拿不到；自己用「官方 SuperArrow 行 + Dialog 列表」拼，观感一致、行为完全可控，
 *   也不怕后续升级 miuix 时参数变化。
 *
 * ★ 交互：点行 → 弹层从中心轻微放大淡入 → 选中即回写并关闭；再点遮罩/返回键取消。
 *   选项行高 44dp，满足手表上 40dp+ 的触控要求。
 */
@Composable
fun MimuxDropdownRow(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    var open by remember { mutableStateOf(false) }

    // 收起时仍渲染行本体，避免弹层出现/消失时背后的列表跳动
    SuperArrow(
        title = title,
        summary = options.getOrNull(selectedIndex) ?: "",
        onClick = { open = true }
    )

    if (open) {
        DropdownDialog(
            title = title,
            options = options,
            selectedIndex = selectedIndex,
            onSelect = { index ->
                onSelect(index)
                open = false
            },
            onDismiss = { open = false }
        )
    }
}

@Composable
private fun DropdownDialog(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        val scale by animateFloatAsState(
            targetValue = if (shown) 1f else 0.92f,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
            label = "dropdownScale"
        )
        val alpha by animateFloatAsState(
            targetValue = if (shown) 1f else 0f,
            animationSpec = tween(150),
            label = "dropdownAlpha"
        )

        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                }
                .clip(RoundedCornerShape(22.dp))
                .background(Color.White)
                .padding(vertical = 6.dp)
        ) {
            Text(
                text = title,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 2.dp),
                style = MimuTheme.body(11.sp, MimuTheme.TextSecondary)
            )
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(index) }
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        modifier = Modifier.weight(1f),
                        style = MimuTheme.body(
                            15.sp,
                            if (selected) MimuTheme.Primary else MimuTheme.TextPrimary
                        )
                    )
                    if (selected) CheckMark()
                }
                if (index != options.lastIndex) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Color(0x12000000))
                    )
                }
            }
        }
    }
}

/** 选中标记：两笔手绘勾，不依赖 material-icons 依赖 */
@Composable
private fun CheckMark() {
    Canvas(Modifier.size(16.dp)) {
        val w = size.width
        val stroke = 2.2.dp.toPx()
        drawLine(
            color = MimuTheme.Primary,
            start = Offset(w * 0.16f, w * 0.52f),
            end = Offset(w * 0.42f, w * 0.78f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = MimuTheme.Primary,
            start = Offset(w * 0.42f, w * 0.78f),
            end = Offset(w * 0.86f, w * 0.24f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}
