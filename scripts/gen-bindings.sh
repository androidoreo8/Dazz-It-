#!/usr/bin/env bash
# Turns rust-core/src/api.rs into Kotlin code the app can call.
# Re-run this every time api.rs changes.
#
# By default generates into both:
#   - android-shell/app/src/generated/kotlin
#   - app/src/generated/kotlin
#
# Override with:
#   DAZZIT_OUT=android-shell|ui|both   (default: both)
set -euo pipefail
cd "$(dirname "$0")/.."

OUT_MODE="${DAZZIT_OUT:-both}"

# Read types out of the Android .so that build-rust.sh produced.
LIB="app/src/main/jniLibs/arm64-v8a/libdazzit_core.so"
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
