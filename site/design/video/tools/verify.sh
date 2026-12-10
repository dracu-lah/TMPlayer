#!/usr/bin/env bash
# Prints stream facts and integrated loudness / true peak for out/<name>.mp4.
# Usage: tools/verify.sh <name>
set -euo pipefail
cd "$(dirname "$0")/.."
f="out/$1.mp4"
ffprobe -v error -show_entries stream=codec_name,width,height,r_frame_rate,sample_rate,pix_fmt,color_space -show_entries format=duration -of compact "$f"
ffmpeg -hide_banner -nostats -i "$f" -vn -af ebur128=peak=true -f null - 2>&1 | tail -14 | grep -E "^ +I:|Peak:"
