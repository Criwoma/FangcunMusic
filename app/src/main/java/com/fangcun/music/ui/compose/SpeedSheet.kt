package com.fangcun.music.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import top.yukonga.miuix.kmp.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.fangcun.music.R
import com.fangcun.music.player.MusicService
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.extra.WindowBottomSheet
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 倍速弹层（Compose 版，0.10.6）。
 *
 * ★ 为什么自己拼而不用 miuix 的 SuperDialog：
 *   0.8.8 的 SuperDialog 依赖 MiuixPopupHost —— 它只由 miuix 的 Scaffold 提供，
 *   而两个播放页都是 Box / Column 直接铺的，没有 Scaffold，放进去不会显示。
 *   所以这里用 Compose 的 Dialog 开窗，里面全部用 miuix 官方控件
 *   （Slider / TextField / TextButton），观感与 SuperDialog 一致。
 *   如果以后播放页外面套了 miuix Scaffold，把 [SpeedSheetBody] 原样塞进
 *   `SuperDialog(title = …, onDismissRequest = …) { }` 即可，内容不用改。
 *
 * ★ 与旧 View 版 SpeedPickerDialog 的行为对齐：
 *   - 范围 0.5×–[MusicService.MAX_NORMAL_SPEED]，滑杆 0.05 一格；
 *   - 滑杆与输入框双向联动：拖滑杆改输入框，输入合法值时大字和滑杆跟着动；
 *   - 「应用」时输入框里的值优先：非法（空 / 不是数字）就用滑杆当前值，
 *     超出范围则夹到边界后应用；
 *   - 「还原 1.0×」直接按 1.0× 应用并关闭。
 *
 * ★ 字体走 [MimuTheme.body]（固定 400 字重），与全 App 一致，
 *   避免目标设备上 500 / 700 字重没有 CJK 字形而显示方块。
 *   调用方须在 `MimuTheme.Wrap { }` 内使用（miuix 控件从 MiuixTheme 取色）。
 *
 * @param current 打开时选中的倍速（取绝对值，倒放时也传正数）
 * @param onDismiss 点遮罩 / 返回键 / 「取消」
 * @param onApply 「应用」或「还原 1.0×」后回调最终倍速（0.5–上限之间）
 */
@Composable
fun SpeedSheet(
    current: Float,
    onDismiss: () -> Unit,
    onApply: (Float) -> Unit
) {
    // 不用平台默认宽度：手表屏本来就窄，默认宽度会把三个按钮挤换行
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        SpeedSheetBody(current = current, onDismiss = onDismiss, onApply = onApply)
    }
}

/**
 * MIMUX 样式：官方 [WindowBottomSheet] 宿主（0.11.6）。
 * 窗口级实现，不依赖 Scaffold 的 MiuixPopupHost，播放页可以直接用。
 */
@Composable
fun MimuxSpeedSheet(
    current: Float,
    onDismiss: () -> Unit,
    onApply: (Float) -> Unit
) {
    WindowBottomSheet(
        show = true,
        title = stringResource(R.string.speed_title),
        onDismissRequest = onDismiss
    ) {
        SpeedSheetBody(
            current = current,
            onDismiss = onDismiss,
            onApply = onApply,
            inSheet = true
        )
    }
}

