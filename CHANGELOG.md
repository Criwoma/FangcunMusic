# 更新日志 Changelog

所有对用户可见的重要变更都记录在本文件。格式参考 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循语义化版本（项目实际使用 `x.y.z-beta` 后缀表示测试版）。

## Unreleased

### 修复

- **关于页与致谢页的设备描述有误**：「目标设备」与「真机运行平台」两处此前沿用了错误的型号名，现改为客观描述（方屏智能手表 · Android 8.1 · MIMU UI），系统版本号同步更正为 MIMU UI 2.1.1；README 与官网「适配设备」一节同步更正。

## 0.10.4-beta (versionCode 20)

### 修复

- **切歌无限跳曲（严重）**：切歌时不停提示「文件不可访问，已跳过」并疯狂跳曲、无法播放。
  根因是失败计数在 `playSong` 的 `start()` 之后清零，而**坏文件的 `start()` 也返回成功**，
  真正的失败由异步 `onError` 回报 —— 计数永远清不到底，形成死循环。
  现改为按路径记录失败集合（同一首不重试第二次）、以「播放进度真的推进」作为健康信号、
  全列表都失败时停止并提示，不再绕圈。

### 改进

- **列表版式改紧凑版**：真机实测发现上一版顶部操作区 + 搜索区吃掉了约 280px，
  一屏**只能看到 1 首歌**。现压缩为「一行两个小按钮 + 紧凑搜索框」，
  单行高度从 ~64dp 降到 52dp，一屏可见 4~5 首。
- 行背景改用略深的浅蓝灰，与白色卡片形成明确对比（此前与页面同色、行与行糊在一起）。
- 删除/收藏图标从 48dp 的 `IconButton` 改为 30dp 自定义点击区，不再把文字挤成两行。

### 已知问题

- 部分繁体字显示为 □（如 `東南苦行山` → `□南苦行山`）。**属设备系统字库缺字，非应用问题**，
  经确认不修：MediaStore 数据正确，设备 `NotoSansCJK-Regular.ttc` 只注册 400 字重，
  代码已统一 400 字重仍缺字，说明是系统字库本身的问题。

## 0.10.3-beta (versionCode 19)

### 新增

