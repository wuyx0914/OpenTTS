# AGENTS.md

Guidance for coding agents working in this repository.

## Project Shape

- OpenTTS is an offline Android voice-cloning TTS app: Kotlin + Jetpack Compose (Material 3), one module (`:app`), no DI framework, no database.
- Work from the repository root with the checked-in Gradle wrapper. Package root: `app/src/main/java/dev/wuyx/opentts/`.
- `App.kt` is the service locator: `App.get(context)` exposes `store` (JSON files mirrored as `StateFlow`s), `settings` (SharedPreferences) and `synth` (`Synthesizer`, which owns every engine). `MainViewModel` is the single ViewModel; screens receive it and never build engines themselves.
- Navigation is a hand-rolled back stack in `ui/AppRoot.kt` (`Screen` sealed class, encoded to strings so it survives process death). A new screen needs a `Screen` subtype plus an `encode` / `decodeScreen` entry.
- UI language is Simplified Chinese only: `app/src/main/res/values/strings.xml` is the sole string table, and engine / HTTP error messages are inline Chinese strings. Code comments are English.
- minSdk 24, targetSdk 36. Pokka's native runtime is arm64-only; x86_64 builds fall back to the sherpa engines, so keep every Pokka call behind `PokkaNative.available` / `isAvailable`.

## Build And Verification

- Use JDK 21. One-time setup: `scripts/get-aar.sh` (compile-only sherpa-onnx AAR into `app/libs/`, gitignored) and, only when `app/src/main/jniLibs/arm64-v8a/libpokka_jni.so` is missing, `scripts/build-pokka.sh` (rustup + cargo-ndk + NDK).
- Handoff check: `./gradlew :app:assembleRelease` (R8 + resource shrinking; RNNoise is built through CMake, so the NDK and CMake 3.22.1 are required). For a Kotlin-only loop use `./gradlew :app:compileReleaseKotlin`.
- There is no unit test suite (`app/src/test` does not exist); CI is two workflows: `.github/workflows/release.yml` (APK: manual runs build, `vX.Y.Z` tags publish a GitHub Release) and `.github/workflows/models.yml` (offline model pack on `model-<date>`). Do not add test scaffolding for a narrow change. Verification is manual on an emulator / device; the README section "验证状态" records what has and has not been exercised. Update it when you verify something, and do not call a change verified when it only compiled.
- Never edit `app/libs/*.aar`, `app/src/main/jniLibs/*.so`, `third_party/pokka/pokka-jni/target/`, `.gradle/`, `build/`, `.cxx/`.

## Audio Rules

- Everything internal is mono PCM16 `Pcm(samples, sampleRate)`. Every engine renders 24 kHz and `Wav.concat` does not resample, so never feed it mixed rates.
- The reference pipeline (`ReferenceProcessor.process`) has a fixed order: decode → trim range → noise reduction → silence trim → resample to 24 kHz → normalize → `ref.wav`. `original.wav` is never modified; `ref.wav` is rebuilt from it on every save.
- Decode through `AudioDecoder.decodeFile(path)`: it streams from disk, picks the first `audio/` track and downmixes per chunk. Do not `readBytes()` a media file to decode it — a video will exhaust the heap. `decodeCompressed(bytes)` is only for input that is already in memory (ambience mixer).
- Video containers stop at `AudioDecoder.VIDEO_MAX_SECONDS`; memory for the waveform scales with it, so change it deliberately. `Wav.isWav` sniffs the header so a non-WAV file is not read whole just to be rejected.

## Engine And Runtime Rules

- Engine choice: explicit `settings.engineMode` wins; `""` means Pokka when installed, else Standard. Pocket + CJK text reroutes to Standard when available. Keep these decisions in `Synthesizer`, not in callers.
- `RuntimeLoader.ensure()` must run before any sherpa-onnx class is initialised; `ZipVoiceEngine` / `PocketEngine` do it inside `ensureLoaded()`. The JNI library is loaded from app storage, never from the APK.
- Models and the runtime are never bundled. Sources, sizes and SHA-256 values live in `ModelSpec` (`ModelManager.kt`) and `RuntimeLoader`. When bumping a model, change file name, size, hash and `slots` together (and `scripts/get-aar.sh` if the AAR changes).
- `proguard-rules.pro` keeps sherpa-onnx's JNI callbacks and kotlinx.serialization companions. Persisted types must live under `dev.wuyx.opentts.data` or they lose their serializer under R8.
- `TtsException(message, status)` maps straight onto the HTTP status. Throw it for user-facing failures so the UI and the API report the same text.

## HTTP API And System TTS Rules

- Routes exist only in `server/TtsHttpServer.kt`, and `GET /` serves the `ENDPOINTS` list: a new route needs both a `when` branch and an `ENDPOINTS` entry. Responses are `audio/wav` unless the caller asks for `pcm`; `mp3` currently returns WAV.
- Compatibility fields are load-bearing: `/api/voices` keeps `alias`, `tags`, `description` (empty) and `sourceType`; Legado's `speed` is 10 = 1.0×; `engine` accepts `standard` / `zipvoice`, `pocket` and `pokka`. Voices are addressed by name (`VoiceProfile.key == name`).
- NanoHTTPD reads bodies as US-ASCII when the Content-Type has no charset: keep request parsing going through `body()`, which forces UTF-8, or CJK text is mangled.
- `systemtts/OpenTtsService.kt`: `onGetVoices()` must pass a real (empty) `features` set — null crashes the system TTS settings page; `callback.start()`'s third argument is a channel count (1), not a channel mask; the stream must open within ~2 s of the request, which is why `synthesizeStream` calls `sampleRate()` up front.
- The "default engine" indicator reads `Settings.Secure.TTS_DEFAULT_SYNTH` and is observed from `MainActivity.onStart` / `onStop`.