/** 弹层内容（不含开窗）：经典弹层与官方底部面板共用 */
@Composable
fun SpeedSheetBody(
    current: Float,
    onDismiss: () -> Unit,
    onApply: (Float) -> Unit,
    inSheet: Boolean = false
) {
    var speed by remember { mutableFloatStateOf(snapSpeed(current)) }
    var input by remember { mutableStateOf(formatNumber(speed)) }

    Column(
        modifier = (
            if (inSheet) {
                Modifier.fillMaxWidth()
            } else {
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(MimuTheme.CardSurface)
            }
            ).padding(horizontal = 18.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 底部面板的标题由 WindowBottomSheet 自己画，这里不再重复
        if (!inSheet) {
            Text(
                text = stringResource(R.string.speed_title),
                modifier = Modifier.fillMaxWidth(),
                style = MimuTheme.body(13.sp, MimuTheme.TextSecondary)
            )
        }

        // 大号当前值
        Text(
            text = formatSpeed(speed),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 2.dp),
            style = MimuTheme.body(34.sp, MimuTheme.Primary),
            textAlign = TextAlign.Center
        )

        Slider(
            value = speed,
            onValueChange = { raw ->
                speed = snapSpeed(raw)
                input = formatNumber(speed)
            },
            modifier = Modifier.fillMaxWidth(),
            valueRange = MIN_SPEED..MusicService.MAX_NORMAL_SPEED,
            steps = STEP_COUNT
        )

        TextField(
            value = input,
            onValueChange = { raw ->
                input = sanitizeInput(raw)
                // 输入到合法值时才联动；打字途中的 "1." / "" 等不打断大字和滑杆
                val parsed = input.toFloatOrNull()
                if (parsed != null && !parsed.isNaN() && parsed >= MIN_SPEED &&
                    parsed <= MusicService.MAX_NORMAL_SPEED
                ) {
                    speed = snapSpeed(parsed)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            label = stringResource(R.string.speed_input_label),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
        )

        Text(
            text = stringResource(R.string.speed_range_hint),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 8.dp),
            style = MimuTheme.body(10.sp, MimuTheme.TextSecondary),
            textAlign = TextAlign.Center
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                text = stringResource(R.string.speed_reset),
                onClick = { onApply(1f) },
                modifier = Modifier.weight(1f),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            )
            TextButton(
                text = stringResource(R.string.speed_cancel),
                onClick = onDismiss,
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            )
            TextButton(
                text = stringResource(R.string.speed_apply),
                onClick = {
                    val parsed = input.toFloatOrNull()
                    val target = if (parsed != null && !parsed.isNaN() && parsed > 0f) {
                        parsed.coerceIn(MIN_SPEED, MusicService.MAX_NORMAL_SPEED)
                    } else {
                        speed
                    }
                    onApply(snapSpeed(target))
                },
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            )
        }
    }
}

private const val MIN_SPEED = 0.5f

/** 滑杆格数：0.5 到 4.0 每 0.05 一格，共 70 格，所以 steps = 69。上限改动时这里要跟着改 */
private const val STEP_COUNT = 69

/** 吸附到 0.05 网格并夹进合法范围。用整数格数算，避免浮点误差 */
private fun snapSpeed(raw: Float): Float {
    if (raw.isNaN()) return 1f
    val units = ((raw.coerceIn(MIN_SPEED, MusicService.MAX_NORMAL_SPEED) - MIN_SPEED) / 0.05f)
        .roundToInt()
        .coerceIn(0, STEP_COUNT)
    return (50 + units * 5) / 100f
}

/** 输入框里不带「×」，去掉末尾多余的 0（1.50 → 1.5，1.00 → 1） */
private fun formatNumber(v: Float): String =
    String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')

/** 大号当前值：最多两位小数，整半（x.x0）只显示一位 */
private fun formatSpeed(v: Float): String {
    if (v.isNaN()) return ""
    val hundredths = (v * 100f).roundToInt()
    val text = if (hundredths % 10 == 0) {
        String.format(Locale.US, "%.1f", v)
    } else {
        String.format(Locale.US, "%.2f", v)
    }
    return "$text×"
}

/** 只保留 0–9 和一个小数点 */
private fun sanitizeInput(raw: String): String {
    val cleaned = raw.filter { it in '0'..'9' || it == '.' }
    val dot = cleaned.indexOf('.')
    return if (dot < 0) cleaned else cleaned.substring(0, dot + 1) +
        cleaned.substring(dot + 1).replace(".", "")
}
