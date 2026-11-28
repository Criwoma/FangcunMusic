# 方寸音乐 · FangcunMusic

一款为**方屏智能手表**打造的本地音乐播放器。「方寸」既指手表的小方屏（方寸之间见天地），也有心绪之意。

- **应用名**：方寸音乐
- **包名**：`com.fangcun.music`
- **当前版本**：0.10.1-beta（versionCode 17）
- **技术栈**：Kotlin · 传统 View + XML（不用 Compose）· 系统 `MediaPlayer` 内核

## 目标设备

| 项 | 值 |
| --- | --- |
| 设备 | DW99 方屏智能手表 |
| 芯片 | 展锐 8541E（ARM64，`arm64-v8a` 单 ABI） |
| 系统 | Android 8.1（API 27，MIMU UI 1.2 定制） |
| 屏幕 | **368 × 448 方屏**（不是圆屏，无圆形安全区适配） |

编译配置：`compileSdk 36 / minSdk 21 / targetSdk 33`。

## 功能特性

- **本地播放**：MediaStore 扫描本机音乐，前台服务持续播放 + 通知栏控制（上一首 / 播放暂停 / 下一首），蓝牙 AVRCP 控制、拔耳机自动暂停。
- **三种播放页风格**：WMD3 弧形进度环（沿环拖动 seek）/ 完全遵循 Wear MD3 的环形波浪页 / 经典 iPod 点击转盘（中心播放暂停、环形拖动 seek、扫动快进快退），设置页三选一。
- **倒放**（实验性）：0.9.0 重写为 `ReversePlayer` 软件倒放引擎——MediaExtractor + MediaCodec 解码为 PCM 缓存后用 AudioTrack 反向播放，**不依赖系统负倍速能力**（展锐 8541E / Android 8.1 硬件解码器不支持负倍速）。
- **全局换肤**：语义属性 `skin_*` + 两套独立主题——**Wear MD3**（深色 tonal）与 **MIMUX**（HyperOS 浅色玻璃风），`setContentView` 前整树换肤，两套风格不混搭；MIMUX 支持主色 / 背景色调色板点选与重置；另有深浅色模式与 5 步激活向导。
- **歌词**：本地 `.lrc` → [LRCLIB](https://lrclib.net) 在线查询两级来源，逐行主色高亮自动滚动；seek 后即时矫正。
- **歌曲详情**：专辑 / 年份 / 艺人 / 封面，数据来自 [MusicBrainz](https://musicbrainz.org) 与 [Cover Art Archive](https://coverartarchive.org) 开放 API（带缓存）。
- **回收站**：删除的歌移入应用私有目录（`files/trash/` + `trash_index.json` 索引），可恢复或永久删除。
- **其他**：倍速 0.5x–2x 六档、四种播放模式（顺序 / 列表循环 / 单曲循环 / 随机）、专辑封面显示、进度条拖动 seek。

## 截图

| 歌曲列表 | WMD3 弧形进度环 | WMD3 波浪页 | iPod 转盘 |
| --- | --- | --- | --- |
| ![列表](screenshots/040_list.png) | ![弧形](screenshots/081_arc.png) | ![波浪](screenshots/082_wmd3.png) | ![iPod](screenshots/082_ipod.png) |

更多截图见 [screenshots/](screenshots/)。

## 构建

自备环境：**JDK 21**、**Gradle 8.14.3**、**Android SDK**（platform android-36；`local.properties` 中 `sdk.dir` 指向 SDK 路径）。工具链未加入 PATH 时可先设 `JAVA_HOME`。

在项目根目录执行：

```bash
# 交付构建（release）
./gradlew assembleRelease        # Windows 用 gradlew.bat assembleRelease

# 日常编译校验（debug）
./gradlew assembleDebug
```

也可直接使用本机 Gradle（与仓库根 `build_release.cmd` 同款）：

```bash
gradle assembleRelease --no-daemon
```

产物：`app/build/outputs/apk/release/方寸音乐-release.apk`（约 1.1 MB）。首次全量编译约 2–12 分钟，增量 1–3 分钟。构建堆内存已按低内存主机调优（见 `gradle.properties`）。

### 签名配置

正式签名**不随仓库分发**（`.gitignore` 已排除 `keystore/`、`signing.properties`、`*.jks`）。未配置签名属性时，release 构建自动退回 debug 签名，保证 clone 后即可构建。

需要出正式签名的 release 包时，任选其一（均在仓库之外或不入库）：

1. 项目根目录新建 `signing.properties`：

   ```properties
   fangcun.release.storeFile=<本机 keystore 绝对路径>
   fangcun.release.storePassword=<store 口令>
   fangcun.release.keyAlias=fangcun
   fangcun.release.keyPassword=<key 口令>
   ```

2. 或写入本机 `~/.gradle/gradle.properties`（或 `GRADLE_USER_HOME` 下的 `gradle.properties`），属性名相同。

## 目录结构

```
FangcunMusic/
├── settings.gradle.kts / build.gradle.kts / gradle.properties   # Gradle 构建配置
├── build_release.cmd           # 本机一键 release 构建脚本
├── app/build.gradle.kts        # 模块配置：compileSdk 36 / minSdk 21 / targetSdk 33 / arm64-v8a 单 ABI
├── app/src/main/
│   ├── AndroidManifest.xml     # 权限、Activity、前台服务声明
│   ├── java/com/fangcun/music/
│   │   ├── model/              # Song（歌曲数据模型）
│   │   ├── data/               # MusicRepository（扫描）/ LyricsLoader（歌词）/ MusicBrainzClient（详情）/ TrashManager（回收站）
│   │   ├── player/             # PlayMode / PlaylistManager / MusicService（前台服务）/ ReversePlayer（倒放引擎）
│   │   └── ui/                 # MainActivity / PlayerActivity / Wmd3PlayerActivity / IpodHomeActivity /
│   │                           #   IpodPlayerActivity / ClickWheelView / GuideActivity（向导）/ ThemeManager（换肤）/
│   │                           #   SettingsActivity / TrashActivity 等
│   └── res/                    # 方屏布局、MD3/MIMUX 两套主题（values / values-night）、skin_* 语义属性、图标
└── screenshots/                # 真机截图
```

## 致谢

- **[Kotlin](https://kotlinlang.org)** — 开发语言（JetBrains，Apache-2.0）
- **[AndroidX](https://developer.android.com/jetpack/androidx)** — core-ktx / appcompat / recyclerview / media / lifecycle（Apache-2.0）
- **[Gradle](https://gradle.org) / Android Gradle Plugin** — 构建系统（Apache-2.0）
- **MediaPlayer · MediaStore** — 系统播放内核与本地音乐扫描（Android 开源项目）
- **Wear Material Design 3** — 形状 / 字阶 / 色彩规范来源（Google）
- **[LRCLIB](https://lrclib.net)** — 开源歌词库，在线歌词查询
- **[MusicBrainz](https://musicbrainz.org)** — 开放音乐数据库（元数据 CC0）
- **[Cover Art Archive](https://coverartarchive.org)** — 开放封面库（图片 CC-BY-SA，仅在线查询展示，不随应用分发）

## 许可证

本项目代码采用 [Apache License 2.0](LICENSE) 授权。选型说明：主应用为原创代码，全部第三方依赖（AndroidX、Kotlin、Gradle/AGP）均为 Apache-2.0 系，无 GPL/LGPL 传染项；Apache-2.0 与依赖生态一致，且含专利授权条款，对媒体处理类代码更稳妥。