## Storage And Threading Rules

- Persisted state is JSON under `filesDir` through `Store` (`voices.json`, `groups.json`, …), mirrored as `StateFlow`s; preferences go through `Settings`. No Room, no DataStore. Add fields with defaults so older files still decode (`ignoreUnknownKeys` is set).
- MediaCodec, file I/O, synthesis and downloads run off the main thread (`Dispatchers.IO` / `Default`, `withContext` in the ViewModel). `AudioRecord` is read in a loop on `Dispatchers.IO`.
- Public downloads go through `MediaStore.Downloads` with `RELATIVE_PATH` on API 29+, and the File API plus `WRITE_EXTERNAL_STORAGE` (`maxSdkVersion="28"`) below. `MainViewModel.needsSavePermission()` is the gate the UI calls first.

## UI Rules (Signal design system)

- Tokens live in `ui/theme/Theme.kt` (warm paper / ink palettes, one orange accent, `AppShapes` 10 / 16 / 24) and `ui/screens/Components.kt` (`ControlShape`, `PanelShape`, `SheetShape`, `Panel`, `PanelRow`, `ToggleRow`, `SliderRow`, `SegmentedRow`, `PrimaryButton`, `TonalButton`, `OutlinedAppButton`, `TextAction`, `Notice`, `PickerDialog`, `FormSheet`, `ContentWidth`). Reuse these before adding widgets; wrap scrollable content in `ContentWidth` so wide windows stay capped.
- Technical values (RTF, ports, URLs, regex, logs, durations) use `MonoLarge` / `MonoMedium` / `MonoSmall`. The waveform is the signature element: each voice draws its reference audio as a thumbnail.
- Decorative motion must respect `rememberReducedMotion()`. The app theme, not the system appearance, decides system-bar icon contrast.
- User-visible text goes in `strings.xml` (Simplified Chinese). Icons missing from material-icons-core go into `ui/icons/AppIcons.kt` as path data.
- Transient messages go through `MainViewModel.showMessage()`: one slot, shown as a snackbar, and a second call replaces the first, so order matters when two fire together.

## Where To Look

| Task | Location | Notes |
| --- | --- | --- |
| Add or change a screen | `ui/screens/`, `ui/AppRoot.kt` | New `Screen` subtype + encode / decode entries |
| Add an HTTP route | `server/TtsHttpServer.kt` | `when` branch + `ENDPOINTS` |
| Change synthesis (pauses, roles, tuning) | `engine/Synthesizer.kt` | `synthesize` vs `synthesizeStream` vs `synthesizeMultiRole` |
| Reference audio processing | `engine/ReferenceProcessor.kt`, `engine/Dsp.kt`, `engine/RnNoise.kt` | Pipeline order is fixed |
| Model / runtime downloads | `engine/ModelManager.kt`, `engine/RuntimeLoader.kt`, `engine/Downloader.kt` | Mirrors are tried in list order |
| Pokka native bridge | `engine/PokkaNative.kt`, `third_party/pokka/pokka-jni/src/lib.rs` | JNI names must match on both sides |
| Data model / persistence | `data/Models.kt`, `data/Store.kt`, `data/Settings.kt` | Defaults keep old files decodable |
| System TTS integration | `systemtts/OpenTtsService.kt`, `res/xml/tts_engine.xml` | Guarded by `BIND_TEXT_TO_SPEECH` |
| Screenshots | `docs/ui-reference/v2/` | Update after visual changes |
| Release build / CI | `.github/workflows/release.yml` | Tag `vX.Y.Z` must equal `versionName`; the release key comes from the `OPENTTS_KEYSTORE_*` env vars (repo secrets) or the gitignored `local.properties` (`opentts.*`), else the debug key, which is not an official build |
| Offline model pack | `.github/workflows/models.yml`, `scripts/model-release.py` | Reads sources / sizes / SHA-256 from `ModelSpec` and `RuntimeLoader`; tag `model-<date>`, never Latest; the notes map each file to its「模型管理」card |

## Change Hygiene

- Start with `git status --short` and preserve unrelated user changes. Do not commit, push, or create branches / worktrees unless asked.
- Keep changes scoped; match the surrounding compact Kotlin style (multi-statement lines are common) and keep comments to a one-line "why".
- User-visible behaviour changes go into `CHANGELOG.md` under `[Unreleased]`, and the README feature / HTTP tables must stay true to the code.
- The version number is the user's call. After a change, propose the next version from its impact and wait for a yes before touching any version: patch (`0.7.1`) for a fix with no new behaviour; minor (`0.8.0`) for a new feature, a new UI entry or changed behaviour; major (`1.0.0`) for anything that breaks compatibility (data format, a removed feature, an upgrade path such as a new signing key). Internal-only work (CI, docs, refactors) gets no bump. State the proposed `versionName`, the `versionCode` (+1) and a one-line reason; when in doubt propose the smaller step.
- A confirmed release: set `versionCode` / `versionName` in `app/build.gradle.kts`, move `[Unreleased]` under that version, sync the version on the README's first lines, commit; pushing the matching `vX.Y.Z` tag then builds and publishes it. The About page reads `versionName` from the installed package, so it follows on its own.
