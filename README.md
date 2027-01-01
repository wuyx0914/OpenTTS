# OpenTTS

开源 Android **完全离线**的语音克隆 TTS：用 3–10 秒参考音频在本机克隆一个音色，再用它朗读任意文字。只使用开源上游组件，音频不出设备。

版本 0.7.0 · [更新日志](CHANGELOG.md) · [代理协作约定](AGENTS.md) · 源码 <https://github.com/wuyx0914/OpenTTS>

- 最低 Android 7.0（API 24），targetSdk 36；界面语言仅简体中文
- APK 约 8 MB。模型和推理运行库不打包，首次使用时在线下载或本地导入
- Pokka Mini 运行库只有 arm64-v8a；x86_64 设备自动退回标准引擎

## 截图

| | |
| --- | --- |
| ![音色页](docs/ui-reference/v2/01-home-light.png) | ![试音页](docs/ui-reference/v2/09-lab.png) |
| ![创建音色](docs/ui-reference/v2/06-create-top.png) | ![深色音色页](docs/ui-reference/v2/18-dark-home.png) |

完整一套在 `docs/ui-reference/v2/`；`docs/ui-reference/opentts-*.png` 是 v2 之前的旧界面。

## 功能

| 功能 | 说明 |
| --- | --- |
| 创建音色 | 选音频或视频文件（视频只提取音轨，最多前 5 分钟）、录音（24 kHz）；波形裁剪、自动推荐片段、试听片段；保存时生成 24 kHz 单声道 `ref.wav` |
| 参考音频处理 | RNNoise 神经网络降噪（Off / Light / Standard / Strong，不可用时回退频谱减法）、去静音、抗混叠重采样、归一化 |
| 音色管理 | 列表、分组、搜索、设为默认；长按分组芯片删除分组（组内音色移到「未分组」，内置组不可删）；长按进入多选后批量分组 / 调精度 / 删除 |
| 音色参数 | 名称、参考文本、语言、精度（num_steps）、语速、增益。音色一律按**名称**调用 |
| 发音规则 | `正则 = 替换`，逐条开关、增删改、文本导入 / 导出；右上角「使用说明」含常见正则示例，点一条即添加 |
| 试音 | 自定义文本或内置样句；合成 / 播放 / 保存（WAV 写到 `下载/OpenTTS/`）；RTF、耗时、时长、实时推理日志、导出日志 |
| 多角色朗读 | `<<角色（音色）>>` 标签、对话锁、固定角色、会话角色、环境音 / BGM 混入 |
| 本地 HTTP API | OpenAI 兼容、`/api/tts`、Legado 导入配置、角色 / 对话锁 / 多角色配置 / 环境音（见「接入」） |
| 系统 TTS 引擎 | 注册为 Android TTS 引擎；可选息屏保活 |
| 模型管理 | 在线下载（多镜像、断点续传、校验）/ 本地导入 / 删除 / 线程数 |
| 音色包 | 导出 / 导入全部音色（含参考音频），导入可合并或替换 |
| 其他 | 主题（系统 / 浅 / 深）、欢迎页与法律声明、帮助、致谢、关于 |

## 快速开始

1. **装引擎**：设置 → 模型管理，装至少一个模型。推荐 Pokka Mini：支持中文、不需要参考文本，也不需要推理运行库。标准引擎和 Pocket TTS 还要先装「推理运行库」（sherpa-onnx，42 MB）。
2. **创建音色**：音色页 →「创建音色」。选一段音频或视频，或直接录音；在波形上裁出 3–6 秒干净人声；用标准引擎时填写与片段一致的参考文本；「保存并启用」。
3. **试音**：试音页选音色、填文本或挑样句 →「合成」→「播放」或「保存」。
4. **接入**：设为系统 TTS 给阅读器用，或打开本地 HTTP API 给 Legado 等客户端调用。

## 界面

