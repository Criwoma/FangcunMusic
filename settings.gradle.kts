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
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "FangcunMusic"
include(":app")
