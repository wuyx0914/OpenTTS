#!/usr/bin/env bash
# Fetches the sherpa-onnx AAR needed to COMPILE OpenTTS (the app downloads it again at runtime on
# the device, so the APK itself stays small). Mirrors first; GitHub direct last.
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=app/libs/sherpa-onnx.aar
mkdir -p app/libs
[ -s "$OUT" ] && { echo "already present: $OUT"; exit 0; }
F=sherpa-onnx-static-link-onnxruntime-2.0.4.aar
for M in "https://gh-proxy.org/https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/$F" \
         "https://gh-proxy.com/https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/$F" \
         "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/$F"; do
  echo "trying $M"
  if curl -sSL -C - --max-time 900 -o "$OUT" "$M"; then
    echo "0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087  $OUT" | shasum -a 256 -c - && { echo "ok: $OUT"; exit 0; }
    rm -f "$OUT"
  fi
done
echo "all mirrors failed" >&2; exit 1
