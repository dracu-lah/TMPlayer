#!/usr/bin/env bash
# Renders one style video into out/styles/: raw render, English .srt from its cues, then a
# two-pass loudnorm to -14 LUFS / -1.3 dBTP with the video stream copied (as tools/render.sh).
# STEM=vo|music renders only that part of the mix to out/styles/stem-<name>-<stem>.wav instead,
# for measuring the voice against the music. SKIP_RENDER=1 redoes only the srt and audio pass.
# Usage: tools/styles/render.sh <CompositionId> <style> (e.g. StyleSheru 01-sheru-boss)
set -euo pipefail
comp=$1 style=$2
cd "$(dirname "$0")/../.."
mkdir -p out/styles
export NODE_OPTIONS=--dns-result-order=ipv4first

if [[ -n ${STEM:-} ]]; then
  npx remotion render "$comp" "out/styles/stem-$style-$STEM.wav" --codec=wav --audio-codec=pcm-16 --props="{\"stem\":\"$STEM\"}"
  exit 0
fi
if [[ -z ${SKIP_RENDER:-} ]]; then
  npx remotion render "$comp" "out/styles/raw-$style.mp4" --concurrency=4 --codec=h264 --crf=18 \
    --pixel-format=yuv420p --color-space=bt709 --audio-codec=aac --sample-rate=48000
fi
node tools/styles/srt.mjs "$style" "out/styles/$style.srt"

# TP aims under -1.3 so the AAC encode lands at or below -1.3 dBTP
target="I=-14:TP=-2:LRA=11"
stats=$(ffmpeg -hide_banner -nostats -i "out/styles/raw-$style.mp4" -vn -af "loudnorm=$target:print_format=json" -f null - 2>&1 |
  sed -n '/^{/,/^}/p')
get() { jq -r ".$1" <<<"$stats"; }
ffmpeg -hide_banner -loglevel error -y -i "out/styles/raw-$style.mp4" -map 0:v -map 0:a -c:v copy \
  -af "loudnorm=$target:measured_I=$(get input_i):measured_TP=$(get input_tp):measured_LRA=$(get input_lra):measured_thresh=$(get input_thresh):offset=$(get target_offset):linear=true" \
  -c:a aac -b:a 192k -ar 48000 -movflags +faststart "out/styles/$style.mp4"
echo "done: out/styles/$style.mp4"