设计语言「Signal」：暖纸色 / 墨色底，单一橙色强调色（动作、选中、默认音色），发丝线面板代替阴影卡片，圆角 10（控件）/ 16（面板）/ 24（底部弹层）。技术值（RTF、端口、URL、正则、日志）用等宽数字。签名元素是**波形**：每个音色的参考音频画成缩略波形，试听时随播放起伏（系统关闭动画时保持静止）。主题决定系统栏图标明暗，不跟随系统外观。

三个顶层 Tab，宽度 ≥ 600dp 时底部栏换成左侧 NavigationRail：

- **音色**：分组芯片（长按删除分组，组内音色移到「未分组」）+ 搜索 + 扩展 FAB「创建音色」；长按一行或菜单「批量管理」进入多选，底部出现 分组 / 精度 / 删除 操作条，返回键先退出多选。
- **试音**：RTF 大数字、音色与样句选择、自定义文本、合成 / 播放 / 保存、实时推理日志。
- **设置**：系统接入与朗读、引擎加速、本地 HTTP API、数据与外观、帮助与关于；二级页含模型管理、发音规则、音色包导入导出。

创建页的保存栏固定在底部，草稿（含已选音频、裁剪范围）旋转后保留；录音是底部弹层，带等宽计时器。

## 引擎与速度

| 引擎 | 模型 | 中文 | 参考文本 | 速度（模拟器 RTF） | 加速 |
| --- | --- | --- | --- | --- | --- |
| **Pokka Mini**（默认，主页芯片「Pokka」） | bgub/pokka 1.1 Q8，162 MB | 支持，共 15 种语言 | 不需要 | 0.12–0.4 | CPU NEON；GPU 可选 |
| 标准模式（ZipVoice distill） | 186 MB | 支持中英 | **必须** | 0.5–0.8（num_steps=2 时 0.47） | CPU |
| Pocket TTS（可选） | 98 MB | 不支持，自动回退标准引擎 | 不需要 | 0.36（欧洲语系） | CPU |

RTF = 每秒语音需要的生成秒数，小于 1 表示比播放快。

引擎选择：设置里显式指定优先；未指定时装了 Pokka Mini 就用 Pokka，否则用标准引擎。Pocket TTS 遇到中日韩文本且标准引擎可用时自动改走标准引擎。

**GPU**：Pokka 运行库支持 wgpu（Android 上走 Vulkan），`POKKA_FEATURES=gpu scripts/build-pokka.sh` 可编出 GPU 版（库 11.5 MB，模拟器上已验证能加载 wgpu 后端）。对这个 91M 参数的小模型，GPU 比 NEON CPU 慢（上游数据：纯 Rust CPU 39.7× 实时，WebGPU 17.6×），库还大 4.6 MB，所以默认不开。ZipVoice 侧（sherpa-onnx / ONNX Runtime）只有 CPU 路径。

## 接入

### 系统 TTS 引擎

设置 →「系统 TTS 设置」→ 选 OpenTTS 并设为默认。其他应用看到的音色名就是音色名称，`speechRate` 100 = 1.0×；打开「锁定应用内语速」后忽略阅读器的语速滑块。Android 系统设置页里，默认引擎状态读的是 `Settings.Secure.TTS_DEFAULT_SYNTH`。

### 本地 HTTP API

设置 →「本地 HTTP API」打开。默认端口 `9880`；可设访问令牌，之后每个请求都要带 `Authorization: Bearer <token>`。明文 HTTP，只在可信局域网使用；地址（本机 / 局域网）显示在设置页和常驻通知里。请求 `GET /` 返回端点清单。

