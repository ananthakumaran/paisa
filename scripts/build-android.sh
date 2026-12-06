#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ndk_root="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [[ -z "$ndk_root" && -n "${ANDROID_HOME:-}" ]]; then
  ndk_root="$(find "$ANDROID_HOME/ndk" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | sort -V | tail -n 1 || true)"
fi
if [[ -z "$ndk_root" || ! -d "$ndk_root" ]]; then
  echo "Set ANDROID_NDK_HOME to an installed Android NDK." >&2
  exit 1
fi

host_tag="linux-x86_64"
clang="$ndk_root/toolchains/llvm/prebuilt/$host_tag/bin/aarch64-linux-android24-clang"
if [[ ! -x "$clang" ]]; then
  echo "Android NDK compiler not found: $clang" >&2
  exit 1
fi

cd "$repo_root"
version="${PAISA_VERSION:-$(git describe --tags --exact-match 2>/dev/null || node -p "require('./package.json').version")}"
version="${version#v}"
export PAISA_VERSION="$version"
npm run build
rm -rf android/app/build/generated/jniLibs android/app/build/generated/assets/ledger-licenses
mkdir -p android/app/build/generated/jniLibs/arm64-v8a
GOOS=android GOARCH=arm64 CGO_ENABLED=1 CC="$clang" \
  go build -trimpath -ldflags="-s -w -X github.com/ananthakumaran/paisa/internal/version.Version=${PAISA_VERSION} -extldflags=-Wl,-z,max-page-size=16384" \
  -o android/app/build/generated/jniLibs/arm64-v8a/libpaisa.so .

python3 scripts/prepare-android-ledger.py

if ! command -v gradle >/dev/null 2>&1; then
  echo "Gradle 8.11.1 must be available on PATH." >&2
  exit 1
fi
gradle --no-daemon --stacktrace -p android assembleDebug

mkdir -p dist
cp android/app/build/outputs/apk/debug/app-debug.apk dist/paisa-host-debug.apk
echo "APK: $repo_root/dist/paisa-host-debug.apk"
