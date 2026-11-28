# 更新日志 Changelog

所有对用户可见的重要变更都记录在本文件。格式参考 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循语义化版本（项目实际使用 `x.y.z-beta` 后缀表示测试版）。

## Unreleased

代码已含、尚未单独发版的改动：

- APK 产物改名「方寸音乐-release.apk / 方寸音乐-debug.apk」（`base.archivesName`，applicationId 保持 `com.fangcun.music` 不变）。
- 设置页新增 MIMUX 调色板：主色 / 背景色点选切换、一键重置（与 WMD3 皮肤同一套色板逻辑）。
- 开源化改造：正式签名（keystore 与口令）移出仓库，改为 `signing.properties` / gradle 属性注入，未配置时 release 退回 debug 签名；新增 README / LICENSE（Apache-2.0）/ .gitignore / 本更新日志。

## 0.10.1-beta (versionCode 17)

### 修复

- **回收站权限修复（DW99 上必现失败）**：Android 8.1 传统存储模型下，回收站对共享存储的移动 / 恢复需要 `WRITE_EXTERNAL_STORAGE`；Manifest 补声明（`maxSdkVersion 32`），`MainActivity` 在 API ≤32 时读 + 写合并为同一数组申请、回调同时校验两项。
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
- 交付约定确立：DW99 系统会清除 Debug 包，一律交付正式签名 release 包。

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
