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

# Library mode reads the types out of a compiled library, so build one
# for your computer first (it is only used to read the type info).
cargo build -p dazzit-core

case "$(uname -s)" in
  Darwin) LIB=target/debug/libdazzit_core.dylib ;;
  *)      LIB=target/debug/libdazzit_core.so ;;
esac

OUT_MODE="${DAZZIT_OUT:-both}"

generate_to() {
  local out="$1"
  echo "→ Generating Kotlin bindings into $out"
  rm -rf "$out"
  mkdir -p "$out"
  cargo run -q -p uniffi-bindgen -- generate \
    --library "$LIB" --language kotlin --out-dir "$out"
  echo "  Generated Kotlin in $out"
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
