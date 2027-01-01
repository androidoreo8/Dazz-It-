#!/usr/bin/env bash
# Makes a few short tagged songs, so no real music is needed.
set -euo pipefail
OUT=${1:?folder}; mkdir -p "$OUT"
make() { # file title artist album rate format seconds tone color
  ffmpeg -v error -y -f lavfi -i "$9" -frames:v 1 "$OUT/cover.png"
  ffmpeg -v error -y -f lavfi -i "sine=f=$8:r=$5:d=$7" -f lavfi -i "anoisesrc=r=$5:d=$7:a=0.03:c=pink" -i "$OUT/cover.png" \
    -filter_complex "[0:a][1:a]amix=inputs=2,volume=0.5,aformat=sample_fmts=$6:channel_layouts=stereo[a]" -map "[a]" -map 2:v \
    -c:a flac -c:v copy -disposition:v attached_pic \
    -metadata title="$2" -metadata artist="$3" -metadata album="$4" "$OUT/$1.flac"
}
make one "First Light" "Test Band" "Test Album" 44100 s16 75 220 "color=c=0xF4F4F4:s=600x600:d=1"
make two "Quiet Harbour, a Rather Long Title for a Small Screen" "Test Band" "Test Album" 96000 s32 70 330 "color=c=0x804020:s=600x600:d=1"
make three "Third Rail" "Other Band" "Test Album" 48000 s16 70 440 "testsrc2=s=600x600:d=1"
make four "夜の海" "Other Band" "Second Album" 44100 s16 65 262 "color=c=0x206050:s=600x600:d=1"
cp "$OUT/one.flac" "$OUT/one copy.flac"
for n in 1 2 3; do # Songs with no cover.
  ffmpeg -v error -y -f lavfi -i "sine=f=$((200 * n)):r=44100:d=40" -metadata title="Bare $n" -metadata artist="No Cover $n" \
    -metadata album="Plain $n" "$OUT/bare$n.flac"
done
for f in one two three four; do
  {
    for i in $(seq 0 12); do printf '[00:%02d.00]Line number %d keeps the time\n' $((i * 5 % 60)) $((i + 1)); done
  } | sort -u > "$OUT/$f.lrc"
done
printf '[00:00.00]<00:00.00>All <00:01.00>the <00:02.00>way <00:03.00>back <00:04.00>home\n[00:06.00]<00:06.00>Under <00:07.00>the <00:08.00>slow <00:09.00>lights\n[00:12.00]<00:12.00>We <00:13.00>keep <00:14.00>on <00:15.00>moving\n[00:18.00]<00:18.00>Until <00:20.00>morning\n[00:24.00]<00:24.00>All <00:26.00>the <00:28.00>way <00:30.00>back <00:32.00>home\n' > "$OUT/three.lrc"
rm "$OUT/cover.png"; ls -la "$OUT"
