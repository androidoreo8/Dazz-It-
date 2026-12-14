#!/usr/bin/env bash
# Builds the Rust engine for Android and copies the .so into the app(s).
# Run from anywhere. Needs: rustup target, cargo-ndk, ANDROID_NDK_HOME.
#
# By default writes to both:
#   - android-shell/app/src/main/jniLibs   (current integrated shell)
#   - app/src/main/jniLibs                (UI app – ready for when you wire UniFFI)
#
# Override with:
#   DAZZIT_OUT=android-shell|ui|both   (default: both)
#   DAZZIT_DEBUG=1                     (build debug instead of release)
set -euo pipefail
cd "$(dirname "$0")/.."

: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME (see docs/SETUP.md)}"

PROFILE_FLAG="--release"
[ "${DAZZIT_DEBUG:-}" = "1" ] && PROFILE_FLAG=""

OUT_MODE="${DAZZIT_OUT:-both}"

build_to() {
  local dest="$1"
  echo "→ Building arm64-v8a into $dest"
  mkdir -p "$dest"
  cargo ndk -t arm64-v8a \
    -o "$dest" \
    build -p dazzit-core $PROFILE_FLAG
  echo "  Built: $dest/arm64-v8a/libdazzit_core.so"
}

case "$OUT_MODE" in
  android-shell|shell)
    build_to "android-shell/app/src/main/jniLibs"
    ;;
  ui|app)
    build_to "app/src/main/jniLibs"
    ;;
  both|*)
    build_to "android-shell/app/src/main/jniLibs"
    build_to "app/src/main/jniLibs"
    ;;
esac
