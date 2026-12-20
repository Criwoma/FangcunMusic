package com.fangcun.music.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fangcun.music.R
import com.fangcun.music.model.Song
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 播放队列页（借鉴 WearJelly / Apple Watch 的 Up Next，MIMUX 观感）。
 *
 * 两段：上段「正在播放」（只展示，不可点），下段「即将播放」（即播放队列，头部队列先播）。
 * 下段每一行点一下立即播放、右侧叉号从队列移除；顶栏右侧一键清空。
 *
 * [queue] 是 PlayQueue 的快照（由 Activity 在版本变化时重新取），
 * 回调按 Song 而不是下标传回 —— 点击时队列可能已经变过，下标以当时为准更安全。
 */
@Composable
fun QueueScreen(
    current: Song?,
    queue: List<Song>,
    onBack: () -> Unit,
    onPlay: (Song) -> Unit,
    onRemove: (Song) -> Unit,
    onClear: () -> Unit
) {
    val c = MiuixTheme.colorScheme

    Column(
        Modifier
            .fillMaxSize()
            .pageBackground()
    ) {
        SmallTopAppBar(
            title = stringResource(R.string.queue_title),
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        painterResource(R.drawable.ic_back_arrow),
                        contentDescription = stringResource(R.string.queue_back),
                        modifier = Modifier.size(20.dp),
                        tint = c.onBackground
                    )
                }
            },
            actions = {
                // 队列为空时不显示清空键（无可清）
                if (queue.isNotEmpty()) {
                    IconButton(onClick = onClear) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.queue_clear),
                            modifier = Modifier.size(20.dp),
                            tint = c.onBackground
                        )
                    }
                }
            }
        )

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item { SmallTitle(text = stringResource(R.string.queue_now_playing)) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    if (current != null) {
                        NowPlayingRow(title = displayTitle(current), artist = displayArtist(current))
                    } else {
                        Text(
                            text = stringResource(R.string.queue_nothing_playing),
                            fontSize = 12.sp,
                            color = c.onBackgroundVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            item { SmallTitle(text = stringResource(R.string.queue_up_next_fmt, queue.size)) }
            if (queue.isEmpty()) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.queue_empty_hint),
                            fontSize = 12.sp,
                            color = c.onBackgroundVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        // 一行一条：点击立即播放，右侧叉号从队列移除
                        queue.forEach { song ->
                            SuperArrow(
                                title = displayTitle(song),
                                summary = displayArtist(song),
                                onClick = { onPlay(song) },
                                endActions = {
                                    IconButton(onClick = { onRemove(song) }) {
                                        Icon(
                                            painterResource(R.drawable.ic_close),
                                            contentDescription = stringResource(R.string.queue_remove),
                                            modifier = Modifier.size(16.dp),
                                            tint = c.onBackgroundVariant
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
}

/** 「正在播放」行：与队列行同样的高度与排版，尾部放播放图标（不可点） */
@Composable
private fun NowPlayingRow(title: String, artist: String) {
    val c = MiuixTheme.colorScheme
    SuperArrow(
        title = title,
        summary = artist,
        onClick = {},
        endActions = {
            Icon(
                painterResource(R.drawable.ic_play),
                contentDescription = stringResource(R.string.queue_now_playing),
                modifier = Modifier.size(16.dp),
                tint = c.primary
            )
        }
    )
}

@Composable
private fun displayTitle(song: Song): String =
    song.title.ifBlank { stringResource(R.string.queue_unknown_title) }

@Composable
private fun displayArtist(song: Song): String =
    song.artist.ifBlank { stringResource(R.string.queue_unknown_artist) }
