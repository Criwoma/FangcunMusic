package com.fangcun.music.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 搜索框（0.10.4 新增）。
 *
 * 为什么需要：曲库上百首时，靠滚动找人几乎不可用。手表没有键盘，
 * 但方寸屏上打字仍然比翻列表快，尤其是按「歌手」找一个专辑。
 *
 * 用官方 `InputField` 而不是 Material3 `TextField`：前者是 MIMUX 自己的输入框，
 * 圆角、内边距、光标色都跟其余界面一致；混用 Material3 会立刻显出「两套风格」。
 *
 * 过滤在内存里做（[LibraryScreen] 持有全量列表），命中标题 / 艺术家 / 专辑之一即可，
 * 大小写不敏感。空查询时显示全部。
 */
@Composable
fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    resultCount: Int,
    modifier: Modifier = Modifier
) {
    val c = MiuixTheme.colorScheme

    Column(modifier.fillMaxWidth()) {
        SmallTitle(text = "搜索")
        Card(Modifier.fillMaxWidth()) {
            InputField(
                query = query,
                onQueryChange = onQueryChange,
                onSearch = { },
                expanded = true,
                onExpandedChange = { },
                modifier = Modifier.fillMaxWidth(),
                label = "歌名、歌手或专辑",
            )
        }
        if (query.isNotEmpty()) {
            // 结果数反馈：避免「打了字但列表没变」时用户以为坏了
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.width(2.dp))
                Text(
                    text = if (resultCount > 0) "找到 $resultCount 首" else "没有匹配的歌曲",
                    fontSize = 11.sp,
                    color = c.onBackgroundVariant
                )
            }
        }
    }
}
