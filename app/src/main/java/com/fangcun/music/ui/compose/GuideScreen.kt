package com.fangcun.music.ui.compose

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fangcun.music.R
import com.fangcun.music.ui.ThemeManager
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs

/**
 * 激活向导（Compose + MIMUX 重写）。
 *
 * 四步，一条主线：认识应用 → 授权与音量 → 选播放器样式 → 学会手势与入口。
 *
 * ★ 删掉的过时内容（0.10.5 前后的历史包袱）：
 *   - 「全局风格」选择（global_skin / MD3 / MIMUX 二选一）：全应用已固定 MIMUX，
 *     再让用户选一套不存在的风格只会误导；
 *   - 「完全遵循 WMD3」的说法与「更多菜单里换样式」的旧路径：WMD3 整页已下线。
 *
 * ★ 交互：
 *   - 横向滑动（HorizontalPager）或底部「上一步 / 下一步」切换；
 *   - 页码点 + 页面横向位移时按偏移淡入淡出；
 *   - 返回键 = 上一步，第一步返回视为完成（不把人卡在向导里）。
 *
 * ★ 触控：所有可点元素 ≥ 48dp（底部按钮 48dp，样式选项 56dp，跳过 48dp）。
 *
 * @param initialStyle 当前播放器样式（ThemeManager.getPlayerStyle），用于预选
 * @param onStyleChange 样式被选中时回调，由 Activity 立即写入 ThemeManager
 * @param onFinish 最后一步「开始使用」或返回第一步时回调（写 guide_done）
 * @param onSkip 顶部「跳过」回调（同样写 guide_done，不打断新用户）
 */
@Composable
fun GuideScreen(
    initialStyle: Int,
    onStyleChange: (Int) -> Unit,
    onFinish: () -> Unit,
    onSkip: () -> Unit
) {
    val c = MiuixTheme.colorScheme
    val pageCount = 4
    val pagerState = rememberPagerState(pageCount = { pageCount })
    val scope = rememberCoroutineScope()

    // 历史偏好值 0 / 1（ARC / WMD3）一律归到 MIMUX，与设置页的归一化保持一致
    var style by remember { mutableIntStateOf(normalizeStyle(initialStyle)) }

    fun goTo(page: Int) {
        val target = page.coerceIn(0, pageCount - 1)
        if (target != pagerState.currentPage) {
            scope.launch { pagerState.animateScrollToPage(target) }
        }
    }

    BackHandler {
        if (pagerState.currentPage > 0) goTo(pagerState.currentPage - 1) else onFinish()
    }

    Column(
        Modifier
            .fillMaxSize()
            .pageBackground()
            .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 6.dp)
    ) {
        // ── 顶部：跳过（左）+ 步骤计数（右）──
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .height(48.dp)
                    .widthIn(min = 56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onSkip)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.g2_skip),
                    fontSize = 12.sp,
                    color = c.onBackgroundVariant
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = stringResource(R.string.g2_step_counter, pagerState.currentPage + 1, pageCount),
                fontSize = 11.sp,
                color = c.onBackgroundVariant
            )
        }

        // ── 步骤区：横向滑动 + 按偏移淡入 ──
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) { page ->
            val offset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
            val alpha = (1f - abs(offset) * 0.75f).coerceIn(0f, 1f)
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { this.alpha = alpha }
            ) {
                when (page) {
                    0 -> WelcomePage()
                    1 -> PermissionPage()
                    2 -> StylePage(
                        style = style,
                        onSelect = { picked ->
                            style = picked
                            onStyleChange(picked)
                        }
                    )
                    else -> GesturePage()
                }
            }
        }

        // ── 进度点 ──
        Row(
            Modifier
                .fillMaxWidth()
                .height(26.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(pageCount) { index ->
                val active = index == pagerState.currentPage
                val dotWidth by animateDpAsState(
                    targetValue = if (active) 16.dp else 6.dp,
                    animationSpec = tween(180),
                    label = "dotWidth"
                )
                Box(
                    Modifier
                        .padding(horizontal = 3.dp)
                        .height(6.dp)
                        .width(dotWidth)
                        .clip(CircleShape)
                        .background(if (active) c.primary else c.onBackgroundVariant.copy(alpha = 0.28f))
                )
            }
        }

        // ── 底部：上一步 / 下一步 ──
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val canBack = pagerState.currentPage > 0
            Box(
                Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.secondaryContainer.copy(alpha = if (canBack) 1f else 0.45f))
                    .clickable(enabled = canBack) { goTo(pagerState.currentPage - 1) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.g2_prev),
                    fontSize = 13.sp,
                    color = if (canBack) c.onBackground else c.onBackgroundVariant.copy(alpha = 0.5f)
                )
            }

            Button(
                onClick = {
                    if (pagerState.currentPage < pageCount - 1) {
                        goTo(pagerState.currentPage + 1)
                    } else {
                        onFinish()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text(
                    text = stringResource(
                        if (pagerState.currentPage < pageCount - 1) R.string.g2_next else R.string.g2_start
                    ),
                    fontSize = 13.sp,
                    color = c.onPrimary
                )
            }
        }
    }
}

