#!/usr/bin/env bash
# Turns rust-core/src/api.rs into Kotlin code the app can call.
# Re-run this every time api.rs changes.
#
# By default generates into:
#   - app/src/generated/kotlin
#
# Override with:
#   DAZZIT_OUT=ui|android-shell|both   (default: ui)
set -euo pipefail
cd "$(dirname "$0")/.."

OUT_MODE="${DAZZIT_OUT:-ui}"

# Read types out of the Android .so that build-rust.sh produced.
ABI="${DAZZIT_ABI:-arm64-v8a}"
case "$ABI" in
  arm64-v8a|armeabi-v7a) ;;
  *) echo "Unsupported Android ABI: $ABI" >&2; exit 2 ;;
esac
LIB="app/src/main/jniLibs/$ABI/libdazzit_core.so"
if [ ! -f "$LIB" ]; then
  echo "Missing $LIB — run scripts/build-rust.sh first" >&2
  exit 1
fi

generate_to() {
  local out="$1"
  echo "→ Generating Kotlin bindings into $out"
  rm -rf "$out"
  mkdir -p "$out"
  cargo run -q -p uniffi-bindgen -- generate \
    --library "$LIB" --language kotlin --out-dir "$out"
}

case "$OUT_MODE" in
  android-shell|shell)
    generate_to "android-shell/app/src/generated/kotlin"
    ;;
  ui|app)
    generate_to "app/src/generated/kotlin"
    ;;
  both|*)
    generate_to "android-shell/app/src/generated/kotlin"
    generate_to "app/src/generated/kotlin"
    ;;
esac