| 端点 | 方法 | 说明 |
| --- | --- | --- |
| `/v1/audio/speech` | POST | OpenAI 兼容。JSON：`input`（必填，≤ 8000 字）、`voice`（音色名，空 = 默认音色）、`speed`（0.5–2.0）、`response_format`（`wav` / `pcm` / `mp3`）、`role`、`engine`（`standard` / `pocket` / `pokka`，空 = 按应用设置） |
| `/v1/models` | GET | OpenAI 兼容模型列表（固定一项） |
| `/api/tts` | GET / POST | 阅读器接口，始终返回 `audio/wav`。参数：`text`、`voice`、`speed`（10 = 1.0×，Legado 约定）、`book`、`role`、`engine`（同上），以及标准引擎调参 `steps` / `guidance` / `tshift` / `featscale` / `rms`。支持 `<<角色（音色）>>` 标签与对话锁 |
| `/api/voices` · `/api/pools` | GET | 音色列表 · 引擎与运行库状态 |
| `/api/legado/default` · `/api/legado/all` · `/api/legado?voice=` | GET | Legado 朗读引擎导入配置：默认音色一个 / 每个音色一个 / 指定音色 |
| `/api/roles` `/set` `/clear` | GET / POST | 会话角色（进程存活期内有效）：`role` → `voice` |
| `/api/roles/fixed` · `/fixed/save` | GET / POST | 固定角色（持久化，优先于标签里的音色） |
| `/api/dialogue/lock` · `/clear` | GET / POST | 对话锁状态：书名 → 角色 |
| `/api/legado/multirole/config` `/config/save` `/meta` `/raw` `/save` | GET / POST | 多角色配置（启用开关、标签正则、捕获组、旁白音色、原始规则） |
| `/api/ambience/config` `/save` · `/library` · `/session/status` · `/session/stop` | GET / POST | 环境音配置、素材库、会话状态 |

```bash
# OpenAI 兼容：返回 WAV
curl -X POST http://127.0.0.1:9880/v1/audio/speech \
  -H 'Content-Type: application/json' \
  -d '{"input":"你好，这是 OpenTTS。","voice":"音色名","speed":1.0,"response_format":"wav"}' \
  --output out.wav

# 阅读器接口：speed 10 = 1.0×
curl -G 'http://127.0.0.1:9880/api/tts' \
  --data-urlencode 'text=你好，这是 OpenTTS。' \
  --data-urlencode 'voice=音色名' --data-urlencode 'speed=10' \
  --output out.wav
```

错误统一返回 `{"error":{"type":"invalid_request_error","message":"…"}}`（4xx）或 `server_error`（5xx）。`pcm` 是 24 kHz 16 位单声道裸数据；`mp3` 目前按 WAV 返回——端侧引擎只产 WAV。

**Legado**：在朗读引擎设置里「导入在线朗读引擎」，填 `http://<手机 IP>:9880/api/legado/all`（每个音色一个引擎）或 `/api/legado/default`（只用默认音色）。导入地址固定指向手机本机 `127.0.0.1`。

**多角色**：朗读文本里写 `<<角色名（音色名）>>`，标签前的部分用默认音色当旁白，之后用指定音色。某段打开了 `“` 没有闭合，该书后续段落继续锁定该角色，直到出现 `”`。固定角色和环境音规则可通过上面的接口配置。

## 参考音频处理

导入的文件在保存音色时按固定顺序处理，写成引擎吃的 24 kHz 单声道 `ref.wav`：

```
解码（WAV 直读；其他格式走 MediaCodec，取第一条音轨）
→ 按波形裁剪范围截取 → 降噪（可选）→ 去首尾静音（可选）→ 重采样到 24 kHz → 归一化
```

建议 3–6 秒、最长 10 秒的干净连贯短语。视频容器只保留前 5 分钟音轨（`AudioDecoder.VIDEO_MAX_SECONDS`），超出时界面会提示。

## 数据与文件

| 路径（应用私有 `files/`，除非注明） | 内容 |
| --- | --- |
| `voices.json` `groups.json` `rules.json` `fixed_roles.json` `multirole_config.json` `ambience_config.json` | 音色 / 分组 / 发音规则 / 固定角色 / 多角色 / 环境音配置 |
| `voices/<id>/original.wav` | 导入或录制的原始音频；视频导入只留音轨 |
| `voices/<id>/ref.wav` | 处理后的参考音频，引擎实际读取的文件 |
| `models/zipvoice/` `models/pokka-mini/` `models/pocket/` | 三个引擎的模型 |
| `runtime/libsherpa-onnx-jni.so` | sherpa-onnx JNI 运行库（下载或导入） |
| `ambience/{bgm,sfx,ambient}/` | 环境音 / BGM 素材 |
| SharedPreferences `settings` | 端口、令牌、引擎、语速、主题等 |
| `下载/OpenTTS/`（公共目录） | 试音页「保存」生成的 `<音色名>-<时间>.wav` |

