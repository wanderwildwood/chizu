#!/bin/bash
# The speech library Atlas's voice runs on: sherpa-onnx's Android build (Apache-2.0) with ONNX
# Runtime (MIT). The two .so files per processor are not kept in the repository; this fetches the
# release package, checks it against the sum below and puts them in app/src/main/jniLibs.
# Run it once before the first build, and again when VERSION changes.
set -euo pipefail
VERSION=1.13.8
SUM=2ff63469a71cb6009aa2e3ed5f4a670f8abdcbe4bb9ffd23776afc792a6b4f44
cd "$(dirname "$0")"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
if [ -n "${1:-}" ]; then cp "$1" "$work/pack.tar.bz2"; else
  curl -fsSL -o "$work/pack.tar.bz2" "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$VERSION/sherpa-onnx-v$VERSION-android.tar.bz2"
fi
echo "$SUM  $work/pack.tar.bz2" | sha256sum -c - >/dev/null || { echo "the package's sum is wrong" >&2; exit 1; }
tar xjf "$work/pack.tar.bz2" -C "$work"
for abi in arm64-v8a armeabi-v7a x86_64; do
  mkdir -p "app/src/main/jniLibs/$abi"
  cp "$work/jniLibs/$abi/libsherpa-onnx-jni.so" "$work/jniLibs/$abi/libonnxruntime.so" "app/src/main/jniLibs/$abi/"
done
echo "$VERSION" > app/src/main/jniLibs/voice-libs.version
echo "voice libraries $VERSION in app/src/main/jniLibs"
