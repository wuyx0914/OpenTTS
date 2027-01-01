# 更新日志

记录 OpenTTS 每个版本里使用者能看到的变化，格式参照 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循语义化版本。

仓库历史在 0.5.1 处合并为一次提交，更早版本（≤ 0.5.0）没有逐版本的记录；那些版本积累下来的功能见 [README](README.md#功能)。

## [Unreleased]

暂无。

## [0.6.0] - 2027-01-01

### 新增

- 创建音色支持视频文件（mp4 / mkv / webm 等）：选择器放开 `video/*`，解码器取容器里的第一条音轨。视频容器只保留前 5 分钟音轨，超出时提示。
- 试音页「保存」：把合成结果以 WAV 写到 `下载/OpenTTS/<音色名>-<时间>.wav`。Android 10 及以上走 `MediaStore.Downloads`，Android 9 及以下走文件 API 并申请存储权限。

### 变更

- 试音页的「合成并播放」拆成「合成」和「播放」两个按钮：合成不再自动播放，播放走上一次合成的结果。
- 导入的音频 / 视频统一存成 `original.wav`（原来按扩展名存 `original.<ext>`），不再把整段视频拷进应用私有目录。
- 压缩格式解码改为按文件路径流式读取、逐块下混，不再把整个文件读进内存；原来固定解码第 0 条轨道，视频会解到画面轨而失败。

### 修复

- HTTP API 的 `engine=pokka` 原来被当成 Pocket TTS（中文文本再被转到标准引擎），现在真正选中 Pokka Mini；Pokka 未安装时返回 400。此前没有任何参数值能从 API 指定 Pokka。

## [0.5.1] - 2027-01-01

### 变更

- 界面全面重做为「Signal」设计语言（v2），截图见 `docs/ui-reference/v2/`：
  - 单栈 + 顶栏齿轮 / 搜索 / 溢出菜单 → 三个顶层 Tab（音色 / 试音 / 设置），宽度 ≥ 600dp 时换成左侧 NavigationRail。
  - 「添加音色」从溢出菜单改为扩展 FAB，空状态里也有同一个按钮。
  - 独立的批量管理页 → 音色页内联多选：长按一行或菜单进入，顶栏显示数量 + 全选，底部操作条 分组 / 精度 / 删除，返回键先退出多选。
  - 创建页的保存按钮从表单末尾改为固定在底部；草稿（含已选音频、裁剪范围）旋转后保留。
  - 录音从 AlertDialog 改为底部弹层：等宽计时器 + 开始 / 停止。
  - 发音规则：每行一个开关，FAB 添加，底部弹层编辑，正则用等宽字体。
  - 首页顶栏固定；列表宽屏上限 720dp，表单 / 设置 640dp。
  - 系统栏图标明暗跟随应用主题；启动图标换成墨底橙色波形（含 adaptive / monochrome）。

### 修复

以下修复已包含在 0.5.1 中，引入它们的确切版本没有记录：

- 深色主题 + 浅色系统下状态栏图标看不清。
- 「默认引擎」永远显示未设为默认：改读 `Settings.Secure.TTS_DEFAULT_SYNTH` 并监听该键变化；内置分组的显示名由代码固定，不依赖存储的 name。
- 系统 TTS：`onGetVoices` 返回的 `features` 为 null 会让系统 TTS 设置页崩溃；`callback.start()` 的第三个参数是声道数（应为 1），传错会导致设为默认后无声。

[Unreleased]: https://github.com/wuyx0914/OpenTTS/compare/2dafc1b...HEAD
[0.6.0]: https://github.com/wuyx0914/OpenTTS/compare/55bfb7b...2dafc1b
[0.5.1]: https://github.com/wuyx0914/OpenTTS/commit/55bfb7b