音色包是一个 zip：`bundle.json`（音色 + 分组）加 `audio/<id>/<文件>`。发音规则的文本格式是每行 `正则=替换`，`#` 开头为注释，`# disabled:` 前缀表示停用。

## 构建

| 依赖 | 版本 / 说明 |
| --- | --- |
| JDK | 21 |
| Android SDK | compileSdk 36；NDK 28.2.13676358；CMake 3.22.1（RNNoise 从源码编译） |
| Rust 工具链 | 仅 `build-pokka.sh` 需要：rustup、`aarch64-linux-android` target、cargo-ndk |

```bash
scripts/get-aar.sh        # 首次：下载编译用的 sherpa-onnx AAR（42 MB，校验 SHA-256）→ app/libs/
scripts/build-pokka.sh    # 首次：交叉编译 Pokka Mini 运行库 → app/src/main/jniLibs/arm64-v8a/libpokka_jni.so
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
export JAVA_HOME=~/.sdkman/candidates/java/jdk-21.0.13+9/Contents/Home
./gradlew :app:assembleRelease
```

产物 `app/build/outputs/apk/release/app-release.apk`，约 8 MB：R8 混淆 + 资源裁剪，带正式签名（release key 的配置见下面「发布」一节；没配 key 时退回 debug key，那种包只供开发自测）。只改 Kotlin 时用 `./gradlew :app:compileReleaseKotlin` 更快地查编译。

### 发布：GitHub Actions 编译并发 Release

