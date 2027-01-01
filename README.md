# OpenTTS

开源 Android **完全离线**语音克隆 TTS 应用，只使用开源上游组件。界面语言：仅简体中文。界面截图在 `docs/ui-reference/`（`opentts-*` = 旧版界面，`v2/` = 当前界面）。

## 功能

| 功能 | 实现 |
| --- | --- |
| 标准引擎（ZipVoice，CPU / INT8） | sherpa-onnx 2.0.4 AAR + `ZipVoiceEngine`（distill int8 + Vocos 声码器，186 MB） |
| Pokka Mini（免参考文本引擎，默认） | **真正的 Pokka Mini**：`bgub/pokka` 1.1 Q8（Apache-2.0），纯 Rust 运行时用 cargo-ndk 交叉编译为 `libpokka_jni.so`（6.9 MB，arm64），`third_party/pokka/pokka-jni` 为 JNI 桥；模型 154 MB 从 hf-mirror 按文件下载或本地导入 zip；支持中/日/韩等 15 种语言、5–10 s 音频零样本克隆、无需参考文本；模拟器中文 RTF 0.12–0.4 |
| 音色列表 / 分组 / 搜索 / 批量管理 / 移动分组 | `HomeScreen`（批量管理是音色页的内联多选模式） |
| 创建音色：选文件 / 录音 / 波形裁剪 / 自动推荐片段 / 试听片段 | `VoiceEditScreen` + `WaveformTrim`，录音走 AudioRecord 24 kHz |
| RNNoise 降噪 | 从源码（BSD-3）用 NDK 编进 APK（`librnnoise_jni.so`，130 KB），Off / Light / Standard / Strong；不可用时回退频谱减法 |
| 去静音 / 24 kHz 抗混叠重采样 / 归一化 | `Dsp.kt` `ReferenceProcessor` |
| 参数：名称 / 参考文本 / 语言 / num_steps / 语速 / 增益（音色一律按名称调用；`/api/voices` 的 `alias` 即名称，`tags`、`description` 固定返回空字符串） | |
| 发音规则（正则 = 替换，增删改、导入/导出文本） | `RulesScreen` + `Backup.rulesToText` |
| 本地 HTTP API（对外提供服务）：OpenAI 兼容、/api/tts、Legado 导入、角色 / 固定角色 / 对话锁 / 多角色配置 / 环境音 / pools | `TtsHttpServer` |
| 多角色 `<<角色（音色）>>` + 对话锁 | `Synthesizer.synthesizeMultiRole` |
| 环境音 / BGM 混入朗读 | `AmbienceMixer`（files/ambience/{bgm,sfx,ambient}） |
| 系统 TTS 引擎 + 息屏保活 | `OpenTtsService` + `KeepAliveService` |
| 模型管理：在线下载（断点续传、SHA-256）/ 本地导入 / 删除 / 线程数 | `ModelManager` |
| 引擎运行库按需下载（JNI 不进 APK） | `RuntimeLoader`（下载官方 AAR → 解压 ABI 库 → `System.load`） |
| 试音（自定义文本合成、RTF、实时日志、清理日志）、导出诊断日志 | `BenchmarkScreen` + `Logs` |
| 音色包导出 / 导入（合并或替换，含参考音频；发音规则与 API 配置不受影响） | `Backup` + `ImportExportSheet` |
| 主题（系统 / 浅 / 深） | `Theme.kt`（Signal 配色，见下）+ `values/strings.xml`（仅简体中文） |
| 欢迎页 / 法律声明 / 帮助 / 致谢 / 关于 | `WelcomeScreen` `InfoScreens` |

## 界面（v2，2027-01 重新设计）

设计语言「Signal」：暖纸色 / 墨色底 + 单一橙色强调色（动作、选中、默认音色），发丝线面板代替阴影卡片，圆角 10（控件）/ 16（面板）/ 24（底部弹层），技术值（RTF、端口、URL、正则、日志）用等宽数字。签名元素是**波形**：每个音色的参考音频画成它的缩略波形，试听时波形跟随播放起伏（系统关闭动画时保持静止）。

| 旧版 | 新版 |
| --- | --- |
| 单栈 + 顶栏齿轮 / 搜索 / 溢出菜单 | 三个顶层 Tab：音色 / 试音 / 设置；≥600dp 宽度自动换成左侧 NavigationRail |
| 「添加音色」藏在溢出菜单 | 扩展 FAB「创建音色」；空状态里也有同一个按钮 |
| 批量管理是独立页面，重复一份列表 | 音色页内联多选：长按一行或菜单「批量管理」进入，顶栏显示数量 + 全选，底部操作条 分组 / 精度 / 删除，返回键先退出多选 |
| 创建页的保存按钮在表单末尾 | 保存栏固定在底部；草稿（含已选音频、裁剪范围）旋转后保留 |
| 录音是 AlertDialog | 底部弹层：等宽计时器 + 开始 / 停止 |
| 规则：复选框 + 溢出菜单添加 | 每行一个开关，FAB 添加，底部弹层编辑，正则等宽字体 |
| 首页顶栏随列表滚走 | 顶栏固定；列表在宽屏上限宽 720dp，表单 / 设置上限 640dp |

主题、系统栏图标明暗跟随应用主题（旧版在「深色」+ 浅色系统下状态栏图标会看不清）；启动图标同步换成墨底橙色波形（含 adaptive / monochrome）。截图见 `docs/ui-reference/v2/`。

## 构建

