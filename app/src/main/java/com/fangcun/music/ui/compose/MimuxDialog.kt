package com.fangcun.music.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.extra.WindowDialog

/**
 * 通用对话框（0.11.6 起改为 miuix 官方 [WindowDialog]）。
 *
 * 为什么之前不用官方 SuperDialog：播放页/列表页没有 miuix Scaffold，
 * 缺少 MiuixPopupHost，SuperDialog 不会显示。0.8.8 提供了窗口级的
 * [WindowDialog]，不依赖 Scaffold，所以这里可以直接换成官方控件，
 * 标题排版、圆角、遮罩与进出场动画都由 miuix 统一处理。
 *
 * @param message 正文；过长时在弹层内滚动，不会把按钮挤出屏幕
 * @param dismissText 取消按钮文案；传 null 表示只有一个确认按钮
 */
@Composable
fun MimuxDialog(
    title: String,
    message: String,
    confirmText: String,
    dismissText: String? = null,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    WindowDialog(
        show = true,
        title = title,
        onDismissRequest = onDismiss
    ) {
        Column(Modifier.fillMaxWidth()) {
            if (message.isNotBlank()) {
                Text(
                    text = message,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 250.dp)
                        .verticalScroll(rememberScrollState()),
                    style = MimuTheme.body(12.sp, MimuTheme.TextSecondary)
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (dismissText != null) {
                    TextButton(
                        text = dismissText,
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
                TextButton(
                    text = confirmText,
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }
    }
}

/** 菜单项：用于列表行的「更多」操作（改名 / 删除 / 下一首播放等） */
data class MimuxMenuItem(
    val label: String,
    val danger: Boolean = false,
    val onClick: () -> Unit
)

/**
 * MIMUX 操作菜单（0.11.6：官方 [WindowDialog] + 官方 [BasicComponent] 行）。
 * 点任意一项或「取消」关闭，具体业务逻辑由 [MimuxMenuItem.onClick] 负责。
 */
@Composable
fun MimuxMenuDialog(
    title: String,
    items: List<MimuxMenuItem>,
    onDismiss: () -> Unit
) {
    WindowDialog(
        show = true,
        title = title,
        onDismissRequest = onDismiss
    ) {
        Column(Modifier.fillMaxWidth()) {
            items.forEach { item ->
                BasicComponent(
                    modifier = Modifier.fillMaxWidth(),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                    onClick = {
                        onDismiss()
                        item.onClick()
                    }
                ) {
                    Text(
                        text = item.label,
                        style = MimuTheme.body(
                            13.sp,
                            if (item.danger) Color(0xFFE5484D) else MimuTheme.TextPrimary
                        )
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            TextButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            )
        }
    }
}

/**
 * 单行输入对话框（歌单改名等），0.11.6 起改为官方 [WindowDialog]。
 *
 * @param errorText 校验失败时的红字提示；由调用方在 onConfirm 里设置，弹层保持打开
 * @param onValueChange 每次输入回调，方便调用方同步自己的状态（如 renameText）
 */
@Composable
fun MimuxInputDialog(
    title: String,
    message: String,
    initial: String,
    confirmText: String,
    dismissText: String,
    label: String,
    errorText: String? = null,
    onValueChange: ((String) -> Unit)? = null,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    // 不用 remember(initial)：父级每次输入都会更新自己的状态并触发重组，
    // 若把 initial 当 key，输入框状态会被重建，光标会跳。
    var value by remember { mutableStateOf(initial) }

    WindowDialog(
        show = true,
        title = title,
        summary = message.takeIf { it.isNotBlank() },
        onDismissRequest = onDismiss
    ) {
        Column(Modifier.fillMaxWidth()) {
            TextField(
                value = value,
                onValueChange = {
                    value = it
                    onValueChange?.invoke(it)
                },
                modifier = Modifier.fillMaxWidth(),
                label = label,
                singleLine = true
            )
            if (!errorText.isNullOrBlank()) {
                Text(
                    text = errorText,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    style = MimuTheme.body(10.sp, Color(0xFFE5484D))
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(
                    text = dismissText,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                )
                TextButton(
                    text = confirmText,
                    onClick = { onConfirm(value.trim()) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }
    }
}
