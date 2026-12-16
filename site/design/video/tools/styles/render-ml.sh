#!/usr/bin/env bash
# Malayalam family skit reel: raw render, two-pass loudnorm to -14 LUFS / TP under -1 dB (video copied),
# the no-music stem (voice plus SFX, wav), and 6 key frames. SKIP_RENDER=1 redoes only the audio pass and frames.
# Usage: tools/styles/render-ta.sh   (srt and cues come from tools/audio/ml_post.py)
set -euo pipefail
cd "$(dirname "$0")/../.."
export NODE_OPTIONS=--dns-result-order=ipv4first
out=out/styles name=family-skit-ml
mkdir -p $out/frames
if [[ -z ${SKIP_RENDER:-} ]]; then
  npx remotion render StyleFamilySkitMl $out/raw-$name.mp4 --concurrency=4 --codec=h264 --crf=16 --image-format=png --pixel-format=yuv420p \
    --color-space=bt709 --audio-codec=aac --sample-rate=48000 --gl=angle
fi
target="I=-14:TP=-2:LRA=11"
stats=$(ffmpeg -hide_banner -nostats -i $out/raw-$name.mp4 -vn -af "loudnorm=$target:print_format=json" -f null - 2>&1 | sed -n '/^{/,/^}/p')
get() { jq -r ".$1" <<<"$stats"; }
ffmpeg -hide_banner -loglevel error -y -i $out/raw-$name.mp4 -map 0:v -map 0:a -c:v copy \
  -af "loudnorm=$target:measured_I=$(get input_i):measured_TP=$(get input_tp):measured_LRA=$(get input_lra):measured_thresh=$(get input_thresh):offset=$(get target_offset):linear=true" \
  -c:a aac -b:a 192k -ar 48000 -movflags +faststart $out/$name.mp4
npx remotion render StyleFamilySkitMl $out/stem-$name-nomusic.wav --codec=wav --audio-codec=pcm-16 --props='{"stem":"nomusic"}' --gl=angle
ffmpeg -hide_banner -loglevel error -y -i $out/$name.mp4 -i $out/stem-$name-nomusic.wav -map 0:v -map 1:a -c:v copy -c:a aac -b:a 192k -ar 48000 -shortest -movflags +faststart $out/$name-voice.mp4
# the stem keeps the master's gain so it drops in for the music-free version
for t in 0.8 3.4 7.6 11.2 14.0 15.8 19.0 25.0; do
  ffmpeg -hide_banner -loglevel error -y -ss $t -i $out/$name.mp4 -frames:v 1 -q:v 2 $out/frames/$name-$t.jpg
done
ffmpeg -hide_banner -nostats -i $out/$name.mp4 -af ebur128=peak=true -f null - 2>&1 | grep -E "^\s+(I|Peak):" | tail -2
echo "done: $out/$name.mp4"