推送 `vX.Y.Z` 标签会触发 [Release 工作流](https://github.com/wuyx0914/OpenTTS/actions/workflows/release.yml)：在 GitHub 上编译 release 包并发成 GitHub Release，附件为 `OpenTTS-X.Y.Z.apk`，说明取自 CHANGELOG 里该版本的小节，后面附自动生成的提交列表。

1. 升 `app/build.gradle.kts` 的 `versionCode` / `versionName`，把 CHANGELOG 的 `[Unreleased]` 转成该版本小节，提交。
2. `git tag vX.Y.Z && git push origin vX.Y.Z`。标签必须等于 `versionName`，否则工作流直接失败。
3. 只编译不发布：Actions → Release → Run workflow（或 `gh workflow run release.yml`），APK 在该次运行的 Artifacts 里。

签名用专用的 release key（`~/.android/opentts-release.jks`，别名 `opentts`），和 debug key 不是同一把：从 0.7.0 起不能覆盖安装 0.6.0 及更早的包，升级前先在应用里导出音色包和发音规则，卸载旧版再装。key 只存在仓库 secrets 和本机两处，**keystore 文件和口令务必另行备份，丢了就再也发不出能覆盖升级的版本**。

```bash
# 首次生成 release key（已经生成过就不要再执行）
keytool -genkeypair -keystore ~/.android/opentts-release.jks -storetype PKCS12 -alias opentts \
  -keyalg RSA -keysize 4096 -sigalg SHA256withRSA -validity 10950 -dname "CN=OpenTTS, O=OpenTTS, C=CN"
# 本地构建：把四个值写进 gitignored 的 local.properties
#   opentts.storeFile=/Users/<you>/.android/opentts-release.jks
#   opentts.storePassword=…   opentts.keyAlias=opentts   opentts.keyPassword=…
# CI 构建：同样四个值写进仓库 secrets
gh secret set KEYSTORE_BASE64 < <(base64 < ~/.android/opentts-release.jks | tr -d '\n')
gh secret set KEYSTORE_PASSWORD -b '<口令>'
gh secret set KEY_ALIAS -b opentts
gh secret set KEY_PASSWORD -b '<口令>'
```

### 模型包：GitHub Actions 自动发布

[Model pack 工作流](https://github.com/wuyx0914/OpenTTS/actions/workflows/models.yml)把「模型管理」里 4 个可下载项（推理运行库 + 3 个语音模型）抓到一起，发成一个 GitHub Release：附件带 SHA-256，说明里写明每个文件导入到哪张卡片，供在线下载慢的用户手动导入。

- 触发：Actions → Model pack → Run workflow，标签是 `model-<当天日期>`（如 `model-2027-01-01`）；或者推送一个 `model-*` 标签。同一天重复运行会更新同一个 Release。
- 做法：`scripts/model-release.py` 直接读 `ModelManager.kt` / `RuntimeLoader.kt` 里的下载地址、大小和 SHA-256，按应用在线下载的同一套来源抓取并校验；Pokka Mini 上游是 Hugging Face 目录，逐个文件核对哈希后打成 zip。任何一项对不上就失败，不会发出坏包。
- 标签约定：模型用 `model-*`，应用用 `vX.Y.Z`，互不触发；模型包不会被标成 Latest。
- 本地也能跑：`python3 scripts/model-release.py --out dist --notes dist-notes.md`（默认先走国内镜像，加 `--prefer-direct` 先走上游）。

### 体积策略：大文件一律不进 APK

| 组件 | 大小 | 处理 |
| --- | --- | --- |
| Pokka Mini 运行库 `libpokka_jni.so` | 源文件 6.9 MB，打包时剥离调试符号后 5.8 MB | 打包进 APK（没有公开托管地址，无法按需下载）；仅 arm64 |
| RNNoise `librnnoise_jni.so` | 约 130 KB / ABI | 由 CMake 从 `app/src/main/cpp/` 源码编进 APK |
| sherpa-onnx JNI `libsherpa-onnx-jni.so` | 约 25 MB | 不打包。`RuntimeLoader` 首次使用时下载官方 AAR（42 MB，校验 SHA-256）→ 解压当前 ABI 的 `.so` → `System.load` |
| ZipVoice / Pocket / Pokka Mini 模型 | 186 / 98 / 162 MB | 不打包。`ModelManager` 依次尝试镜像下载（断点续传，校验 SHA-256 或逐文件大小），或本地导入 `.zip` / `.tar.bz2` |

`app/libs/sherpa-onnx.aar` 只在编译期提供 Kotlin API（约 260 KB）：`packaging.jniLibs.excludes` 把它的 native 库排除掉，它本身被 `.gitignore`，由 `scripts/get-aar.sh` 获取。校验值与下载地址都写在 `ModelSpec`（`ModelManager.kt`）和 `RuntimeLoader` 里，升级模型时三者一起改。

## 离线安装

把下列文件拷到手机，在「设置 → 模型管理」里点对应的「本地导入」，全程不用联网：

| 文件 | 大小 | 导入到 |
| --- | --- | --- |
| `sherpa-onnx-static-link-onnxruntime-2.0.4.aar` | 42 MB | 「推理运行库」卡片的「本地导入运行库（.aar）」 |
| `pokka-mini-q8.zip` | 162 MB | 「Pokka Mini（推荐）」卡片的「本地导入模型」 |
| `zv-int8.zip` | 186 MB | 「标准模式」卡片的「本地导入模型」 |
| `sherpa-onnx-pocket-tts-int8-2026-01-26.tar.bz2` | 98 MB | 「Pocket TTS」卡片的「本地导入模型」（可选引擎，仅欧洲语系） |

## 项目结构

```
app/src/main/java/dev/wuyx/opentts/
  App.kt              Application：持有 Store / Settings / Synthesizer（App.get(context) 取用），启动后预热引擎
  MainActivity.kt     唯一的 Activity：Compose + MainViewModel
  data/               Models（@Serializable 数据模型）、Store（JSON 文件 + StateFlow）、Settings（SharedPreferences）、Backup（音色包 / 规则文本）
  engine/             Synthesizer（选引擎、分句、角色、多角色）、ZipVoiceEngine / PocketEngine / PokkaEngine、
                      ReferenceProcessor / AudioDecoder / Dsp / RnNoise（参考音频处理）、ModelManager / RuntimeLoader / Downloader、
                      AmbienceMixer、PronunciationRules、Wav、TtsEngine（Pcm / Audio / TtsException / Logs）
  server/             TtsHttpServer（NanoHTTPD 路由）、HttpServerService（前台服务）、Network
  systemtts/          OpenTtsService（系统 TTS 引擎）、KeepAlive（息屏保活）
  ui/                 AppRoot（导航栈）、MainViewModel、Audition、screens/（各页面与 Components）、theme/、icons/
app/src/main/cpp/     RNNoise 源码 + JNI（CMake）
app/src/main/jniLibs/ libpokka_jni.so（arm64，由 scripts/build-pokka.sh 生成）
third_party/pokka/    上游 pokka-core（纯 Rust 运行时）+ pokka-jni（JNI 桥）
scripts/              get-aar.sh、build-pokka.sh
docs/ui-reference/    界面截图（v2/ 为当前界面）
```

## 验证状态

已验证（Android 14 模拟器，2026-12-31）：

- 端侧合成 `/api/tts?voice=local`：ZipVoice 真实推理，3 秒音频约 3.8 秒（含首次加载 2.2 秒，2 线程）
- UI 全流程：欢迎页 → 主页 → 设置 → 模型管理 → 创建音色（选文件 → 自动推荐片段 → 保存并启用）→ 主页出现新音色并试听 → 试音页出 RTF
- HTTP API 全部路由（本机 mock 上游）：OpenAI 兼容 wav / mp3 / pcm、`/api/tts`、Legado、roles / fixed roles、multirole、ambience、400 / 404 错误体
- 发音规则、Legado `speed=12 → 1.2×`、Bearer 透传、多角色两段拼接、对话锁、上游 mp3 端侧解码
- 系统 TTS 冷启动探针：Pokka 与标准引擎均 onStart → 分句流式推送 → onDone
- 仅简体中文字符串资源（含引擎层错误文案）；无 AndroidRuntime 崩溃

未验证：Legado 实际朗读、真机录音（模拟器无麦克风输入）、Pocket TTS 真机速度、Android 9 及以下的「保存」分支，以及视频提取音轨、试音保存、合成 / 播放拆分（只过了编译，见 [CHANGELOG](CHANGELOG.md)）。

## 已知限制

- 视频只提取前 5 分钟音轨，没有起始偏移；更长的视频请先剪短
- Pokka Mini 仅 arm64；x86_64 模拟器或设备上没有 Pokka，只能用标准引擎 / Pocket TTS
- 参考音频建议 3–6 秒，最长 10 秒；超出只提示，不阻止保存
- 试音页「播放」没有停止键，再点一次是从头重播
- GPU 版 Pokka 运行库默认不编，理由见「引擎与速度」

## 致谢与第三方许可

| 组件 | 许可 | 用途 |
| --- | --- | --- |
| [Pokka](https://github.com/bgub/pokka) / Pokka Mini | Apache-2.0（内含 Kyutai Mimi，CC-BY-4.0） | 默认引擎，免参考文本克隆 |
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) | Apache-2.0 | 端侧推理运行时 |
| ZipVoice distill（k2-fsa） | Apache-2.0 | 标准引擎，flow-matching 克隆 |
| Vocos 声码器 | MIT | 24 kHz 声码器 |
| Kyutai Pocket TTS + Mimi | CC-BY-4.0 | 可选引擎 |
| [RNNoise](https://github.com/xiph/rnnoise)（Xiph.Org / Mozilla） | BSD-3 | 参考音频降噪 |
| NanoHTTPD | BSD-3 | 本地 HTTP 服务 |
| Jetpack Compose、Material 3、Kotlin Coroutines、kotlinx.serialization、OkHttp、Commons Compress | Apache-2.0 | 界面与运行时 |

声音克隆须经授权，生成内容的责任由使用者承担；详见应用内「法律声明」。
