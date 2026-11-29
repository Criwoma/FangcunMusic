package com.fangcun.music.ui.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.InputField

/**
 * 搜索框（0.10.4 紧凑版）。
 *
 * 为什么需要：曲库上百首时靠滚动找人不可用。手表没有实体键盘，
 * 但方寸屏上打字仍然比翻列表快，尤其按「歌手」找一个专辑。
 *
 * 用官方 `InputField` 而不是 Material3 `TextField`：前者是 MIMUX 自己的输入框，
 * 圆角、内边距、光标色与其余界面一致；混用 Material3 会立刻显出两套风格。
 *
 * 0.10.4 调整：去掉了上方的「搜索」分区标题与下方的结果计数行 ——
 * 真机实测这两占掉约 60px，方屏上太奢侈。结果数量已并入列表标题（「全部歌曲 12 首」）。
 */
@Composable
fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    resultCount: Int,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth()) {
        Card(Modifier.fillMaxWidth()) {
            InputField(
                query = query,
                onQueryChange = onQueryChange,
                onSearch = { },
                expanded = true,
                onExpandedChange = { },
                modifier = Modifier.fillMaxWidth(),
                label = "搜索歌名 / 歌手 / 专辑"
            )
        }
    }
}