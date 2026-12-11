#!/usr/bin/env bash
# Builds the Rust engine for Android and copies the .so into the app.
# Run from anywhere. Needs: rustup target, cargo-ndk, ANDROID_NDK_HOME.
set -euo pipefail
cd "$(dirname "$0")/.."

: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME (see docs/SETUP.md)}"

PROFILE_FLAG="--release"
[ "${1:-}" = "debug" ] && PROFILE_FLAG=""

cargo ndk -t arm64-v8a \
  -o android-shell/app/src/main/jniLibs \
  build -p dazzit-core $PROFILE_FLAG

echo "Built: android-shell/app/src/main/jniLibs/arm64-v8a/libdazzit_core.so"
