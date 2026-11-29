package com.fangcun.music.data.online

/**
 * 在线扩展的「音源」元数据（0.10.6 新增）。
 *
 * 这里只描述目录本身，不含任何密钥或私有接口：
 * - [needKey]    是否需要申请 API key；
 * - [available]  当前版本是否已经接入。未接入的源在界面上标注「即将支持」，
 *                不做「点了没反应」的假入口。
 */
data class OnlineProvider(
    val name: String,       // 音源名称
    val desc: String,       // 内容与来源说明
    val license: String,    // 授权/许可说明
    val needKey: Boolean,   // 是否需要 API key
    val available: Boolean  // 当前版本是否可用
)

/**
 * 本期（0.10.6）内置的 4 个合法音源。
 *
 * 只把 Radio Browser 打开：它是对外公开的电台目录，无需注册、无需 key，
 * 电台流本身由各电台自行提供。其余三个先作为「即将支持」占位，
 * 避免界面上出现不可用的假功能。
 */
object OnlineProviders {

    val ALL: List<OnlineProvider> = listOf(
        OnlineProvider(
            name = "Radio Browser",
            desc = "全球公开网络电台目录，按点击量排序，无需账号与密钥。",
            license = "公开目录 · 电台流版权归各电台",
            needKey = false,
            available = true
        ),
        OnlineProvider(
            name = "iTunes 播客",
            desc = "Apple 播客公开目录，按节目搜索（即将支持）。",
            license = "Apple 公开目录条款",
            needKey = false,
            available = false
        ),
        OnlineProvider(
            name = "ccMixter",
            desc = "知识共享授权的音乐与混音作品（即将支持）。",
            license = "CC 系列许可",
            needKey = false,
            available = false
        ),
        OnlineProvider(
            name = "Jamendo",
            desc = "独立音乐人作品库，需申请应用密钥（即将支持）。",
            license = "CC 授权 · 需应用密钥",
            needKey = true,
            available = false
        )
    )
}
