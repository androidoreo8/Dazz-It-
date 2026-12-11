#!/usr/bin/env bash
# One command that runs everything that can run on your computer.
set -euo pipefail
cd "$(dirname "$0")/.."
cargo fmt --all -- --check
cargo clippy --workspace --all-targets -- -D warnings
cargo test --workspace
echo "All checks passed."
