#!/usr/bin/env bash
# Turns rust-core/src/api.rs into Kotlin code the app can call.
# Re-run this every time api.rs changes.
set -euo pipefail
cd "$(dirname "$0")/.."

# Library mode reads the types out of a compiled library, so build one
# for your computer first (it is only used to read the type info).
cargo build -p dazzit-core

case "$(uname -s)" in
  Darwin) LIB=target/debug/libdazzit_core.dylib ;;
  *)      LIB=target/debug/libdazzit_core.so ;;
esac

OUT=android-shell/app/src/generated/kotlin
rm -rf "$OUT"
cargo run -q -p uniffi-bindgen -- generate \
  --library "$LIB" --language kotlin --out-dir "$OUT"

echo "Generated Kotlin in $OUT"
