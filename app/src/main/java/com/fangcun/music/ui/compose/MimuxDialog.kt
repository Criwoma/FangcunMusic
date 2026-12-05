package com.fangcun.music.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField

/**
 * 通用 MIMUX 对话框（0.10.8）。
 *
 * 背景：项目里还剩几处 `AlertDialog.Builder`（删除确认 / 清空队列 / 回收站 /
 * 字体删除 / 更新说明 / 许可说明）。它们虽然套了 MIMUX 主题，
 * 但内部仍是系统对话框排版与系统按钮。这里用 Compose Dialog + miuix 控件统一，
 * 与 [SpeedSheet] / [VolumeSheet] 同一套卡片、圆角与按钮语言。
 *
 * 为什么不用 miuix SuperDialog：播放页/列表页没有 miuix Scaffold，缺少
 * MiuixPopupHost，SuperDialog 不会显示（交接指南与 SpeedSheet 注释里已记录）。
 *
 * @param message 正文；过长时在卡片内滚动，不会把按钮挤出屏幕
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
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(MimuTheme.CardSurface)
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Text(
                text = title,
                modifier = Modifier.fillMaxWidth(),
                style = MimuTheme.body(16.sp, MimuTheme.TextPrimary),
                textAlign = TextAlign.Center
            )

            if (message.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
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
 * MIMUX 操作菜单（替代 Material3 AlertDialog 拼的列表菜单）。
 * 点任意一项或「取消」关闭，具体业务逻辑由 [MimuxMenuItem.onClick] 负责。
 */
@Composable
fun MimuxMenuDialog(
    title: String,
    items: List<MimuxMenuItem>,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(MimuTheme.CardSurface)
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            Text(
                text = title,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                style = MimuTheme.body(15.sp, MimuTheme.TextPrimary),
                textAlign = TextAlign.Center
            )
            for (item in items) {
                Text(
                    text = item.label,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            onDismiss()
                            item.onClick()
                        }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    style = MimuTheme.body(
                        13.sp,
                        if (item.danger) Color(0xFFE5484D) else MimuTheme.TextPrimary
                    )
                )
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
 * 单行输入对话框（歌单改名等）。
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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(MimuTheme.CardSurface)
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Text(
                text = title,
                modifier = Modifier.fillMaxWidth(),
                style = MimuTheme.body(16.sp, MimuTheme.TextPrimary),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = message,
                modifier = Modifier.fillMaxWidth(),
                style = MimuTheme.body(11.sp, MimuTheme.TextSecondary)
            )
            Spacer(Modifier.height(8.dp))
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
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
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
