import java.util.Properties

plugins {
    id("com.android.application")
    // AGP 9.0 起 Kotlin 支持已内置，不再需要（也不允许再应用）org.jetbrains.kotlin.android
    id("org.jetbrains.kotlin.plugin.compose")
}

// 开源改造：正式签名（fangcun-release.jks）不再随仓库分发，明文口令已从本文件移除。
// 目标设备系统会清除 Debug 包，正式交付仍需 release 包——把本机保留的 keystore 通过
// 下列任一方式提供给构建（两者都不入仓库）：
//   ① 项目根目录新建 signing.properties（已被 .gitignore 排除）：
//        fangcun.release.storeFile=<你的 keystore 绝对路径>
//        fangcun.release.storePassword=<store 口令>
//        fangcun.release.keyAlias=fangcun
//        fangcun.release.keyPassword=<key 口令>
//   ② 或写入本机 gradle.properties / GRADLE_USER_HOME 下的 gradle.properties，属性名相同。
// 两者都未配置时，release 构建自动退回 debug 签名，保证任何人 clone 后 assembleRelease 可直接通过。
val signingProps = Properties().apply {
    val f = rootProject.file("signing.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun releaseProperty(name: String): String? =
    signingProps.getProperty(name) ?: findProperty(name)?.toString()

val hasReleaseSigning: Boolean = releaseProperty("fangcun.release.storeFile") != null

android {
    // 编译 SDK 用本地已有的 android-36；目标设备是 Android 8.1，
    // 因此 minSdk 设为 23（原因见 defaultConfig 内注释）以兼容老系统，targetSdk 设为 33（不过度触发新系统的严格限制）
    namespace = "com.fangcun.music"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.fangcun.music"
        // 0.10.3：minSdk 21 → 23。
        // 原因：MIMUX 官方控件库（miuix-android 0.8.8）自身声明 minSdk 23，
        // 低于 23 时 Manifest 合并会直接失败。目标设备是 API 27，
        // 提高下限不影响实际交付，反而让「声明支持」与「真实支持」一致。
        minSdk = 23
        targetSdk = 33
        versionCode = 32
        versionName = "0.10.16-beta"

        // 展锐 8541E 是 ARM64 架构（64 位）；按用户要求 0.6.0 起切换 arm64-v8a 64 位单 ABI，
        // 性能与内存优先（勿再使用 armeabi-v7a）
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    // 正式签名：属性来源见文件顶部注释；未配置时 release 退回 debug 签名
    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = file(releaseProperty("fangcun.release.storeFile")!!)
                storePassword = releaseProperty("fangcun.release.storePassword")
                keyAlias = releaseProperty("fangcun.release.keyAlias") ?: "fangcun"
                keyPassword = releaseProperty("fangcun.release.keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            // 0.10.0-beta 曾临时关闭 R8 压缩与资源收缩（skin_* 风格层引入后 R8/shrink
            // 在本机 1024m 堆内存下崩溃，hs_err_pid*.log 已归档清理）。
            // 0.10.1 分步恢复：第一步只开压缩（isMinifyEnabled=true），
            // 构建通过后再开第二步 isShrinkResources=true（勿同时开，崩了难定位）。
            // 已核对：全库无反射调用（ReversePlayer 走 MediaCodec/MediaExtractor/AudioTrack
            // 直接 API）；proguard-rules.pro 已修正 model 包名 keep 规则，混淆不影响
            // 倒放/换肤/歌词三个易碎功能。
            // 本机内存紧张时 R8 会以 native OOM 崩掉 daemon（0.10.10 / 0.10.12 / 0.10.15 均复现），
            // 先关闭压缩保证出包；内存充足时改回 true 可把 APK 压回约 2.8MB。
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = if (hasReleaseSigning) signingConfigs.getByName("release")
                else signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        // 生成 BuildConfig.VERSION_NAME，供设置页展示版本
        buildConfig = true
        // 0.10.3：启用 Compose —— 用户解除「禁用 Compose」约束，UI 改用 MIMUX 官方控件
        //（top.yukonga.miuix.kmp 为 Compose 实现，传统 View 无法直接套用其控件）
        compose = true
    }

    composeOptions {
        // Kotlin 2.x 起 Compose 编译器由 kotlin.plugin.compose 提供并自带版本对齐，
        // 此处不再需要 kotlinCompilerExtensionVersion
    }

    lint {
        // release 不再跑 lintVital（已单独用 lintDebug 验证 0 error），
        // 避免 lint 与 R8 并发争抢内存导致 daemon 崩溃。
        checkReleaseBuilds = false
        abortOnError = false
    }

    compileOptions {
        // JDK 21 编译，但生成兼容 Android 8.1 的字节码级别（Java 8）
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}

// AGP 9.0 起 kotlinOptions 已被移除，Kotlin 编译参数改在顶层 kotlin {} 块配置
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8)
    }
}

// 0.10.2（任务 B）：APK 产物改名「方寸音乐」。AGP 8.x 官方入口是项目级
// base.archivesName（旧 android.archivesBaseName 已废弃），产出
// 方寸音乐-release.apk / 方寸音乐-debug.apk；applicationId 保持
// com.fangcun.music 不变，工作区文件夹名 D:\MimuMusic 也不动。
base {
    archivesName = "方寸音乐"
}

dependencies {
    // 仅使用经过验证、缓存中已存在的稳定依赖，减少离线编译风险
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.media:media:1.7.0") // MediaSessionCompat 支持通知栏/蓝牙媒体控制
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    // 0.10.3：Compose + MIMUX 官方控件
    // miuix-android 是 MIMU Pro 同源控件库（Compose 实现），提供 HyperOS 观感的
    // 列表/卡片/开关/按钮/顶栏等，替代此前手工拼的「像 AOSP 一样简陋」的 View 组件。
    implementation("androidx.compose.runtime:runtime-android:1.10.5")
    implementation("androidx.compose.ui:ui-android:1.10.5")
    implementation("androidx.compose.foundation:foundation-android:1.10.5")
    implementation("androidx.compose.material3:material3-android:1.4.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("top.yukonga.miuix.kmp:miuix-android:0.8.8")
}
