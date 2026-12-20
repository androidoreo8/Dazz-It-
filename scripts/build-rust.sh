#!/usr/bin/env bash
# Builds the Rust engine for Android and copies the .so into app/src/main/jniLibs.
# Run from anywhere. Needs: rustup target, cargo-ndk, ANDROID_NDK_HOME.
#
# By default writes to:
#   - app/src/main/jniLibs                (unified Android app)
#
# Override with:
#   DAZZIT_OUT=ui|android-shell|both   (default: ui)
#   DAZZIT_ABI=armeabi-v7a             (default: arm64-v8a)
#   DAZZIT_DEBUG=1                     (build debug instead of release)
set -euo pipefail
cd "$(dirname "$0")/.."

: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME (see docs/SETUP.md)}"

PROFILE_FLAG="--release"
[ "${DAZZIT_DEBUG:-}" = "1" ] && PROFILE_FLAG=""

OUT_MODE="${DAZZIT_OUT:-ui}"

ABI="${DAZZIT_ABI:-arm64-v8a}"
case "$ABI" in
  arm64-v8a|armeabi-v7a) ;;
  *) echo "Unsupported Android ABI: $ABI" >&2; exit 2 ;;
esac

# Pin the same libopus for every Android build. Do not use a host pkg-config library.
export OPUS_STATIC=1 OPUS_NO_PKG=1
export OPUS_LIB_DIR="$PWD/target/opus-1.6.1-$ABI"
if [ ! -f "$OPUS_LIB_DIR/lib/libopus.a" ]; then
  mkdir -p "$OPUS_LIB_DIR"
  archive="$OPUS_LIB_DIR/opus-1.6.1.tar.gz"
  curl --fail --location --retry 3 https://downloads.xiph.org/releases/opus/opus-1.6.1.tar.gz -o "$archive"
  echo "6ffcb593207be92584df15b32466ed64bbec99109f007c82205f0194572411a1  $archive" | sha256sum -c -
  tar -xzf "$archive" -C "$OPUS_LIB_DIR"
  cmake -S "$OPUS_LIB_DIR/opus-1.6.1" -B "$OPUS_LIB_DIR/build" \
    -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$ABI" -DANDROID_PLATFORM=android-26 -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_INSTALL_PREFIX="$OPUS_LIB_DIR" -DCMAKE_INSTALL_LIBDIR=lib \
    -DBUILD_SHARED_LIBS=OFF -DOPUS_BUILD_TESTING=OFF -DOPUS_BUILD_PROGRAMS=OFF
  cmake --build "$OPUS_LIB_DIR/build" --target install --parallel 3
fi

build_to() {
  local dest="$1"
  echo "→ Building $ABI into $dest"
  mkdir -p "$dest"
  cargo ndk -t "$ABI" --platform 26 \
    -o "$dest" \
    build -p dazzit-core $PROFILE_FLAG
  echo "  Built: $dest/$ABI/libdazzit_core.so"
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
