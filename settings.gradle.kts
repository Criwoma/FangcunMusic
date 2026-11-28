pluginManagement {
    // 插件仓库：优先本地缓存，其次在线源
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    // 统一在 settings 中声明仓库，避免各模块重复声明
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        // 0.10.3：接入 Compose 后，仓库顺序与本地可正常构建的 MIMU Pro 工程对齐。
        // 原因：本机 Gradle 缓存里的 androidx / compose 依赖是从这些镜像下载的，
        // Gradle 的缓存按「来源仓库」索引 —— 仓库列表不同会导致 task 找不到已存在的 aar
        //（报 "No cached version available for offline mode" 而文件其实就在磁盘上）。
        // 镜像在前、官方源兜底，既命中缓存又不影响日后联网更新。
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/public")
        maven("https://mirrors.huaweicloud.com/repository/maven/")
        google()
        mavenCentral()
    }
}

rootProject.name = "FangcunMusic"
include(":app")
