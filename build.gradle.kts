// 顶层构建文件：声明 Android 与 Kotlin 插件版本（仅声明，不应用）
//
// 0.10.3：AGP 8.13.2 → 9.4.1，Kotlin 2.2.10 → 2.4.21，Gradle 8.14.3 → 9.8.2。
// 原因：项目接入 Compose 与 MIMUX 官方控件（top.yukonga.miuix.kmp，Compose 实现）。
// 这套组合不是随便挑的 —— 本机 Gradle 缓存里只有 jetbrains 插件的 **gradle96** 变体
//（对应 Gradle 9.x），8.14.3 只会去找 gradle813 变体而命不中缓存。
// 该组合与本地可正常构建的 MIMU Pro 工程完全一致，可离线构建、无需额外下载。
plugins {
    id("com.android.application") version "9.4.1" apply false
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
