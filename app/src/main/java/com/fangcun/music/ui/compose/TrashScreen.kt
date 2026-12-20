package com.fangcun.music.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fangcun.music.R
import com.fangcun.music.data.TrashManager
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 回收站（0.10.3 · 改为 MIMUX 官方控件）。
 *
 * 修复的真实问题：原页面是「完全遵循 WMD3」时代的 View 布局，而它没有自己的
 * Activity 主题、继承的是应用级主题，进入瞬间窗口背景是未覆盖的深色 ——
 * 用户看到的就是「黑屏一下，然后跳进一个老旧的 WMD3 设置界面」。
 * 现在整页换成 Compose + miuix，进页面即 MIMUX 浅色底，不再闪黑。
 */
@Composable
fun TrashScreen(
    items: List<TrashManager.TrashItem>,
    onBack: () -> Unit,
    onRestore: (TrashManager.TrashItem) -> Unit,
    onDeleteForever: (TrashManager.TrashItem) -> Unit
) {
    val c = MiuixTheme.colorScheme

    Column(
        Modifier
            .fillMaxSize()
            .pageBackground()
    ) {
        SmallTopAppBar(
            title = "回收站",
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        painterResource(R.drawable.ic_back_arrow),
                        contentDescription = "返回",
                        modifier = Modifier.size(20.dp),
                        tint = c.onBackground
                    )
                }
            }
        )

        if (items.isEmpty()) {
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    painterResource(R.drawable.ic_music_note),
                    contentDescription = null,
                    modifier = Modifier.size(38.dp),
                    tint = c.onBackgroundVariant.copy(alpha = 0.5f)
                )
                Spacer(Modifier.width(8.dp))
                Text("回收站是空的", fontSize = 13.sp, color = c.onBackgroundVariant)
            }
            return@Column
        }

        SmallTitle(text = "已删除（${items.size}）")
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)
        ) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    items.forEach { item ->
                        // 一行一个条目，尾部两个操作：恢复 / 永久删除（官方 IconButton）
                        SuperArrow(
                            title = item.title.ifEmpty { "未知曲目" },
                            summary = item.artist.ifEmpty { "未知艺术家" },
                            onClick = { onRestore(item) },
                            endActions = {
                                IconButton(onClick = { onRestore(item) }) {
                                    Icon(
                                        painterResource(R.drawable.ic_prev),
                                        contentDescription = "恢复",
                                        modifier = Modifier.size(16.dp),
                                        tint = c.primary
                                    )
                                }
                                IconButton(onClick = { onDeleteForever(item) }) {
                                    Icon(
                                        painterResource(R.drawable.ic_more_vert),
                                        contentDescription = "永久删除",
                                        modifier = Modifier.size(16.dp),
                                        tint = c.error
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
