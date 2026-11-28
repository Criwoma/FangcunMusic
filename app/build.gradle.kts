import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 开源改造：正式签名（fangcun-release.jks）不再随仓库分发，明文口令已从本文件移除。
// DW99 系统会清除 Debug 包，正式交付仍需 release 包——把本机保留的 keystore 通过
// 下列任一方式提供给构建（两者都不入仓库）：
//   ① 项目根目录新建 signing.properties（已被 .gitignore 排除）：
//        fangcun.release.storeFile=<本机 keystore 绝对路径，如 D:\MimuMusic-keystore\fangcun-release.jks>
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
    // 因此 minSdk 设为 21 以兼容老系统，targetSdk 设为 33（不过度触发新系统的严格限制）
    namespace = "com.fangcun.music"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.fangcun.music"
        minSdk = 21
        targetSdk = 33
        versionCode = 17
        versionName = "0.10.1-beta"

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
            isMinifyEnabled = true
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

    kotlinOptions {
        jvmTarget = "1.8"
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
}
