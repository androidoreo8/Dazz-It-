#!/usr/bin/env bash
set -euo pipefail
out="${1:-dsd-references}"
mkdir -p "$out"
cc -O3 -Wall -Wextra "$(dirname "$0")/reference.c" -lm -o "$out/generate"
cd "$out"
./generate > reference.s24
if command -v flac >/dev/null; then
    flac --silent -f --force-raw-format --endian=little --sign=signed --channels=2 --bps=24 --sample-rate=88200 reference.s24 -o Reference.flac
else
    ffmpeg -v error -y -f s24le -ar 88200 -ac 2 -i reference.s24 -c:a flac Reference.flac
fi
