#!/usr/bin/env bash
# Renders one composition, writes its .srt, then normalises the audio to -14 LUFS / -1 dBTP
# with a two-pass loudnorm (video stream copied, not re-encoded).
# SKIP_RENDER=1 redoes only the srt and the audio pass from the existing raw file.
# Usage: tools/render.sh <CompositionId> <caption-stem> <out-name>
# Example: tools/render.sh Trailer trailer trailer-16x9
set -euo pipefail
comp=$1 stem=$2 name=$3
cd "$(dirname "$0")/.."
mkdir -p out
export NODE_OPTIONS=--dns-result-order=ipv4first

if [[ -z ${SKIP_RENDER:-} ]]; then
  npx remotion render "$comp" "out/raw-$name.mp4" --concurrency=4 --codec=h264 --crf=18 \
  --pixel-format=yuv420p --color-space=bt709 --audio-codec=aac --sample-rate=48000
fi
node tools/srt.mjs "$stem" "out/$name.srt"

target="I=-14:TP=-1.3:LRA=11"
stats=$(ffmpeg -hide_banner -nostats -i "out/raw-$name.mp4" -vn -af "loudnorm=$target:print_format=json" -f null - 2>&1 |
  sed -n '/^{/,/^}/p')
get() { jq -r ".$1" <<<"$stats"; }
ffmpeg -hide_banner -loglevel error -y -i "out/raw-$name.mp4" -map 0:v -map 0:a -c:v copy \
  -af "loudnorm=$target:measured_I=$(get input_i):measured_TP=$(get input_tp):measured_LRA=$(get input_lra):measured_thresh=$(get input_thresh):offset=$(get target_offset):linear=true" \
  -c:a aac -b:a 192k -ar 48000 -movflags +faststart "out/$name.mp4"
echo "done: out/$name.mp4"
