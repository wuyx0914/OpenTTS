#!/usr/bin/env bash
# Cross-compiles the Pokka Mini JNI runtime (third_party/pokka/pokka-jni) for Android arm64 with
# cargo-ndk and drops libpokka_jni.so into app/src/main/jniLibs. Needs rustup + `rustup target add
# aarch64-linux-android` + `cargo install cargo-ndk` + the NDK.
set -euo pipefail
cd "$(dirname "$0")/../third_party/pokka/pokka-jni"
export PATH="$HOME/.cargo/bin:$PATH"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-/opt/homebrew/share/android-commandlinetools/ndk/28.2.13676358}"
# GPU (wgpu/Vulkan) is available with POKKA_FEATURES=gpu, but for this 91M model NEON CPU is faster
# (upstream: 39.7x RT CPU vs 17.6x WebGPU) and the lib is 4.6 MB bigger, so CPU is the default.
FEATURES="${POKKA_FEATURES:-}"
cargo ndk -t arm64-v8a -o ../../../app/src/main/jniLibs build --release ${FEATURES:+--features "$FEATURES"}
ls -la ../../../app/src/main/jniLibs/arm64-v8a/libpokka_jni.so
