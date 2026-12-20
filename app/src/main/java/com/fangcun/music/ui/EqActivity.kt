package com.fangcun.music.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fangcun.music.R
import com.fangcun.music.data.EqPrefs
import com.fangcun.music.player.MusicService
import com.fangcun.music.ui.compose.MimuTheme
import com.fangcun.music.ui.compose.pageBackground
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.extra.SuperSwitch
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 均衡器页（0.11.3）。
 *
 * 页面只负责读写偏好并发指令：真正的 Equalizer 实例挂在 Service 的当前音频会话上，
 * 这里改完立刻下发，切歌后由 Service 重新挂载并按偏好恢复。
 */
class EqActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterAnim()
        setContent {
            MimuTheme.Wrap {
                EqScreen(onBack = { finish() })
            }
        }
    }

    override fun finish() {
        super.finish()
        exitAnim()
    }
}

@Composable
private fun EqScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val c = MiuixTheme.colorScheme

    var enabled by remember { mutableStateOf(EqPrefs.enabled(context)) }
    var levels by remember { mutableStateOf(EqPrefs.levels(context)) }
    var preset by remember { mutableIntStateOf(EqPrefs.preset(context)) }

    Column(
        Modifier
            .fillMaxSize()
            .pageBackground()
    ) {
        SmallTopAppBar(
            title = "均衡器",
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        painter = painterResource(R.drawable.ic_back_arrow),
                        contentDescription = "返回",
                        modifier = Modifier.size(20.dp),
                        tint = c.onBackground
                    )
                }
            }
        )

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp)
        ) {
            Card(Modifier.fillMaxWidth()) {
                SuperSwitch(
                    title = "启用均衡器",
                    summary = if (enabled) "已启用 · 对当前播放立即生效" else "未启用 · 频段设置会保留",
                    checked = enabled,
                    onCheckedChange = { checked ->
                        enabled = checked
                        EqPrefs.setEnabled(context, checked)
                        MusicService.send(context, MusicService.ACTION_EQ_TOGGLE)
                    }
                )
            }

            Spacer(Modifier.height(8.dp))
            SmallTitle(text = "预设")

            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EqPrefs.PRESETS.forEachIndexed { index, item ->
                    val active = preset == index
                    Text(
                        text = item.first,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) MimuTheme.Primary else MimuTheme.CardSurface)
                            .clickable {
                                preset = index
                                levels = item.second.copyOf()
                                EqPrefs.applyPreset(context, index)
                                MusicService.send(context, MusicService.ACTION_EQ_PRESET) {
                                    putExtra(MusicService.EXTRA_EQ_PRESET, index)
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MimuTheme.body(11.sp, if (active) Color.White else MimuTheme.TextSecondary)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            SmallTitle(text = "频段")

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    EqPrefs.BAND_LABELS.forEachIndexed { band, label ->
                        val level = levels.getOrElse(band) { 0 }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = label,
                                modifier = Modifier.width(46.dp),
                                fontSize = 11.sp,
                                color = c.onBackgroundVariant
                            )
                            Slider(
                                value = level.toFloat(),
                                onValueChange = { value ->
                                    val next = value.toInt()
                                        .coerceIn(EqPrefs.MIN_LEVEL, EqPrefs.MAX_LEVEL)
                                    val updated = levels.copyOf()
                                    updated[band] = next
                                    levels = updated
                                    // 手动调过任意一格就回到「自定义」
                                    preset = 0
                                    EqPrefs.setLevel(context, band, next)
                                    MusicService.send(context, MusicService.ACTION_EQ_SET) {
                                        putExtra(MusicService.EXTRA_EQ_BAND, band)
                                        putExtra(MusicService.EXTRA_EQ_LEVEL, next)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                valueRange = EqPrefs.MIN_LEVEL.toFloat()..EqPrefs.MAX_LEVEL.toFloat()
                            )
                            Text(
                                text = formatDb(level),
                                modifier = Modifier.width(44.dp),
                                fontSize = 10.sp,
                                color = c.onBackgroundVariant,
                                textAlign = TextAlign.End
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Card(Modifier.fillMaxWidth()) {
                SuperArrow(
                    title = "重置为平直",
                    summary = "所有频段归零，回到自定义预设",
                    onClick = {
                        EqPrefs.reset(context)
                        levels = IntArray(EqPrefs.BAND_COUNT)
                        preset = 0
                        MusicService.send(context, MusicService.ACTION_EQ_RESET)
                    }
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

/** 毫贝 → dB 文本（0 显示 0dB，其余保留一位小数并带符号） */
private fun formatDb(level: Int): String {
    if (level == 0) return "0 dB"
    val db = level / 100f
    return (if (db > 0) "+" else "") + String.format(java.util.Locale.US, "%.1f", db) + " dB"
}
