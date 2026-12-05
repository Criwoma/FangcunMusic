# 方寸音乐 · FangcunMusic

> **本项目全部使用 AI 开发，无法保证代码质量，请评估后果后使用。**

一款为**方屏智能手表**打造的本地音乐播放器。「方寸」既指手表的小方屏（方寸之间见天地），也有心绪之意。

- **应用名**：方寸音乐
- **包名**：`com.fangcun.music`
- **当前版本**：0.10.8-beta（versionCode 24）
- **技术栈**：Kotlin · Jetpack Compose + MIMUX 官方控件 · 系统 `MediaPlayer` 内核
- **许可证**：GPL-3.0（附禁止商用条款）
- **官网**：https://criwoma.github.io/FangcunMusic/

![版本](https://img.shields.io/badge/version-0.10.8--beta-blue)
![平台](https://img.shields.io/badge/Android-8.0%2B%20(API%2023%2B)-green)
![许可](https://img.shields.io/badge/license-GPL--3.0%20non--commercial-orange)

## 目标设备

| 项 | 值 |
| --- | --- |
| 设备 | 搭载 MIMU UI 的方屏智能手表 |
| 芯片 | 展锐 8541E（ARM64，`arm64-v8a` 单 ABI） |
| 系统 | Android 8.1（API 27，MIMU UI 2.1.1） |
| 屏幕 | **368 × 448 方屏**（不是圆屏，无圆形安全区适配） |

编译配置：`compileSdk 36 / minSdk 23 / targetSdk 33`。

> `minSdk` 为 23 是因为 MIMUX 官方控件库（miuix-android）要求至少 23；目标设备为 API 27，不受影响。
> 若要在更低版本设备上运行，需先移除 miuix 依赖并把 `ui/compose/` 换回传统 View 实现。

## 安装

到 [Releases](https://github.com/Criwoma/FangcunMusic/releases) 下载最新的 `FangcunMusic-*.apk`，用 adb 或手表端文件管理器安装：

```bash
# 本机构建产物（文件名由 base.archivesName 决定）
adb install -r "app/build/outputs/apk/release/方寸音乐-release.apk"
# 从 Releases 下载时按实际文件名安装，例如：
adb install -r FangcunMusic-0.10.8-beta.apk
```

首次启动会请求「读取音频」权限（Android 13+ 为 `READ_MEDIA_AUDIO`，更低版本为 `READ_EXTERNAL_STORAGE`）；
删除歌曲到回收站另需写权限，会在首次删除时单独询问，未授予也不影响播放。

## 功能特性

- **本地播放**：MediaStore 扫描本机音乐，前台服务持续播放 + 通知栏控制（上一首 / 播放暂停 / 下一首 / 播放模式 / 倒放 / 睡眠定时），蓝牙 AVRCP 控制、拔耳机自动暂停。
- **三种播放页**：MIMUX 播放页（模糊封面、呼吸封面、可拖拽进度、药丸快捷区，默认）、经典 iPod 点击转盘（轮盘拖动调音量、MENU 呼出经典菜单）、以及 **Cover Flow**（按专辑 3D 翻页，点封面浮出曲目弹窗）。设置页用下拉切换。
- **倒放**：`ReversePlayer` 软件倒放引擎——MediaExtractor + MediaCodec 解码为 PCM 缓存后用 AudioTrack 反向播放，**不依赖系统负倍速能力**（展锐 8541E / Android 8.1 硬件解码器不支持负倍速）。支持解码进度显示、中途取消、退出恢复正向。
- **模糊封面背景**：用当前歌曲封面**程序化模糊**后作为播放页背景，模糊程度可调三档。因设备为 API 27，`RenderEffect` / RenderScript 均不可用，故自研 CPU 版 Stack Blur（滑动窗口，复杂度与半径无关）。
- **睡眠定时**：5–90 分钟多档，到点自动**暂停**（保留进度）；倒计时在 Service 内，锁屏继续计时。
- **断点续播**：再次进入自动定位到上次曲目与进度（不自动播放），可关闭。
- **搜索**：按歌名 / 艺术家 / 专辑模糊匹配（大小写不敏感），可与「只看收藏」叠加；空查询显示全部。
- **播放全部 / 随机播放**：列表上方一键开始；「播放全部」会先切顺序模式，避免在随机模式下得到乱序。
- **收藏与筛选**：歌曲行内直接收藏 / 删除，「只看收藏」一键筛选；收藏按文件路径持久化，回收站恢复后收藏自动回来。
- **歌词**：本地 `.lrc` → 平台精确歌词（网易云 / 酷狗）→ QQ 音乐 → 网易云 → 酷狗 → [LRCLIB](https://lrclib.net) 多级回退；
  获取期间显示「正在获取歌词…」和进度条，逐行主色高亮自动滚动；点击歌名即可打开。
- **歌曲详情**：独立整页，专辑 / 年份 / 艺人 / 封面，数据来自 [MusicBrainz](https://musicbrainz.org) 与 [Cover Art Archive](https://coverartarchive.org) 开放 API（带缓存）。
- **回收站**：删除的歌移入应用私有目录（`files/trash/` + `trash_index.json` 索引），可恢复或永久删除。
- **检查更新**：通过 GitHub Releases 公开 API 比对版本（只读，不上报任何设备信息）。
- **倍速**：0.5×–4× 连续可调，播放页点倍速打开滑杆 + 数字输入 + 一键还原 1.0×。上限收到 4×
  是因为 5× 及以上在这块表的播放引擎上会直接失效（设了既不变速也不出声），留着只是假选项。
- **播放队列**：曲库长按任意歌曲可「下一首播放」或「加入队列」，队列页支持排序、单条移除、清空。
- **本地歌单**：新建 / 改名 / 删除 / 播放全部 / 单条移除；文件已不在的条目会明确标注而不是静默消失。
- **最近播放 / 最近添加**：曲库两个分区，最近播放起播即记录（最多 200 首），最近添加按入库时间倒序。
- **在线听歌**：网易云音乐、酷狗音乐、酷我音乐，均免 key、免登录。首页直接展示三家网页端推荐，
  可筛选「全部 / 网易云 / 酷狗 / 酷我」后聚合搜索；支持收藏与最近播放，记录只存本机。
- **自定义字体**：导入本机 TTF / OTF，或一键下载三套 OFL 授权字体（得意黑 / 霞鹜新晰黑 / Space Grotesk），全局生效。
- **其他**：四种播放模式（顺序 / 列表循环 / 单曲循环 / 随机）、丢失文件自动跳过、外放扬声器保护。

## UI 说明

界面基于 **Jetpack Compose**，行级控件全部使用 **MIMUX 官方控件库**（[miuix](https://github.com/miuix-kotlin-multiplatform/miuix)，`top.yukonga.miuix.kmp`）：

| 控件 | 用途 |
| --- | --- |
| `SmallTopAppBar` | 顶栏（标题 + 返回键 + 右侧操作） |
| `Card` | 列表容器（**一个 Card 装多行**，不是每行一张卡片） |
| `SmallTitle` | 分组标题 |
| `SuperArrow` | 可点击行（歌曲 / 回收站条目 / 跳转设置项） |
| `SuperSwitch` | 开关行 |
| `SuperCheckbox` | 单选行 |

> **列表范式**：HyperOS 设置页是「一张 Card 内连续排多行、行间以细分隔线分隔」。
> 给每行单独包 `Card` 会让每个条目变成独立圆角块，观感完全不对——这是本项目踩过的坑。

## 构建

### 环境要求

| 依赖 | 版本 | 说明 |
| --- | --- | --- |
| JDK | 21 | Gradle 9.x 要求 |
| Android SDK | platform 36、build-tools 35+ | `local.properties` 中指定 `sdk.dir` |
| Gradle | 9.8.2 | 本机用 `D:\DevTools\gradle\gradle-9.8.2`；**不要用 wrapper 联网下载**（本机 TLS 吊销检查会失败） |
| AGP | 9.4.1 | 见 `build.gradle.kts` |
| Kotlin | 2.4.21 | AGP 9 起 Kotlin 支持内置，**不要再加 `org.jetbrains.kotlin.android` 插件** |

### 命令

**Windows（当前开发机）最省事：双击 `build_release.cmd`**，等价于下面的 PowerShell 命令：

```powershell
$env:JAVA_HOME='D:\DevTools\jdk\jdk-21'
$env:GRADLE_USER_HOME='D:\DevTools\caches\gradle-home'
& 'D:\DevTools\gradle\gradle-9.8.2\bin\gradle.bat' -p D:/MimuMusic assembleRelease --console=plain --offline --build-cache
```

> 不要用 `gradlew.bat`：wrapper 会尝试联网下载 Gradle，本机证书链有问题会失败。
> 构建「看起来卡住」通常是在跑 R8（`minifyReleaseWithR8`），这段时间 Gradle 不输出新行，不是死机。

产物：`app/build/outputs/apk/release/方寸音乐-release.apk`。

首次全量编译约 3–10 分钟（Compose 编译器较慢），增量 1–3 分钟。构建堆内存已按低内存主机调优（见 `gradle.properties`）。

`build_release.cmd` 是 Windows 一键脚本：优先使用固定路径的 `gradle.bat`，找不到时才回退 PATH 里的 `gradle`；
`JAVA_HOME` / `GRADLE_USER_HOME` 可用环境变量覆盖。脚本保持 **ASCII**（cmd 用 OEM 代码页读 UTF-8 中文注释会解析失败）。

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

## 文件说明

下面按「这个文件是干什么的、什么时候会用到它」逐项说明。改动项目前建议先读这一节。

### 根目录

| 文件 | 作用 |
| --- | --- |
| `README.md` | 本文件。项目介绍、安装、构建、文件说明的入口。 |
| `LICENSE` | **GPL-3.0 全文 + 禁止商用附加条款**。分发或修改时必须随附此文件。末尾的「附加条款」是依 GPLv3 §7 添加的商用限制。 |
| `CHANGELOG.md` | 更新日志，遵循 Keep a Changelog 格式。`Unreleased` 段记录已进代码但未发版的改动，发版时归档成版本条目。 |
| `CONTRIBUTING.md` | 贡献指南。写清了代码约定（尤其「列表必须一个 Card 装多行」）、硬件约束、提交信息格式。 |
| `.gitignore` | 排除构建产物、签名资产、本机配置、内部文档与本地归档。**新增本机相关文件时记得加进来**，避免泄露路径或口令。 |
| `build.gradle.kts` | 顶层构建文件，只**声明**插件版本（AGP 9.4.1、Kotlin 2.4.21、Compose 编译器插件），不应用。改版本号在这里。 |
| `settings.gradle.kts` | 声明仓库顺序（阿里云镜像在前、官方源兜底）与模块列表。**仓库顺序会影响 Gradle 缓存命中**，换机器构建失败时先看这里。 |
| `gradle.properties` | 构建参数：堆内存（`-Xmx1536m`）、关闭并行、`disableLintVital`。R8 内存不足崩溃时调这里。 |
| `gradlew` / `gradlew.bat` | Gradle wrapper 启动脚本。**本机不要用**：它会尝试联网下载 Gradle，本机 TLS 证书吊销检查失败；用 `build_release.cmd` 或固定路径的 `gradle.bat`。 |
| `gradle/wrapper/gradle-wrapper.properties` | 指定 Gradle 版本（`distributionUrl` → 9.8.2）。升级 Gradle 只改这一行。 |
| `gradle/wrapper/gradle-wrapper.jar` | wrapper 引导 jar，由上面的 properties 驱动下载 Gradle。**不要手改**。 |
| `docs/` | **官方网站源码**（GitHub Pages 托管）。`index.html` 是落地页，`404.html` 是自定义 404，`.nojekyll` 关闭 Jekyll 处理（否则以 `_` 开头的路径会被忽略）。改完推 main 分支即自动发布到 https://criwoma.github.io/FangcunMusic/ |
| `build_release.cmd` | Windows 一键 release 脚本（ASCII，cmd 安全）：固定 gradle.bat → `assembleRelease --offline --build-cache` → 通配校验产物存在。不再每次 `--stop`，保留热 daemon 以缩短构建时间。 |
| `local.properties` | **本机私有，不入库**。只放 `sdk.dir` 指向你的 Android SDK。clone 后需自己创建。 |
| `signing.properties` | **本机私有，不入库**。正式签名口令来源，见上方「签名配置」。 |

### 应用模块 `app/`

| 文件 | 作用 |
| --- | --- |
| `app/build.gradle.kts` | 模块配置：包名 `com.fangcun.music`、版本号、`minSdk 23 / targetSdk 33 / compileSdk 36`、`arm64-v8a` 单 ABI、R8 开关、签名属性读取、依赖列表、`base.archivesName = "方寸音乐"`（决定 APK 文件名）。**改版本号、加依赖、调 ABI 都在这里。** |
| `app/proguard-rules.pro` | R8 混淆规则。目前只 keep 了 `com.fangcun.music.model.**`（`Song` 要跨进程走广播的 Serializable）。全库无反射，其余靠默认规则。 |
| `app/src/main/AndroidManifest.xml` | 权限声明（读音频、API≤32 的写权限、前台服务、通知、网络）、Activity 注册与各自主题、前台服务声明。**新增页面必须在这里注册，否则启动崩溃。** |

### 源码 `app/src/main/java/com/fangcun/music/`

**`model/`** — 数据模型

| 文件 | 作用 |
| --- | --- |
| `Song.kt` | 歌曲数据类（id / 标题 / 艺术家 / 专辑 / 时长 / 文件路径 / 专辑 ID）。实现 `Serializable` 以便通过广播在 Service 与 Activity 间传递。 |

**`data/`** — 数据访问层（无 UI 依赖）

| 文件 | 作用 |
| --- | --- |
| `MusicRepository.kt` | MediaStore 扫描。`scanSongsWithReport()` 返回 `(歌曲列表, 跳过数)`——扫描时用 `File.canRead()` 过滤已删除/不可访问的条目，避免播放到坏文件才报错。 |
| `LyricsLoader.kt` | 歌词多级来源：同目录 `.lrc` → 平台精确歌词（网易云/酷狗）→ QQ 音乐 → 网易云 → 酷狗 → LRCLIB。空结果不缓存，切歌时丢弃上一首的迟到回调。返回带时间戳的行列表。 |
| `MusicBrainzClient.kt` | 歌曲详情补全：MusicBrainz 查专辑/年份/艺人，Cover Art Archive 取封面。带内存缓存，结果回调在主线程。 |
| `TrashManager.kt` | 回收站。删除 = 移入 `files/trash/` + 写 `trash_index.json`；恢复 = 移回原路径（目录不存在则重建、重名自动加后缀）；永久删除 = 物理删除。 |
| `FavoriteStore.kt` | 收藏。用 `SharedPreferences` 的 `StringSet` 存文件路径（路径比 MediaStore id 稳定）。**注意 `getStringSet` 返回内部实例，改前必须复制**。删除歌曲时不清理收藏，便于恢复后自动回来。 |
| `UpdateChecker.kt` | 检查更新。请求 GitHub Releases 公开 API，比对 `tag_name` 与当前版本。**只读、不上报任何设备信息**。失败静默返回「检查失败」。 |
| `FontStore.kt` | 自定义字体（0.10.6，0.10.8 修复 TTF 校验）。导入/下载的字体复制到应用私有目录，`SharedPreferences` 记选中项；下载源走 jsDelivr CDN，`looksLikeFont()` 校验 SFNT 头 `00 01 00 00` / `OTTO` / `ttcf`。 |
| `PlaylistStore.kt` | 本地歌单（0.10.6）。歌单结构以 JSON 存在 `player_prefs`，按文件路径引用歌曲。 |
| `online/OnlineTrack.kt` | 在线结果统一模型（0.10.8）：标题 / 歌手 / 可播放地址 / 来源 / 附加信息，电台与单曲共用。 |
| `online/OnlineHttp.kt` | 在线音源共用 GET 请求（0.10.8）：统一超时、UA、断连与失败返回 null。 |
| `online/OnlineStore.kt` | 在线最近播放 / 收藏（0.10.8），JSON 存 `player_prefs`，去重键为音频地址。 |
| `online/OnlineProviders.kt` | 在线数据源清单（0.10.8）：网易云音乐 / 酷狗音乐 / 酷我音乐。 |
| `online/OnlineAggregator.kt` | 三家源的搜索 / 推荐聚合（0.10.8）：并发请求、轮询混排、跨源按歌名+歌手去重。 |
| `online/OnlineExtension.kt` | 扩展清单的下载与启用（0.10.6）。从仓库 `docs/extensions/online.json` 取清单，缓存到私有目录；扩展是数据不是代码，不加载外部 dex。 |
| `online/NeteaseApi.kt` | 网易云音乐检索（0.10.8）。搜索后用一次批量请求取播放地址，http 直链统一改写为 https。 |
| `online/KugouApi.kt` | 酷狗音乐检索（0.10.8）。搜索后按 hash 并发解析播放地址，付费 / 无版权条目自动过滤。 |
| `online/KuwoApi.kt` | 酷我音乐检索（0.10.8）。搜索文本用正则解析，播放地址走 anti.s 直链，同样并发解析。 |

**`player/`** — 播放内核与服务

| 文件 | 作用 |
| --- | --- |
| `MusicService.kt` | **前台服务，播放中枢**。持有 `MediaPlayer`，通过 `startService` + action 接收指令、`sendBroadcast` 回传状态。负责播放/暂停/切歌/seek/倍速/倒放编排/通知栏/MediaSession。`stopAllPlayback()` 是所有切歌路径的必经入口（见下方「注意事项」）。 |
| `ReversePlayer.kt` | 软件倒放引擎。`MediaExtractor` + `MediaCodec` 解码为 PCM → `RandomAccessFile` 从后往前读 → `AudioTrack` 播放。**不依赖系统负倍速**（8541E 硬解不支持）。支持从任意位置开始、解码进度回调、`FinishReason` 四种结束原因。 |
| `ReverseCacheManager.kt` | 倒放 PCM 缓存。RVP2 格式（24 字节头），缓存键 = MD5(路径\|长度\|修改时间)，LRU 上限 64MB，支持空闲预生成。 |
| `SleepTimer.kt` | 睡眠定时。到点**暂停**（不停止，保留进度）。用 `SystemClock.elapsedRealtime()` 计时（设备休眠时 `currentTimeMillis` 会跳变）。`onDestroy` 必须 `cancel()`。 |
| `ResumeStore.kt` | 断点续播。只存路径 + 进度（5 秒取整 + 写盘节流，避免 300ms 一次广播磨损 flash）。**只恢复位置、不自动播放**。 |
| `PlaybackPrefs.kt` | 播放相关偏好（睡眠档位、模糊背景开关与半径）。独立成 object 是因为 Service 的 `onBind` 返回 null，设置页拿不到实例，只能靠偏好共享。 |
| `PlayerRouter.kt` | 播放页路由。按用户所选样式分发到 `MimuxPlayerActivity` / `IpodPlayerActivity` / `CoverFlowPlayerActivity`（`STYLE_ARC` / `STYLE_WMD3` 是历史偏好值，读到一律回 MIMUX）。**所有「打开播放页」的入口都必须走它**，写死类名会导致选了 iPod 却进别的页面。 |
| `PlayMode.kt` | 播放模式枚举（顺序 / 列表循环 / 单曲循环 / 随机）+ 文案资源映射。 |
| `AppVolume.kt` | 应用音量（0.10.6）。`level` 0–100 换算成增益 `level/100`，同时作用于 `MediaPlayer.setVolume` 与倒放 `AudioTrack.setVolume`。**为什么不用系统档位**：这块表的媒体流只有十几档（每档 6–7%），拖 SeekBar 会一格一格跳；软件增益能真正做到 1% 细度。`step` 可选 1/2/5/7/10%，默认 7%。 |
| `PlayQueue.kt` | 播放队列（0.10.6）。`ACTION_PLAY_NEXT` / `ACTION_ADD_TO_QUEUE` 的操作目标，内存态 + 偏好持久化。 |
| `PlayHistory.kt` | 播放历史（0.10.6）。起播即记录，最多 200 首，`recent(context)` 供曲库「最近播放」用。 |
| `PlaylistManager.kt` | 播放列表单例。持有歌曲列表、当前索引、模式；随机模式下维护历史栈以支持「上一首」回退。 |

**`ui/`** — 界面

| 文件 | 作用 |
| --- | --- |
| `compose/MimuTheme.kt` | MIMUX 主题封装。以 miuix `lightColorScheme()` 为基底，覆盖主色 `#3482FF`、页底 `#F2F3F5`、卡片纯白。**所有 Compose 页面都要包在 `MimuTheme.Wrap { }` 里**，否则配色不对。 |
| `compose/LibraryScreen.kt` | 「我的音乐」主列表。官方 `SmallTopAppBar` + 播放全部/随机两个快捷行 + 搜索框 + 一个 `Card` 装全部 `SuperArrow` 行；行内可收藏/删除。 |
| `compose/SearchField.kt` | 搜索框（官方 `InputField`）。过滤逻辑在 MainActivity 的 `matches()`：歌名/艺术家/专辑子串匹配，空查询显示全部。 |
| `compose/SettingsScreen.kt` | 设置页。`SuperSwitch`（模糊背景 / 断点续播 / 单曲专辑自动跳下一张 / 扬声器保护）、下拉控件（播放器样式 / 模糊程度 / 睡眠定时 / 音量细度）、`SuperArrow`（回收站 / 检查更新 / 许可 / 指南 / 在线听歌 / 字体）。 |
| `compose/TrashScreen.kt` | 回收站列表。每行 `SuperArrow`，尾部「恢复 / 永久删除」。 |
| `compose/OnlineScreen.kt` | 在线听歌页（0.10.6，0.10.8 多音源）。三级：数据源列表（含最近播放 / 收藏）→ 选中音源的搜索结果；输入防抖 450ms，每行可收藏。 |
| `compose/FontScreen.kt` | 字体页（0.10.6）。导入 TTF/OTF、下载三套 OFL 字体、应用与恢复默认。 |
| `compose/QueueScreen.kt` | 播放队列页（0.10.6）。拖动排序、单条移除、清空。 |
| `compose/PlaylistScreen.kt` | 歌单页（0.10.6）。建 / 改名 / 删 / 播放全部 / 单条移除；失效文件标「文件已不存在」。 |
| `MainActivity.kt` | 主界面宿主。职责：权限申请、MediaStore 扫描、收藏读写、删除确认、断点续播定位；UI 全部委托 `LibraryScreen`。 |
| `SettingsActivity.kt` | 设置页宿主。读写偏好、下发睡眠定时指令、检查更新与版本弹窗、许可说明。 |
| `TrashActivity.kt` | 回收站宿主。读写 `TrashManager`、恢复的写权限补求、确认框。 |
| `IpodPlayerActivity.kt` | **iPod 播放页**（0.10.5 重写，Compose）。经典白底 + 左图右文 + 细进度条 + 手绘点击转盘（MENU / 上一首 / 下一首 / 播放暂停），沿轮盘拖动调音量；MENU 呼出经典菜单。 |
| `MimuxPlayerActivity.kt` | **MIMUX 播放页**（0.10.5 新增，Compose）。模糊封面背景、呼吸封面、自绘可拖拽进度条、药丸快捷区（模式 / 倍速 / 倒放 / 歌词）、三行歌词面板。 |
| `CoverFlowPlayerActivity.kt` | **Cover Flow 播放页**（0.10.7 新增，0.10.8 补播放器，Compose）。按专辑 3D 翻页、侧边封面透视倾斜、封面下方倒影与玻璃高光；**点中间封面浮出曲目弹窗**（不是常驻列表）。底部播放器面板：当前曲目/专辑缩略图、可拖进度、上一首/播放/下一首、模式与音量；正在播放的专辑封面带蓝点。单曲专辑可在设置里开启「自动跳下一张」。 |
| `compose/SpeedSheet.kt` | 倍速弹层（0.10.6）。滑杆 + 可输入数字 + 「还原 1.0×」，范围 0.5×–4×。**这是当前唯一在用的倍速弹层**。 |
| `compose/VolumeSheet.kt` | 应用音量弹层（0.10.8）。Compose Dialog + miuix `Slider` / `TextButton`，替换掉旧的系统 SeekBar 弹窗；同时提供 `warnIfMuted()` 给倒放防呆用。 |
| `compose/MimuxDialog.kt` | 通用 MIMUX 对话框（0.10.8）：确认框、操作菜单、单行输入三种形态，替换全项目残留的 `AlertDialog` / Material3 弹窗。 |
| `compose/MimuxDropdown.kt` | MIMUX 下拉选择行（0.10.5）。`SuperArrow` 触发行 + 弹层选项列表，带缩放淡入动画。 |
| `IpodHomeActivity.kt` | iPod 主菜单（音乐 / 正在播放 / 随机 / 设置 / 退出），照经典 iPod 交互。 |
| `SongDetailsActivity.kt` | 歌曲详情整页。大封面 + 曲库信息卡片 + 文件信息卡片，可滚动。 |
| `OnlineActivity.kt` | 在线听歌宿主（0.10.6，0.10.8 多音源）。扩展清单的下载 / 启用、在线流起播（`ACTION_PLAY_STREAM`）与播放页跳转。 |
| `FontActivity.kt` | 字体页宿主（0.10.6）。系统文件选择器（SAF）取 TTF/OTF，交给 `FontStore` 落盘。 |
| `QueueActivity.kt` | 播放队列宿主（0.10.6）。 |
| `PlaylistActivity.kt` | 歌单宿主（0.10.6）。接收歌单 id 后交给 `PlaylistScreen`。 |
| `GuideActivity.kt` | 首次启动向导宿主（0.10.6 重写，整页 Compose）。四步：欢迎 → 权限与扬声器保护 → 样式 → 手势；`activity_guide.xml` 只剩一个 `ComposeView`。 |
| `ThemeManager.kt` | 主题管理器。管理深浅色、全局风格（MD3 / MIMUX）、播放器样式；`applyTheme()` 在 `setContentView` 前整树换肤。 |
| `WavyProgressBarView.kt` | 自绘波浪线性进度条（早期版本使用，保留）。 |
| `ClickWheelView.kt` | 自绘 iPod 点击转盘。区分「轻点分区」与「环带拖动」，支持 `DRAG_SCRUB`（扫动快进快退）与 `DRAG_VOLUME`（音量）两种模式。 |
| `CircularCoverView.kt` | 自绘圆形封面 + 环形进度（早期版本使用，现由 Wavy 版替代）。 |
| `StackBlur.kt` | **纯 CPU Stack Blur**。滑动窗口实现，复杂度 O(w·h)、与半径无关。API 27 上 `RenderEffect` / RenderScript 都不可用，故自研。 |
| `BlurBackdropLoader.kt` | 模糊封面背景加载。读内嵌封面 → `inSampleSize` 解码到 112px → Stack Blur → `LruCache` 缓存。 |
| `AlbumArtLoader.kt` | 列表/播放页封面加载。`MediaMetadataRetriever` 取内嵌图，缩到 256px，`LruCache` 缓存。 |
| `SwipeRevealLayout.kt` | 可右滑露出操作按钮的列表项容器（传统 View 版，供 iPod 页等使用）。 |
| `SwipeObserverLayout.kt` | 手势旁听容器：不消费触摸，只识别整页左右快扫（播放页左右滑切换歌词层）。 |
| `TrashAdapter.kt` / `IpodSongAdapter.kt` | 传统 View 列表适配器（回收站、iPod 歌曲列表）。 |

> WMD3 弧形播放页（`Wmd3PlayerActivity`）与更早的 `PlayerActivity` 均已在 0.10.5 整页下线并删文件。
> 现在有三个播放页：`MimuxPlayerActivity`（默认）/ `IpodPlayerActivity` / `CoverFlowPlayerActivity`，各自独立自包含，
> 改某个样式时只动它自己的文件，不要在别的页面里加 if。三页共用 `MusicService` 广播协议与 `AlbumArtLoader`。

### 资源 `app/src/main/res/`

| 路径 | 作用 |
| --- | --- |
| `layout/activity_ipod_player.xml` | iPod 播放页容器布局（内容由 Compose 绘制）。 |
| `layout/activity_song_details.xml` | 歌曲详情页布局（封面 + 两张信息卡片）。 |
| `layout/activity_guide.xml` | 向导容器布局（0.10.6 起只剩一个 `ComposeView`，内容全在 `GuideScreen.kt`）。 |
| `layout/activity_main.xml` | 主界面容器（ComposeView）。 |
| `layout/activity_ipod_home.xml` | iPod 主菜单布局。 |
| `layout/item_ipod_song.xml` | iPod 歌曲列表行。 |
| `values/attrs_skin.xml` | **`skin_*` 语义属性定义**。布局只引用 `?attr/skin_*`，不写死色值；两套主题各自映射到自己的色板。 |
| `values/styles.xml` | 主题定义。`Theme.WatchMusic.Base`（MD3 基座）/ `Theme.WatchMusic.Mimux.Base`（MIMUX 基座）/ `Theme.IpodLight.Base`（iPod 基座）。**所有风格属性只在 `.Base` 里声明一次。** |
| `values/styles_mimux_accent.xml` | MIMUX 调色 overlay（10 个强调色 + 2 个底色）。 |
| `values/styles_mimux_window.xml` | MIMUX 窗口样式（Popup / Dialog / 整页 Window）+ 详情页通用行样式。 |
| `values-v23/styles.xml` | API 23+ 资源变体。**只放 `windowLightStatusBar` 这类版本专属项**，靠 `parent` 指向 `.Base` 继承全部风格属性。 |
| `values-night/colors_theme.xml` | MD3 深色色板。MIMUX 固定浅色，不读这里。 |
| `values/colors*.xml` | 三套色板：`colors_theme`（MD3）/ `colors_mimux`（HyperOS）/ `colors_ipod`（经典 iPod）。 |
| `values/strings.xml` | 通用文案。按功能拆分的还有 `strings_online` / `strings_fonts` / `strings_guide2` / `strings_queue` / `strings_speed` / `strings_playlist` / `strings_library` / `strings_library2`。新增界面文字加进对应文件，不要硬编码中文到布局或 Compose。 |
| `values/dimens*.xml` | 尺寸。`screen_safe_*` 是所有页面的统一安全边距。 |
| `drawable/mimux_*.xml` | MIMUX 皮肤资源（卡片、FAB、药丸、进度条、弹出面板、对话框背景）。 |
| `drawable/ic_*.xml` | 矢量图标。 |
| `mipmap-*/` | 应用启动图标。 |

### 构建产物

| 路径 | 说明 |
| --- | --- |
| `app/build/outputs/apk/release/方寸音乐-release.apk` | 交付产物（R8 混淆）。**不入库**，通过 Releases 分发；本机未配置 `signing.properties` 时实为 debug 签名（见上方「签名配置」）。 |
| `app/build/outputs/apk/debug/` | 调试产物，仅供本地验证。 |

## 注意事项

改代码前值得知道的三件事，都是踩过的坑：

1. **切歌必须先停倒放**。`ReversePlayer` 用独立 `AudioTrack`，与 `MediaPlayer` 互不知情。
   任何「开始播放另一首」的路径都要先调 `MusicService.stopAllPlayback()`，
   否则上一首在倒放、下一首在正向，两路声音叠加。

2. **`values-v23` 是整体覆盖式变体**。该文件里声明的同名 style 会完全取代 `values/` 里的，
   未声明的 item 不会继承、只会沿 `parent` 链向上找。所以风格属性只写 `*.Base`，
   两处同名 style 只做 `parent` 指向。曾经的 bug：v23 只同步 2 个 `skin_*`，
   导致 API 23+ 上其余 14 个全部回落到 MD3 色板，MIMUX 皮肤在真机上静默失效。

3. **API 27 上不要用系统模糊**。`RenderEffect` 需 API 31，RenderScript 自 Android 12 废弃，
   Compose `Modifier.blur` 也要 API 31。本项目用自研 `StackBlur`（纯 CPU）。
   想加强模糊就降 `StackBlur.WORK_SIDE`，不要加大半径（收益递减且变慢）。

## 隐私说明

本应用**不收集任何用户数据**，无统计 SDK、无广告、无账号体系。

- 所有音乐信息来自本机 MediaStore，不上传；
- 歌词查询（LRCLIB）、歌曲详情（MusicBrainz / Cover Art Archive）、检查更新（GitHub API）
  均为**单向只读请求**，不附带设备标识、安装 ID 或使用数据；
- 断网时除「在线歌词 / 详情补全 / 检查更新」外，全部功能可正常使用。

## 致谢

- **[Kotlin](https://kotlinlang.org)** — 开发语言（JetBrains，Apache-2.0）
- **[AndroidX / Jetpack Compose](https://developer.android.com/jetpack)** — UI 与基础组件（Apache-2.0）
- **[miuix](https://github.com/miuix-kotlin-multiplatform/miuix)** — MIMUX 官方控件库（Apache-2.0）
- **[Gradle](https://gradle.org) / Android Gradle Plugin** — 构建系统（Apache-2.0）
- **MediaPlayer · MediaStore** — 系统播放内核与本地音乐扫描（Android 开源项目）
- **[LRCLIB](https://lrclib.net)** — 开源歌词库，在线歌词查询
- **QQ 音乐 / 网易云音乐 / 酷狗音乐** — 公开接口，在线歌词来源
- **[MusicBrainz](https://musicbrainz.org)** — 开放音乐数据库（元数据 CC0）
- **[Cover Art Archive](https://coverartarchive.org)** — 开放封面库（图片 CC-BY-SA，仅在线查询展示，不随应用分发）

## 许可证

本项目以 **GNU General Public License v3.0** 开源，并依 GPLv3 第 7 条附加**禁止盈利**条款：

- ✅ 可自由使用、修改、分发（非营利用途）
- ✅ 分发修改版须同样以 GPL-3.0 开源
- ❌ **禁止**付费销售、广告 / 内购变现、付费服务捆绑、数据商业化等营利行为
- ⚠️ 软件按「现状」提供，不附带任何担保

完整条款见 [LICENSE](LICENSE)。商业授权需另行联系作者。