```bash
scripts/get-aar.sh        # 首次：下载编译用的 sherpa-onnx AAR（42 MB，校验 SHA-256）
scripts/build-pokka.sh    # 首次：用 cargo-ndk 交叉编译 Pokka Mini 运行时（需 rustup + aarch64-linux-android target + cargo-ndk）
# 需要 Android NDK（RNNoise 由 CMake 从 app/src/main/cpp/ 源码编译，产物约 130 KB/ABI）
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
export JAVA_HOME=~/.sdkman/candidates/java/jdk-21.0.13+9/Contents/Home
./gradlew :app:assembleRelease
```

产物 `app/build/outputs/apk/release/app-release.apk` —— **约 2.1 MB**（R8 混淆 + 资源裁剪，用本机 debug keystore 签名，可直接安装）。debug 包约 20 MB。

### 体积策略：大文件一律外部按需下载

| 组件 | 大小 | 处理 |
| --- | --- | --- |
| **Pokka Mini 运行库（`libpokka_jni.so`）** | 5.8 MB | 打包进 APK（无公开托管地址，无法按需下载）；arm64 only |
| sherpa-onnx JNI 库（`libsherpa-onnx-jni.so`） | 25 MB | 不打包进 APK。`RuntimeLoader` 首次使用时下载官方 AAR（40 MB，校验 SHA-256）→ 解压出当前 ABI 的 `.so` → `System.load` 从应用私有目录加载 |
| ZipVoice 模型（decoder / encoder / Vocos 声码器 / 词典） | 177 MB | 不打包。`ModelManager` 从 hf-mirror 下载 `zv-int8.zip`（校验 SHA-256，断点续传），或从本地 `.zip / .tar.bz2` 导入 |
| 内置音色 | — | 无；由用户自己导入 / 录制参考音频 |

`app/libs/sherpa-onnx.aar` 只在编译时提供 Kotlin API（260 KB），`packaging.jniLibs.excludes` 把它的 native 库排除掉；它本身也被 `.gitignore`，用 `scripts/get-aar.sh` 获取。

### 离线安装（本地文件导入）

两个大文件都已在 `~/Downloads/OpenTTS-model/` 下好，拷到手机后，在「设置 → 模型管理」里点「本地导入」即可，不用联网：

| 文件 | 大小 | 导入到 |
| --- | --- | --- |
| `sherpa-onnx-static-link-onnxruntime-2.0.4.aar` | 42 MB | 「引擎运行库」卡片的「本地导入运行库（.aar）」 |
| `zv-int8.zip` | 186 MB | 「标准模式」卡片的「本地导入模型」 |
| `pokka-mini-q8.zip` | 150 MB | 「Pokka Mini（推荐）」卡片的「本地导入模型」—— 推荐引擎，支持中文 |
| `sherpa-onnx-pocket-tts-int8-2026-01-26.tar.bz2` | 98 MB | 「Pocket TTS」卡片的「本地导入模型」（可选引擎，仅欧洲语系） |

## 已验证（Android 14 模拟器，2026-12-31）

- 端侧合成：`/api/tts?voice=local` 真实 ZipVoice 推理，3 s 音频约 3.8 s（含首次加载 2.2 s，模拟器 2 线程）
- UI 全流程：欢迎页 → 主页 → 设置 → 模型管理 → 创建音色（选文件 → 自动推荐片段 → 填写 → 保存并启用）→ 主页出现新音色 → 试听 → 基准测试出 RTF
- HTTP API 全部路由（本机 mock 上游）：OpenAI 兼容 wav/mp3/pcm、/api/tts、Legado、roles / fixed roles、multirole config、ambience 会话、pools、400/404 错误体
- 发音规则、Legado `speed=12 → 1.2x`、Bearer 透传、多角色两段拼接、对话锁、上游 mp3 端侧解码
- 仅简体中文字符串资源（含引擎层错误文案）；无 AndroidRuntime 崩溃
- 系统 TTS 路径（探针 app 冷启动调用默认引擎）：Pokka 与标准引擎均 onStart → 分句流式推送 → onDone；`onGetVoices` 的 `features` 不能为 null、`start()` 的第三个参数是声道数 1（这两处曾导致系统 TTS 设置页崩溃、设为默认后无声）
- 「默认引擎」状态：读 `Settings.Secure.TTS_DEFAULT_SYNTH`（`tts_default_synth`，旧代码读的 `tts_default_speech_engine` 不存在所以永远显示未设为默认）并监听该键变化；内置分组的显示名固定为「默认」，不依赖存储的 name

未验证：Legado 实际朗读、真机录音流程（模拟器无麦克风输入）、Pocket TTS 的真机速度。

## 引擎与加速

| 引擎 | 模型 | 中文 | 参考文本 | 速度（模拟器 RTF） | 加速 |
| --- | --- | --- | --- | --- | --- |
| **Pokka Mini**（默认，主页芯片 "Pokka"） | bgub/pokka 1.1 Q8，154 MB | ✅ 15 语种 | 不需要 | 0.12–0.4 | CPU NEON；GPU 可选（见下） |
| 标准模式（ZipVoice distill） | 186 MB | ✅ 中英 | **必须** | 0.5–0.8（num_steps=2 时 0.47） | CPU |
| Pocket TTS（可选） | 98 MB | ❌ 自动回退标准引擎 | 不需要 | 0.36（欧洲语系） | CPU |

**GPU**：Pokka 的运行库支持 wgpu（Android 上走 Vulkan），`POKKA_FEATURES=gpu scripts/build-pokka.sh` 即可编出 GPU 版（库 11.5 MB，已验证在模拟器上能加载 `wgpu` 后端）。但对这个 91M 参数的小模型，GPU 比 NEON CPU 更慢（上游数据：纯 Rust CPU 39.7× 实时 vs WebGPU 17.6×），且库大 4.6 MB，所以默认不开；ZipVoice 侧（sherpa-onnx / ONNX Runtime）只有 CPU 路径，高通 NPU 需要专有 SDK，不做。
