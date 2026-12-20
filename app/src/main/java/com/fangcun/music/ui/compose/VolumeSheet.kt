package com.fangcun.music.ui.compose

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.fangcun.music.R
import com.fangcun.music.player.AppVolume
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.SpeakerVolume
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.extra.WindowBottomSheet

/**
 * 应用音量弹层。
 *
 * 0.11.6 拆成两个宿主，内容完全共用 [VolumeSheetBody]：
 * - [VolumeSheet]：经典居中弹层，iPod / Cover Flow 样式继续用，保持各自风格；
 * - [MimuxVolumeSheet]：MIMUX 样式改用 miuix 官方 [WindowBottomSheet]（窗口级，
 *   不依赖 Scaffold 的 MiuixPopupHost），底部上滑面板 + 官方滑杆。
 *
 * 滑杆是应用音量（0–100，叠加在系统音量之上），按设置里的「细度」吸附；
 * 拖动即落盘并下发 [MusicService.ACTION_SET_VOLUME]，「完成」只负责关窗。
 */
@Composable
fun VolumeSheet(onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        VolumeSheetBody(onDismiss = onDismiss, inSheet = false)
    }
}

/** MIMUX 样式：官方 WindowBottomSheet 宿主 */
@Composable
fun MimuxVolumeSheet(onDismiss: () -> Unit) {
    WindowBottomSheet(
        show = true,
        title = stringResource(R.string.volume_dialog_title),
        onDismissRequest = onDismiss
    ) {
        VolumeSheetBody(onDismiss = onDismiss, inSheet = true)
    }
}

@Composable
private fun VolumeSheetBody(onDismiss: () -> Unit, inSheet: Boolean) {
    val context = LocalContext.current
    val step = remember { AppVolume.step(context).coerceIn(1, 10) }
    val initial = AppVolume.level(context)
    var percent by remember { mutableFloatStateOf(initial.toFloat()) }
    var applied by remember { mutableIntStateOf(initial) }

    fun applyValue(raw: Float) {
        val snapped = snapPercent(raw.roundToInt(), step)
        percent = snapped.toFloat()
        if (snapped == applied) return
        applied = snapped
        AppVolume.setLevel(context, snapped)
        MusicService.send(context, MusicService.ACTION_SET_VOLUME) {
            putExtra(MusicService.EXTRA_VOLUME_LEVEL, snapped)
        }
    }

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
                text = stringResource(R.string.volume_dialog_title),
                modifier = Modifier.fillMaxWidth(),
                style = MimuTheme.body(13.sp, MimuTheme.TextSecondary)
            )
        }

        Text(
            text = "${percent.roundToInt()}%",
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 2.dp),
            style = MimuTheme.body(34.sp, MimuTheme.Primary),
            textAlign = TextAlign.Center
        )

        Slider(
            value = percent,
            onValueChange = { applyValue(it) },
            modifier = Modifier.fillMaxWidth(),
            valueRange = 0f..100f
        )

        val hint = buildString {
            append(context.getString(R.string.volume_step_fmt, step))
            if (!SpeakerVolume.isGuardEnabled(context)) {
                append(" · ").append(context.getString(R.string.volume_guard_off))
            } else if (percent.roundToInt() > SpeakerVolume.SAFE_PERCENT) {
                append(" · ").append(
                    context.getString(
                        R.string.volume_guard_hint_fmt,
                        SpeakerVolume.SAFE_PERCENT
                    )
                )
            }
        }
        Text(
            text = hint,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = 8.dp),
            style = MimuTheme.body(10.sp, MimuTheme.TextSecondary),
            textAlign = TextAlign.Center
        )

        TextButton(
            text = stringResource(R.string.volume_done),
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.textButtonColorsPrimary(),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
        )
    }
}

/** 按细度吸附到最近一档；接近 100% 时一定允许拉满 */
private fun snapPercent(value: Int, step: Int): Int {
    val raw = ((value + step / 2) / step) * step
    return if (raw >= 100 - step / 2) 100 else raw.coerceIn(0, 100)
}

/**
 * 倒放防呆：应用音量为 0 时打开倒放，用户只会觉得「倒放坏了」。
 * 返回 true 表示已经给出提示、调用方应中止本次操作。
 */
fun warnIfMuted(context: Context): Boolean {
    if (AppVolume.level(context) > 0) return false
    Toast.makeText(
        context,
        "应用音量为 0，倒放会没有声音；请先在音量面板调高",
        Toast.LENGTH_LONG
    ).show()
    return true
}
