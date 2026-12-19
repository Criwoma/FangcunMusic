package com.fangcun.music.data.online

/**
 * 在线听歌扩展的契约（0.11.0）。
 *
 * 从 0.11.0 起，安装包里**不再包含任何在线音源的实现代码**：
 * 搜索 / 推荐逻辑被编译成独立的 dex，作为 Release 附件发布，用户在页内
 * 点击「下载扩展」后由 [OnlineRuntime] 真实下载、校验并用 DexClassLoader 加载。
 * 因此本文件只保留「接口 + 数据模型」，不出现任何音源接口地址或解析代码。
 *
 * 扩展实现类必须提供 public 无参构造器，并实现本接口（回调见 [OnlineCallback]）。
 * 方法签名与 online-extension/ 下的 Java stub 一一对应，改动时必须同步两边，
 * 否则扩展加载后会在调用处抛 NoSuchMethodError。
 */
interface OnlineBridge {

    /** 扩展自身版本号，与清单里的 version 对应 */
    fun version(): String

    /** 扩展提供的音源（id 稳定，用于筛选与跨源去重） */
    fun providers(): List<OnlineProviderInfo>

    /** 并发搜索所选音源；kinds 为空表示全部 */
    fun search(kinds: List<String>, query: String, callback: OnlineCallback)

    /** 空关键词时的推荐；kinds 为空表示全部 */
    fun recommend(kinds: List<String>, callback: OnlineCallback)
}

/**
 * 搜索结果回调。
 *
 * 用显式接口而不是 Kotlin 函数类型：扩展是纯 Java 编译的，
 * 不能依赖 kotlin-stdlib 里的 Function1。
 */
fun interface OnlineCallback {
    fun onResult(tracks: List<OnlineTrack>)
}

/** 音源描述：下载前来自清单，安装后来自扩展本身 */
data class OnlineProviderInfo(
    val id: String,
    val name: String,
    val desc: String = "",
    val license: String = ""
)