// ── 第 1 步：欢迎 ───────────────────────────────────────────────────────────

@Composable
private fun WelcomePage() {
    val c = MiuixTheme.colorScheme

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(c.primary.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_music_note),
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                tint = c.primary
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.g2_welcome_title),
            fontSize = 24.sp,
            color = c.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.g2_welcome_body),
            fontSize = 13.sp,
            color = c.onBackgroundVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(c.secondaryContainer.copy(alpha = 0.7f))
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Text(
                text = stringResource(R.string.g2_welcome_hint),
                fontSize = 10.5.sp,
                color = c.onBackgroundVariant
            )
        }
    }
}

// ── 第 2 步：权限与音量 ─────────────────────────────────────────────────────

@Composable
private fun PermissionPage() {
    PageColumn {
        PageTitle(
            title = stringResource(R.string.g2_perms_title),
            body = stringResource(R.string.g2_perms_body)
        )
        Spacer(Modifier.height(10.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 2.dp)) {
                InfoRow(
                    title = stringResource(R.string.g2_perm_audio_title),
                    desc = stringResource(R.string.g2_perm_audio_desc)
                )
                CardDivider()
                InfoRow(
                    title = stringResource(R.string.g2_volume_guard_title),
                    desc = stringResource(R.string.g2_volume_guard_desc)
                )
            }
        }
    }
}

// ── 第 3 步：播放器样式 ─────────────────────────────────────────────────────

@Composable
private fun StylePage(style: Int, onSelect: (Int) -> Unit) {
    PageColumn {
        PageTitle(
            title = stringResource(R.string.g2_style_title),
            body = stringResource(R.string.g2_style_body)
        )
        Spacer(Modifier.height(10.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 2.dp)) {
                StyleOption(
                    title = stringResource(R.string.g2_style_mimux),
                    desc = stringResource(R.string.g2_style_mimux_desc),
                    selected = style == ThemeManager.STYLE_MIMUX,
                    onClick = { onSelect(ThemeManager.STYLE_MIMUX) }
                )
                CardDivider()
                StyleOption(
                    title = stringResource(R.string.g2_style_ipod),
                    desc = stringResource(R.string.g2_style_ipod_desc),
                    selected = style == ThemeManager.STYLE_IPOD,
                    onClick = { onSelect(ThemeManager.STYLE_IPOD) }
                )
                CardDivider()
                StyleOption(
                    title = stringResource(R.string.g2_style_coverflow),
                    desc = stringResource(R.string.g2_style_coverflow_desc),
                    selected = style == ThemeManager.STYLE_COVERFLOW,
                    onClick = { onSelect(ThemeManager.STYLE_COVERFLOW) }
                )
            }
        }
    }
}