- **官方网站上线**：[criwoma.github.io/FangcunMusic](https://criwoma.github.io/FangcunMusic/)，由 GitHub Pages 托管，源码在 `docs/`。含功能说明、设备适配、安装步骤、构建指引、版本列表与隐私说明。

### 改进

- **「我的音乐」列表版式重做**：按官网首页手表示意图的视觉语言 1:1 移植 —— 每行浅灰圆角卡片（11dp）、浅蓝圆角封面块、标题/艺术家双行、右对齐时长，并用更大字号提升方屏可读性。
- **播放页观感对齐官网**：中心时间字号 30→34sp 并启用等宽数字（`tnum`，走动时不抖动），播放键 72→76dp、阴影 6→10dp，两端时间同样启用等宽数字。

## 0.10.2-beta (versionCode 18)

### 新增

- **搜索**：主列表顶部新增搜索框（官方 `InputField`），按歌名 / 艺术家 / 专辑模糊匹配，大小写不敏感，实时显示结果数。与「只看收藏」是「与」关系，可叠加使用。
- **播放全部 / 随机播放**：列表上方新增两个快捷操作。「播放全部」会先把模式切成顺序再播（否则在随机模式下点它会得到乱序结果），「随机播放」切随机并立即从一首开始。

### 修复

- 列表在「有查询但无命中」时与「曲库为空」共用同一提示，容易让用户误以为歌曲丢失；现在区分显示「没有匹配的歌曲」。


代码已含、尚未单独发版的改动（0.10.2 / 0.10.3 两批）：

### 修复

- **MIMUX 皮肤在真机上退化为 MD3（阻断级）**：`values-v23/styles.xml` 是整体覆盖式资源变体，此前 `Theme.WatchMusic.Mimux` 只同步了 2 个 `skin_*`，其余 14 个在 API 23+ 沿 parent 回落到 `SkinBase`（MD3 青绿），导致 MIMUX 蓝、白卡、无描边在 API 27 的 目标设备 上全部不生效。现改为所有风格属性只在 `*.Base` 声明一次，`values` 与 `values-v23` 的同名 style 仅做 parent 指向 + 版本专属项（`Theme.IpodLight` 同样处理）。
- **倒放时切歌导致两首歌同时出声（严重）**：倒放走独立的 AudioTrack，与 MediaPlayer 是两条通道；此前切歌只 `mediaPlayer.reset()`，倒放引擎仍在写 PCM。新增 `stopAllPlayback()`：先广播全局停止、再停两套引擎、最后装载新曲；`exitReverse()` 也去掉早退、改为无条件停引擎。
- **退出倒放后跳回发起位置**：此前 `exitReverse()` 先释放引擎再恢复，位置只能回落到「发起倒放处」，倒放到一半退出会白跳。现先读引擎位置、再释放、最后恢复。
- **iPod 播放器「整个不见了」**：`MainActivity` 点歌写死跳弧形版，设置/向导里选「iPod 转盘」后永远进不去。新增 `PlayerRouter` 统一分发，主界面、通知栏点击共用，杜绝再写死。
- **切歌瞬间界面仍显示上一首在走**：新增 `BROADCAST_GLOBAL_STOP`，切歌前先广播，界面/通知立即进入停止态。

### 新增

- **模糊封面背景（WMD3 播放页）**：用当前歌曲封面**程序化模糊**后铺满背景，可开关、三档模糊程度（轻 6 / 标准 12 / 重 20）。因 目标设备 是 API 27，`RenderEffect`（需 API 31）与 RenderScript（Android 12 废弃）都不可用，故纯 CPU 实现 Stack Blur（滑动窗口，O(n) 与半径无关），并先降采样到 112px 再模糊以保证手表上流畅。
- **iPod 播放页整页重写**：补上专辑封面（旧版只有文字，视觉上像坏了一半）、点击歌名打开歌词（含逐行高亮与点击跳转）、响应全局停止。
- **歌曲详情页整页重做**：原为 `AlertDialog`，在 368×448 方屏上信息被截断且窗口与 MIMUX 割裂；改为独立页面 `SongDetailsActivity`，整页 MIMUX、大封面 + 曲库/文件两张信息卡片、可滚动。
- **右滑收藏 / 删除**：我的音乐列表右滑露出两个操作按钮（新增 `SwipeRevealLayout`），收藏为新增功能（`FavoriteStore`，按文件路径存 SharedPreferences，恢复回收站歌曲后收藏自动回来）。
- **收藏筛选**：主界面标题栏星标可切换「只看收藏」，无需重新扫库。
- **睡眠定时**：5/10/15/20/30/45/60/90 分钟，到点自动**暂停**（保留进度）；倒计时活在 Service 内，锁屏/退出设置页仍继续。
- **断点续播**：再次进入应用自动定位到上次曲目与进度（**不自动播放**）；可在设置页关闭；进度按 5 秒取整并做写盘节流，避免 300ms 一次的状态广播磨损 flash。
- **丢失文件自动跳过**：扫描阶段用 `File.canRead()` 过滤 MediaStore 中已删除/不可访问的条目并提示数量；播放时若文件仍不可用，自动跳下一首（带死循环保护）。

### 变更

- **全面接入 Compose + MIMUX 官方控件**（用户解除「禁用 Compose」约束）：新增 `ui/compose/`，其中 `MimuTheme`（miuix 色板封装）、`LibraryScreen`、`SettingsScreen`、`TrashScreen` 全部使用官方 `SmallTopAppBar` / `Card` / `SmallTitle` / `SuperArrow` / `SuperSwitch` / `SuperCheckbox` / `IconButton`。
  - **列表范式修正**：HyperOS 列表是「**一张 Card 里连续排多行**」，不是每行一张卡片。上一版给每首歌包 Card，导致每条目成了独立圆角块、观感完全不对；现已改为单个 Card 容器 + N 行 `SuperArrow`。
  - 构建栈同步升级以命中本地缓存（本机 Gradle 只有 jetbrains 插件的 `gradle96` 变体）：Gradle 8.14.3 → **9.8.2**、AGP 8.13.2 → **9.4.1**、Kotlin 2.2.10 → **2.4.21**；AGP 9 起 Kotlin 支持内置，`org.jetbrains.kotlin.android` 插件必须移除，`kotlinOptions` 改为顶层 `kotlin { compilerOptions { } }`。
  - **minSdk 21 → 23**：miuix-android 0.8.8 自身声明 minSdk 23，低于 23 时 Manifest 合并直接失败。目标设备 是 API 27，不影响交付。
- **回收站整页改为 MIMUX**：原页面是 WMD3 时代的 View 布局且没有自己的 Activity 主题，进入瞬间窗口底是深色 —— 用户看到「黑屏一下」再跳进老界面。现整页 Compose + MIMUX 浅色底，并在清单里显式指定 `Theme.WatchMusic.Mimux.Window`。
- **播放页进度环改为 WMD3 波浪进度条**（`WavyCircularProgressView`），并把歌名/时间/控制区整体上移（`gravity` 去掉 `center_vertical` + 负上边距）。
- **播放通知扩充控件**：在「上一首 / 播放暂停 / 下一首」之外增加「播放模式」（标题即当前模式）、「倒放」（标题即开关态）、「睡眠定时」（点一下设 15 分钟，计时中点击取消）。所有 action 走 `PendingIntent.getService` 直达 Service，锁屏与后台均有效；核心三键固定在前三位，保证折叠视图仍可完成基本控制。
- **返回键补齐**：iPod 播放页新增顶栏返回键（此前完全没有返回入口）；播放页底部曲库键改为返回图标；设置页与回收站顶栏均有返回。
- **「完全遵循 WMD3」播放页下线**（`Wmd3PlayerActivity` 停用并移出清单），设置页与向导里的该样式选项同步移除，历史偏好值 1 自动迁移为弧形版。
- **设置页以外的窗口统一 MIMUX**：新增 `styles_mimux_window.xml`（Popup / Dialog / 整页 Window）、`mimux_popup_bg`、`mimux_dialog_bg`。
- APK 产物改名「方寸音乐-release.apk / 方寸音乐-debug.apk」（`base.archivesName`，applicationId 保持 `com.fangcun.music` 不变）。
- 开源化改造：正式签名（keystore 与口令）移出仓库，改为 `signing.properties` / gradle 属性注入，未配置时 release 退回 debug 签名；新增 README / LICENSE（Apache-2.0）/ .gitignore / 本更新日志。

### 已知问题

- 自定义强调色/底色仍只落盘不生效：`ThemeManager.accentOverlayFor/bgOverlayFor` 只匹配 11 个预设强调色与 3 个预设底色，非预设 ARGB 返回 0、不叠加 overlay，且色板选中点也依赖同一查表逻辑。预设色板本身正常。待定方向：运行时动态构造 overlay，或移除自定义入口降级为仅预设。

## 0.10.1-beta (versionCode 17)

### 修复

- **回收站权限修复（目标设备 上必现失败）**：Android 8.1 传统存储模型下，回收站对共享存储的移动 / 恢复需要 `WRITE_EXTERNAL_STORAGE`；Manifest 补声明（`maxSdkVersion 32`），`MainActivity` 在 API ≤32 时读 + 写合并为同一数组申请、回调同时校验两项。
- 恢复 R8 压缩第一步：release `isMinifyEnabled = true`（`isShrinkResources` 待构建通过后再开）；proguard 修正 model 包名 keep 规则；构建堆内存 1024m → 1536m（1024m 下 R8 反复崩 daemon）。

### 改进

- iPod 页打磨：歌曲列表改 RecyclerView 虚拟化（新增 `IpodSongAdapter`，几百首歌只构建可见行），行右侧补时长，正在播放用经典 iPod 蓝强调。
- MD3 主题收尾：`Theme.WatchMusic` 补 `windowBackground` / `colorPrimaryDark`（values 与 values-v23 同步），MIMUX 块补 `colorPrimaryDark`。
- 注释与文案对齐：iPod 播放页头注释改 DRAG_SCRUB 描述、激活向导注释改「五步」并按真实顺序。

## 0.10.0-beta (versionCode 16)

- **全局风格体系（核心重构）**：从「运行时逐 View 着色」改为「套用整套风格主题」——新增语义属性 `skin_*`（`attrs_skin.xml`），布局 / 代码只引用 `?attr/skin_*`；`ThemeManager.applyTheme()` 在 `setContentView` 之前 setTheme，整棵视图树一次性换肤。
- **MIMUX 主题**：HyperOS 浅色玻璃观感（页底 `#F2F3F5`、卡片纯白、主色蓝 `#3482FF`、卡片圆角 16dp），独立资源 `colors_mimux.xml` / `dimens_mimux.xml` / `drawable/mimux_*`。
- **深浅色模式**：`values/` + `values-night/` 成对色键 + `AppCompatDelegate`；MIMUX 固定浅色。
- **激活向导**：`GuideActivity`，5 步（欢迎 → 选风格 → 选深浅色 → 选播放器样式 → 手势教学），首次未完成自动出现。
- **回收站**：`TrashManager`（移入应用私有 `files/trash/` + `trash_index.json` 索引）+ `TrashActivity`，可恢复 / 永久删除。

## 0.9.0-beta (versionCode 15)

- **倒放完全重做（核心）**：旧实现 `MediaPlayer.setSpeed(-speed)` 负倍速在展锐 8541E / Android 8.1 硬件解码器上不被支持。新增 `ReversePlayer` 软件倒放引擎：MediaExtractor + MediaCodec 解码为 16bit PCM 缓存 → RandomAccessFile 自后向前按帧反向读取 → AudioTrack 播放，不依赖系统负倍速能力。进入倒放 = 暂停 MediaPlayer 记录进度并交引擎接管；退出倒放 = 停引擎从记录进度恢复正向；倒放自然播到开头自动恢复正向；onDestroy / onError / 倍速切换均同步释放引擎避免线程泄漏。
- iPod 转盘新增 **DRAG_SCRUB 扫动快进 / 快退**（顺时针快进 / 逆时针快退，每 10° = 3s），与主菜单 DRAG_VOLUME 并存。
- 倒放（负速度）时播放页本地插值按绝对值正向推进，避免进度回跳。

## 0.8.2-beta (versionCode 14)

- 「完全遵循 WMD3」改版：波浪进度条改为**环形波浪线围着中央播放 / 暂停按钮**（`WavyCircularProgressIndicator` 形态，上一首 / 下一首在环内两侧），波浪推进随播放位置 / 时长走，沿环拖动 = seek。
- iPod 主界面照抄真 iPod 主菜单（音乐 / 正在播放 / 随机播放 / 设置 / 退出 iPod，右侧箭头 + 分割线 + 蓝高亮）。
- WMD3 页时间裁切修正。

## 0.8.0 / 0.8.1-beta (versionCode 12–13)

- **包名 / 代号改名**：`com.devtools.watchmusic` → `com.fangcun.music`，仓库代号 WatchMusicPlayer → FangcunMusic（旧包卸载后装新包）。
- 歌词入口改为点击弧环中心时间，seek 后即时矫正歌词。
- 歌曲详情新增专辑 / 年份 / 艺人信息与封面图（MusicBrainz + Cover Art Archive 开源 API，带缓存）。
- 新增蓝牙控制（MediaSession 回调接管 AVRCP 播放 / 暂停 / 切歌 / seek + 媒体按键接收器 + 拔耳机自动暂停）。
- 播放通知升级：进度条 + 当前歌词行（节流刷新）+ 上一首 / 播放暂停 / 下一首。
- iPod 浅色化（白底黑字蓝高亮）+ 转盘逻辑对齐真 iPod（环形拖动 = 音量，中心 = 播放暂停，Menu = 回主菜单）+ 新增 iPod 主界面。
- 「完全遵循 WMD3」独立成页（`Wmd3PlayerActivity`）：官方 LinearWavyProgressIndicator 波浪线进度条形态 + WMD3 圆形控制组。

## 0.7.2-beta (versionCode 11)

- 修复弧形进度环卡 00:00 的 bug（真机 0s / 6s 截图验证）。
- 新增第三风格「完全遵循 WMD3」（原生 SeekBar / 控件，无自绘）；设置页重开风格选择器（弧形版 / 原生版 / iPod 转盘三选一）。
- 歌词改为向左滑呼出 / 向右滑收起（`SwipeObserverLayout` 手势观察层）。
- 歌曲详情新增专辑 / 年份 / 艺人信息与封面图（MusicBrainz + Cover Art Archive 开源 API，带缓存）。

## 0.7.0-beta (versionCode 9)

- 新增 iPod 风格播放页（`IpodPlayerActivity` + `ClickWheelView` 自绘点击转盘）：顶部歌名栏、艺术家 + 双端时间 + 细进度条、经典点击转盘；入口在 WMD3 播放页「更多」菜单；复用广播协议未改 `MusicService`。

## 0.6.1-beta

- WMD3 弧形改版（真机反馈后重构）：按官方 ArcProgressIndicator 形态把播放条改成**弧形进度环**（沿环拖动即可 seek）；点任意处进全屏歌词；歌曲详情收纳进「更多」菜单。
- 歌词同步修复（服务端 300ms 高频广播 + 本地按倍速插值 + 300ms 提前量）。
- 旧黑胶 / 频谱 / 合体风格移除（频谱引擎与录音权限一并删除），样式切换机制保留。

## 0.6.0-beta

- 歌词 + 歌曲详情：点封面呼出面板；同名 `.lrc` → LRCLIB 开源歌词库在线查询两级来源；带时间戳歌词逐行主色高亮自动滚动。
- 倍速 0.5x–2x 六档循环（持久化，暂停态下变更自动回同步）。
- 倒放（实验性初版：负倍速实现，后于 0.9.0 重写为软件倒放）。
- 四种播放风格（WMD3 封面 / 黑胶旋转 / 频谱圆环 / 黑胶 + 频谱合体）。
- 交付约定确立：目标设备 系统会清除 Debug 包，一律交付正式签名 release 包。

## 0.5.0-beta

- 新增「设置」页（WMD3 卡片式）：关于（应用名 / 版本 / 目标设备）+ 致谢清单。
- WMD3 圆形胶囊化：列表封面圆形化、主页圆形设置钮、空状态图标。

## 0.4.1-beta

- 播放页按「主角大封面」构图重设计：大封面居中做主角、定制圆头粗轨道 SeekBar + 光晕 thumb、双端时间、渐变 FAB；三方向设计稿选定方向 A 落地。
- 列表页加时长、当前播放主色高亮、卡片描边涟漪。

## 0.4.0-beta

- 进度条拖动跳转（SeekBar 拖动预览、松手 seek）。
- 播放模式切换：顺序 / 列表循环 / 单曲循环 / 随机（随机模式「上一首」可沿历史回退；模式持久化）。
- 专辑封面显示（列表缩略图 + 播放页封面，无封面显示音符占位图）。
- 播放页时间每秒走动（服务端 1s 定时广播）。
- 应用显示名由「音乐播放器」更名为「方寸音乐」。
