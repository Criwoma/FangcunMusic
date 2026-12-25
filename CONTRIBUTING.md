# 贡献指南

感谢关注方寸音乐。本项目主要面向 **368×448 方屏 Android 手表**，改动前请先了解目标设备的约束。

## 提交前

1. **编译通过**：`./gradlew assembleRelease`（含 R8）。CI 不可用时请附上本地构建结果。
2. **不要提交本机信息**：`local.properties`、`signing.properties`、任何绝对路径与口令。
   仓库已配置 `.gitignore`，但请自行确认 `git status` 中没有意外文件。
3. **不要在 PR 中附带 APK**：产物通过 Releases 分发。

## 代码约定

- **语言**：Kotlin。UI 使用 Jetpack Compose + MIMUX 官方控件（`top.yukonga.miuix.kmp`）。
  新增界面请复用 `ui/compose/` 下的行控件（`SuperArrow` / `SuperSwitch` / `SuperCheckbox`），
  不要手写 LinearLayout 拼列表。
- **列表范式**：一张 `Card` 内连续排多行，行间用组件自带分隔线；**不要**给每一行单独包 Card。
- **硬件事实**：设备是 ARM64（`arm64-v8a`）、API 27、**方屏**。不要引入需要 API 31+ 的能力
  （如 `RenderEffect` 模糊、Compose `Modifier.blur`）而不提供降级路径。
- **倒放**：走 `ReversePlayer`（独立 AudioTrack）。任何「开始播放另一首」的路径都必须先调
  `MusicService.stopAllPlayback()`，否则会与 MediaPlayer 同时出声。
- **播放页入口**：统一走 `PlayerRouter.intent(context)`，不要写死 `PlayerActivity`。

## 提交信息

使用中文或英文均可，建议格式：

```
<范围>: <做了什么>

<为什么这么做（可选）>
```

示例：`player: 切歌前先停倒放引擎`、`ui: 列表改用单个 Card 容器`。

## 许可证

提交代码即表示同意以 [GNU GPL v3](LICENSE) 为基础、并遵守 [AI 使用限制附加条款](AI-RESTRICTION.md) 授权。
请勿引入无版权或与本项目许可不兼容的第三方代码。