/** 样式选项：整行可点（≥56dp），右侧为描边圆点 + 选中实心点 */
@Composable
private fun StyleOption(
    title: String,
    desc: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val c = MiuixTheme.colorScheme

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                color = if (selected) c.primary else c.onBackground
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = desc,
                fontSize = 10.5.sp,
                color = c.onBackgroundVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        Canvas(Modifier.size(18.dp)) {
            val r = size.minDimension / 2f
            drawCircle(
                color = if (selected) c.primary else c.onBackgroundVariant.copy(alpha = 0.35f),
                radius = r - 0.75.dp.toPx(),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx())
            )
            if (selected) {
                drawCircle(color = c.primary, radius = r * 0.5f)
            }
        }
    }
}

// ── 第 4 步：手势与入口 ─────────────────────────────────────────────────────

@Composable
private fun GesturePage() {
    PageColumn {
        PageTitle(
            title = stringResource(R.string.g2_gesture_title),
            body = stringResource(R.string.g2_gesture_body)
        )
        Spacer(Modifier.height(10.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 2.dp)) {
                TipRow(
                    iconRes = R.drawable.ic_lyrics,
                    title = stringResource(R.string.g2_tip_lyrics_title),
                    desc = stringResource(R.string.g2_tip_lyrics_desc)
                )
                TipRow(
                    iconRes = R.drawable.ic_more_vert,
                    title = stringResource(R.string.g2_tip_volume_title),
                    desc = stringResource(R.string.g2_tip_volume_desc)
                )
                TipRow(
                    iconRes = R.drawable.ic_style,
                    title = stringResource(R.string.g2_tip_ipod_title),
                    desc = stringResource(R.string.g2_tip_ipod_desc)
                )
                TipRow(
                    iconRes = R.drawable.ic_settings,
                    title = stringResource(R.string.g2_tip_settings_title),
                    desc = stringResource(R.string.g2_tip_settings_desc),
                    divider = false
                )
            }
        }
    }
}

/** 每条提示：图标 + 两行文字，行高 ≥52dp（非必点，但留足视觉呼吸） */
@Composable
private fun TipRow(
    iconRes: Int,
    title: String,
    desc: String,
    divider: Boolean = true
) {
    val c = MiuixTheme.colorScheme

    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.primary.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = c.primary
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(text = title, fontSize = 13.sp, color = c.onBackground)
                Spacer(Modifier.height(1.dp))
                Text(text = desc, fontSize = 10.5.sp, color = c.onBackgroundVariant)
            }
        }
        if (divider) CardDivider()
    }
}

// ── 公共零件 ───────────────────────────────────────────────────────────────

@Composable
private fun PageColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 2.dp, vertical = 2.dp),
        content = content
    )
}

@Composable
private fun PageTitle(title: String, body: String) {
    val c = MiuixTheme.colorScheme

    Column(Modifier.fillMaxWidth()) {
        Text(text = title, fontSize = 18.sp, color = c.onBackground)
        Spacer(Modifier.height(4.dp))
        Text(text = body, fontSize = 11.5.sp, color = c.onBackgroundVariant)
    }
}

/** 卡片内行间隔线：浅一档，不抢视线 */
@Composable
private fun CardDivider() {
    val c = MiuixTheme.colorScheme

    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp)
            .height(1.dp)
            .background(c.onBackgroundVariant.copy(alpha = 0.10f))
    )
}

/** 普通说明行（无图标） */
@Composable
private fun InfoRow(title: String, desc: String) {
    val c = MiuixTheme.colorScheme

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(c.primary)
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(text = title, fontSize = 13.sp, color = c.onBackground)
            Spacer(Modifier.height(1.dp))
            Text(text = desc, fontSize = 10.5.sp, color = c.onBackgroundVariant)
        }
    }
}

/** 历史值归一化：0（ARC）/ 1（WMD3）都已下线，统一回 MIMUX；iPod / Cover Flow 原样保留 */
private fun normalizeStyle(style: Int): Int = when (style) {
    ThemeManager.STYLE_IPOD -> ThemeManager.STYLE_IPOD
    ThemeManager.STYLE_COVERFLOW -> ThemeManager.STYLE_COVERFLOW
    else -> ThemeManager.STYLE_MIMUX
}
