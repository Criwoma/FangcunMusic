package com.fangcun.music.data.online

/** 已接入的在线音源类型（0.10.8：国外源全部移除，改为国内可直接访问的三家） */
enum class OnlineKind {
    NETEASE,    // 网易云音乐
    KUGOU,      // 酷狗音乐
    KUWO        // 酷我音乐
}

/**
 * 在线音源的元数据。
 *
 * @property browseWithoutQuery 空关键词时是否还能列出「热门 / 最新」；
 *   三家国内源都要求先有关键词，所以为 false，界面会提示先输入。
 */
data class OnlineProvider(
    val kind: OnlineKind,
    val name: String,
    val desc: String,
    val license: String,
    val browseWithoutQuery: Boolean = false
)

/**
 * 内置音源清单（0.10.8：只保留国内源）。
 *
 * 取舍：Radio Browser / ccMixter / Audius / iTunes / Jamendo 在目标设备网络下
 * 要么连不上、要么切歌时长时间无响应，已全部移除，避免出现「点进去永远空白」的假入口。
 */
object OnlineProviders {

    val ALL: List<OnlineProvider> = listOf(
        OnlineProvider(
            kind = OnlineKind.NETEASE,
            name = "网易云音乐",
            desc = "国内曲库，搜索歌名或歌手后直接播放完整歌曲。",
            license = "公开网页接口 · 版权归各唱片公司"
        ),
        OnlineProvider(
            kind = OnlineKind.KUGOU,
            name = "酷狗音乐",
            desc = "国内曲库，优先列出可直接播放的免费曲目。",
            license = "公开接口 · 版权归各唱片公司"
        ),
        OnlineProvider(
            kind = OnlineKind.KUWO,
            name = "酷我音乐",
            desc = "国内曲库，搜索后直接播放可用的曲目。",
            license = "公开接口 · 版权归各唱片公司"
        )
    )
}
