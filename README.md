# 方寸音乐 · FangcunMusic

一款为**方屏智能手表**打造的本地音乐播放器。「方寸」既指手表的小方屏（方寸之间见天地），也有心绪之意。

- **应用名**：方寸音乐
- **包名**：`com.fangcun.music`
- **当前版本**：0.10.1-beta（versionCode 17）
- **技术栈**：Kotlin · Jetpack Compose + MIMUX 官方控件 · 系统 `MediaPlayer` 内核
- **许可证**：GPL-3.0（附禁止商用条款）

## 目标设备

| 项 | 值 |
| --- | --- |
| 设备 | DW99 方屏智能手表 |
| 芯片 | 展锐 8541E（ARM64，`arm64-v8a` 单 ABI） |
| 系统 | Android 8.1（API 27，MIMU UI 1.2 定制） |
| 屏幕 | **368 × 448 方屏**（不是圆屏，无圆形安全区适配） |

编译配置：`compileSdk 36 / minSdk 23 / targetSdk 33`。

> `minSdk` 为 23 是因为 MIMUX 官方控件库（miuix-android）要求至少 23；目标设备为 API 27，不受影响。

## 功能特性

- **本地播放**：MediaStore 扫描本机音乐，前台服务持续播放 + 通知栏控制（上一首 / 播放暂停 / 下一首 / 播放模式 / 倒放 / 睡眠定时），蓝牙 AVRCP 控制、拔耳机自动暂停。
- **两种播放页**：WMD3 弧形页（波浪进度环，沿环拖动 seek）与经典 iPod 点击转盘（中心播放暂停、环带扫动快进快退），设置页二选一。
- **倒放**：`ReversePlayer` 软件倒放引擎——MediaExtractor + MediaCodec 解码为 PCM 缓存后用 AudioTrack 反向播放，**不依赖系统负倍速能力**（展锐 8541E / Android 8.1 硬件解码器不支持负倍速）。支持解码进度显示、中途取消、退出恢复正向。
- **模糊封面背景**：用当前歌曲封面**程序化模糊**后作为播放页背景，模糊程度可调三档。因设备为 API 27，`RenderEffect` / RenderScript 均不可用，故自研 CPU 版 Stack Blur（滑动窗口，复杂度与半径无关）。
- **睡眠定时**：5–90 分钟多档，到点自动**暂停**（保留进度）；倒计时在 Service 内，锁屏继续计时。
- **断点续播**：再次进入自动定位到上次曲目与进度（不自动播放），可关闭。
- **收藏与筛选**：歌曲行内直接收藏 / 删除，"只看收藏"一键筛选；收藏按文件路径持久化，回收站恢复后收藏自动回来。
- **歌词**：本地 `.lrc` → [LRCLIB](https://lrclib.net) 在线查询两级来源，逐行主色高亮自动滚动；点击歌名即可打开。
- **歌曲详情**：独立整页，专辑 / 年份 / 艺人 / 封面，数据来自 [MusicBrainz](https://musicbrainz.org) 与 [Cover Art Archive](https://coverartarchive.org) 开放 API（带缓存）。
- **回收站**：删除的歌移入应用私有目录（`files/trash/` + `trash_index.json` 索引），可恢复或永久删除。
- **检查更新**：通过 GitHub Releases 公开 API 比对版本（只读，不上报任何设备信息）。
- **其他**：倍速 0.5x–2x 六档、四种播放模式（顺序 / 列表循环 / 单曲循环 / 随机）、丢失文件自动跳过。

## UI 说明

界面基于 **Jetpack Compose**，行级控件全部使用 **MIMUX 官方控件库**（[miuix](https://github.com/miuix-kotlin-multiplatform/miuix)，`top.yukonga.miuix.kmp`）：
`SmallTopAppBar` / `Card` / `SmallTitle` / `SuperArrow` / `SuperSwitch` / `SuperCheckbox` / `IconButton`。

列表遵循 HyperOS 范式：**一张 Card 内连续排多行**，行间以细分隔线分隔（不是每行一张卡片）。

## 构建

### 环境要求

- **JDK 21**
- **Android SDK**（platform android-36、build-tools 35+）
- Gradle 由 wrapper 自动提供（9.8.2），无需预装

`local.properties` 里配置 SDK 路径（该文件不入库）：

```properties
sdk.dir=/path/to/android-sdk
```

### 命令

```bash
# 交付构建（release，含 R8）
./gradlew assembleRelease        # Windows: gradlew.bat assembleRelease

# 日常编译校验（debug）
./gradlew assembleDebug
```

产物：`app/build/outputs/apk/release/方寸音乐-release.apk`。

首次全量编译约 3–10 分钟（Compose 编译器较慢），增量 1–3 分钟。构建堆内存已按低内存主机调优（见 `gradle.properties`）。

### 签名配置

正式签名**不随仓库分发**（`.gitignore` 已排除 `keystore/`、`signing.properties`、`*.jks`）。未配置时 release 构建自动退回 debug 签名，保证 clone 后即可构建。

需要正式签名时，在项目根目录新建 `signing.properties`（不入库）：

```properties
fangcun.release.storeFile=<你的 keystore 绝对路径>
fangcun.release.storePassword=<store 口令>
fangcun.release.keyAlias=<别名>
fangcun.release.keyPassword=<key 口令>
```

也可写入 `~/.gradle/gradle.properties`，属性名相同。

## 目录结构

```
FangcunMusic/
├── settings.gradle.kts / build.gradle.kts / gradle.properties   # Gradle 构建配置
├── build_release.cmd           # Windows 一键 release 脚本（不写死本机路径）
├── app/build.gradle.kts        # 模块配置：compileSdk 36 / minSdk 23 / arm64-v8a 单 ABI
├── app/src/main/
│   ├── AndroidManifest.xml     # 权限、Activity、前台服务声明
│   ├── java/com/fangcun/music/
│   │   ├── model/              # Song（歌曲数据模型）
│   │   ├── data/               # MusicRepository（扫描）/ LyricsLoader（歌词）/ MusicBrainzClient（详情）
│   │   │                       #   TrashManager（回收站）/ FavoriteStore（收藏）/ UpdateChecker（检查更新）
│   │   ├── player/             # MusicService（前台服务）/ ReversePlayer（倒放）/ ReverseCacheManager（PCM 缓存）
│   │   │                       #   SleepTimer / ResumeStore / PlaybackPrefs / PlayerRouter / PlayMode / PlaylistManager
│   │   └── ui/
│   │       ├── compose/        # Compose 界面：MimuTheme / LibraryScreen / SettingsScreen / TrashScreen
│   │       ├── MainActivity / SettingsActivity / TrashActivity
│   │       ├── PlayerActivity（WMD3 弧形）/ IpodPlayerActivity（iPod 转盘）
│   │       ├── SongDetailsActivity / GuideActivity / IpodHomeActivity
│   │       └── 自绘控件：WavyCircularProgressView / ClickWheelView / SwipeRevealLayout / StackBlur 等
│   └── res/                    # 方屏布局、MIMUX/MD3/iPod 三套主题、skin_* 语义属性、图标
└── screenshots/                # 真机截图
```

## 隐私说明

本应用**不收集任何用户数据**，无统计 SDK、无广告、无账号体系。

- 所有音乐信息来自本机 MediaStore，不上传；
- 歌词查询（LRCLIB）、歌曲详情（MusicBrainz / Cover Art Archive）、检查更新（GitHub API）
  均为**单向只读请求**，不附带设备标识、安装 ID 或使用数据；
- 唯一需要联网的原因是上述三项公开 API 查询，断网时全部功能（除在线歌词 / 详情补全）可正常使用。

## 致谢

- **[Kotlin](https://kotlinlang.org)** — 开发语言（JetBrains，Apache-2.0）
- **[AndroidX / Jetpack Compose](https://developer.android.com/jetpack)** — UI 与基础组件（Apache-2.0）
- **[miuix](https://github.com/miuix-kotlin-multiplatform/miuix)** — MIMUX 官方控件库（Apache-2.0）
- **[Gradle](https://gradle.org) / Android Gradle Plugin** — 构建系统（Apache-2.0）
- **MediaPlayer · MediaStore** — 系统播放内核与本地音乐扫描（Android 开源项目）
- **[LRCLIB](https://lrclib.net)** — 开源歌词库，在线歌词查询
- **[MusicBrainz](https://musicbrainz.org)** — 开放音乐数据库（元数据 CC0）
- **[Cover Art Archive](https://coverartarchive.org)** — 开放封面库（图片 CC-BY-SA，仅在线查询展示，不随应用分发）

## 许可证

本项目以 **GNU General Public License v3.0** 开源，并依 GPLv3 第 7 条附加**禁止盈利**条款：

- ✅ 可自由使用、修改、分发（含商用以外的任何用途）
- ✅ 分发修改版须同样以 GPL-3.0 开源
- ❌ **禁止**付费销售、广告 / 内购变现、付费服务捆绑、数据商业化等营利行为
- ⚠️ 软件按「现状」提供，不附带任何担保

完整条款见 [LICENSE](LICENSE)。商业授权需另行联系作者。
