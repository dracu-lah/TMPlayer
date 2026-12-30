#!/bin/bash
# Makes the small test files, all of them test pictures and tones.
#   make-media.sh web          the files the web app's end to end tests play (webapp/e2e/media, committed);
#                              run again after changing a line there
#   make-media.sh matrix DIR   the playback matrix: one clip per row of expected.tsv, made at run time
set -e
here="$(cd "$(dirname "$0")" && pwd)"
q="-hide_banner -loglevel error -y"
out="-fflags +bitexact -map_metadata -1"
H264="-c:v libx264 -preset veryfast -b:v 200k -g 25 -pix_fmt yuv420p"
# Windows' Git Bash has "python"; elsewhere it is "python3".
py="$(command -v python3 || command -v python)"

# The files the end to end tests play (4 s, 320 x 180), one per way a file plays: native, repacked,
# sound converted, decoded by libav.js (AVI and the old formats), and ones that need the app.
web() {
cd "$here/../webapp/e2e/media"
SRC="-f lavfi -i testsrc2=size=320x180:rate=25:duration=4 -f lavfi -i sine=frequency=440:duration=4:sample_rate=48000"
ffmpeg $q $SRC -map 0 -map 1 $out $H264 -c:a aac -b:a 64k -movflags +faststart h264-aac.mp4
ffmpeg $q $SRC -map 0 -map 1 $out $H264 -c:a aac -b:a 64k tail-index.mp4
ffmpeg $q $SRC -map 0 -map 1 $out $H264 -c:a aac -b:a 64k h264-aac.mkv
ffmpeg $q $SRC -map 0 -map 1 $out $H264 -c:a aac -b:a 64k h264-aac.ts
ffmpeg $q $SRC -map 0 -map 1 $out $H264 -c:a ac3 -b:a 96k h264-ac3.mkv
ffmpeg $q $SRC -map 0 -map 1 $out -c:v libvpx-vp9 -deadline realtime -cpu-used 8 -b:v 200k -g 25 -c:a libopus -b:a 48k vp9-opus.webm
ffmpeg $q $SRC -map 0 -map 1 $out -c:v mpeg4 -b:v 200k -g 25 -c:a ac3 -b:a 96k mpeg4.avi
ffmpeg $q $SRC -map 0 -map 1 -map 1 $out -c:v mpeg4 -vtag XVID -bf 2 -b:v 200k -g 50 -c:a libmp3lame -ar 44100 -b:a 64k xvid-mp3.avi
ffmpeg $q $SRC -map 0 -map 1 $out -c:v msmpeg4 -b:v 200k -g 25 -c:a libmp3lame -ar 44100 -b:a 64k divx3.avi
ffmpeg $q $SRC -map 0 -map 1 $out $H264 -bf 0 -c:a libmp3lame -ar 44100 -b:a 64k h264-mp3.avi
ffmpeg $q $SRC -map 0 -map 1 $out -c:v wmv2 -b:v 200k -c:a wmav2 -b:a 64k wmv2.wmv
# AVIs libav.js cannot finish: a picture it decodes but does not convert (RGB555), sound it has no decoder for
# (G.723.1), a file cut off part way.
ffmpeg $q -f lavfi -i testsrc2=size=320x180:rate=25:duration=4 $out -c:v msvideo1 msvideo1.avi
ffmpeg $q -f lavfi -i testsrc2=size=320x180:rate=25:duration=4 -f lavfi -i sine=frequency=440:duration=4:sample_rate=8000 -map 0 -map 1 $out -c:v mpeg4 -b:v 200k -g 25 -c:a g723_1 -ac 1 -b:a 6300 mpeg4-g723.avi
# The old formats chat (/chat/-1008): containers mediabunny does not open, pictures it cannot name, sound it cannot read.
OLD="-f lavfi -i testsrc2=size=320x176:rate=25:duration=4 -f lavfi -i sine=frequency=440:duration=4:sample_rate=44100 -map 0 -map 1"
ffmpeg $q $OLD $out -c:v flv -b:v 200k -g 25 -c:a libmp3lame -b:a 64k flv-mp3.flv
ffmpeg $q $OLD $out -c:v rv20 -b:v 200k -g 25 -c:a ac3 -b:a 96k rv20-ac3.rm
ffmpeg $q $OLD $out -c:v mpeg2video -b:v 300k -g 12 -c:a mp2 -b:a 128k -f vob mpeg2-mp2.vob
ffmpeg $q $OLD $out -c:v mpeg2video -b:v 300k -g 12 -c:a mp2 -b:a 128k mpeg2-mp2.ts
ffmpeg $q $OLD $out -c:v mpeg4 -b:v 200k -g 25 -c:a aac -b:a 64k mpeg4-aac.mkv
ffmpeg $q $OLD $out $H264 -c:a truehd -strict -2 h264-truehd.mkv
ffmpeg $q $OLD $out -c:v libtheora -q:v 5 -g 25 -c:a libvorbis -q:a 2 theora-vorbis.ogv
head -c 143500 xvid-mp3.avi > cut.avi
# 20 s with three chapters (Intro, The Harbour, Credits): the chapter bar, the skip pill and the autoplay tests.
printf ';FFMETADATA1\n[CHAPTER]\nTIMEBASE=1/1000\nSTART=0\nEND=5000\ntitle=Intro\n[CHAPTER]\nTIMEBASE=1/1000\nSTART=5000\nEND=15000\ntitle=The Harbour\n[CHAPTER]\nTIMEBASE=1/1000\nSTART=15000\nEND=20000\ntitle=Credits\n' > chapters.txt
LONG="-f lavfi -i testsrc2=size=320x180:rate=25:duration=20 -f lavfi -i sine=frequency=440:duration=20:sample_rate=48000 -i chapters.txt -map 0 -map 1 -map_metadata 2"
LOWH264="-c:v libx264 -preset veryfast -b:v 60k -g 25 -pix_fmt yuv420p -c:a aac -b:a 32k"
ffmpeg $q $LONG $out $LOWH264 chapters.mkv
ffmpeg $q $LONG $out $LOWH264 -movflags +faststart chapters.mp4
rm chapters.txt
# 60 s of H.264 in an MKV with its own subtitles (embedsubs.spec.ts): English SubRip, marked default, and Hebrew ASS.
printf '1\n00:00:01,000 --> 00:00:30,000\nHarbour lights\n\n2\n00:00:45,000 --> 00:00:59,000\nThe tide is in\n' > subs.srt
printf '[Script Info]\nScriptType: v4.00+\n\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\nDialogue: 0,0:00:01.00,0:00:30.00,Default,,0,0,0,,{\\an8}\xd7\xa9\xd7\x9c\xd7\x95\xd7\x9d OK.\n' > subs.ass
ffmpeg $q -f lavfi -i testsrc2=size=320x180:rate=25:duration=60 -f lavfi -i sine=frequency=440:duration=60:sample_rate=48000 -i subs.srt -i subs.ass -map 0 -map 1 -map 2 -map 3 $out $LOWH264 -c:s:0 srt -c:s:1 ass -metadata:s:s:0 language=eng -metadata:s:s:1 language=heb -disposition:s:0 default -disposition:s:1 0 subbed.mkv
rm subs.srt subs.ass
# 30 s with two sound tracks told apart by their tone (audio-switch.spec.ts): AAC at 440 Hz in English, AC-3 at 1000 Hz in French.
TWO="-f lavfi -i testsrc2=size=320x180:rate=25:duration=30 -f lavfi -i sine=frequency=440:duration=30:sample_rate=48000 -f lavfi -i sine=frequency=1000:duration=30:sample_rate=48000 -map 0 -map 1 -map 2"
TWOSOUND="-c:v libx264 -preset veryfast -b:v 60k -g 100 -pix_fmt yuv420p -c:a:0 aac -b:a:0 48k -c:a:1 ac3 -b:a:1 96k -metadata:s:a:0 language=eng -metadata:s:a:1 language=fra"
ffmpeg $q $TWO $out $TWOSOUND two-sound.mkv
ffmpeg $q $TWO $out $TWOSOUND -movflags +faststart two-sound.mp4
# Dolby Vision labels on a plain HEVC test picture (dolbyvision.spec.ts): profile 5 has no compatible base, 8.1 has.
ffmpeg $q -f lavfi -i testsrc2=size=160x90:rate=25:duration=12 $out -c:v libx265 -preset veryfast -b:v 20k -g 25 -pix_fmt yuv420p10le -x265-params log-level=error:bframes=0:open-gop=0 -tag:v hvc1 hevc.tmp.mp4
"$py" "$here/dvcc.py" hevc.tmp.mp4 dv-p5.mp4 5 0
"$py" "$here/dvcc.py" hevc.tmp.mp4 dv-p81.mp4 8 1
rm hevc.tmp.mp4
# An AVI whose header is cut off after the first 4 KiB: FFmpeg cannot read it.
head -c 4096 divx3.avi > broken.avi
ffmpeg $q -f lavfi -i testsrc2=size=160x240:rate=1 -frames:v 1 -q:v 6 $out thumb.jpg
# A video kept in a ZIP and cut into three pieces (Name.zip.001 and on, as a chat holds them): stored, so it plays out of the
# archive; and the same in a deflated one (which cannot). The MKV cut into three raw pieces is the other way a video is split.
"$py" - <<'PY'
import zipfile
for name, method in (("zipped", zipfile.ZIP_STORED), ("deflated", zipfile.ZIP_DEFLATED)):
    with zipfile.ZipFile(name + ".zip", "w", method) as z:
        z.write("h264-aac.mp4", "Clip.1080p.mp4")
        z.writestr("readme.txt", "A video in a box.\n")
PY
split -b 40000 -d -a 3 --numeric-suffixes=1 zipped.zip zipped.zip.
split -b 50000 -d -a 3 --numeric-suffixes=1 h264-aac.mkv raw.mkv.
mv deflated.zip deflated.zip.001
rm zipped.zip
# Telegram's storyboard for Native Clip (the `storyboard` flag): two 160 x 90 tiles, at 0 s and 1 s, so its
# map covers only the first 2 s of the 4 s clip and a later moment shows the nearest tile with its hint.
ffmpeg $q -i h264-aac.mp4 -vf "fps=1,scale=160:90,tile=2x1" -frames:v 1 $out storyboard.jpg
printf 'file=storyboard.jpg\nframe_width=160\nframe_height=90\n0,0,0\n1,160,0\n' >storyboard.map
}

# One clip per format (4 s, 320 x 180). Every name here has a row in expected.tsv.
matrix() {
# The AV1 encoder is chatty without this.
export SVT_LOG=1
mkdir -p "$1"
cd "$1"
local src=(-f lavfi -i testsrc2=size=320x180:rate=25:duration=4 -f lavfi -i sine=frequency=440:duration=4:sample_rate=48000 -map 0 -map 1)
local aac="-c:a aac -b:a 64k" opus="-c:a libopus -b:a 48k"
local h265="-c:v libx265 -preset ultrafast -b:v 200k -g 25 -x265-params log-level=error"
local vpx="-deadline realtime -cpu-used 8 -b:v 200k -g 25 -pix_fmt yuv420p"
local av1="-c:v libsvtav1 -preset 12 -g 25"
ffmpeg -hide_banner -encoders 2>/dev/null | grep -q libsvtav1 || av1="-c:v libaom-av1 -cpu-used 8 -usage realtime -g 25 -b:v 200k"
enc() { local name=$1; shift; ffmpeg $q "${src[@]}" $out "$@" "$name"; }
enc h264-aac.mp4 $H264 $aac -movflags +faststart
enc h264-aac-tail.mp4 $H264 $aac
enc h264-aac.mkv $H264 $aac
enc h264-aac.ts $H264 $aac
enc h264-aac.avi $H264 -bf 0 $aac
enc h264-ac3.mkv $H264 -c:a ac3 -b:a 96k
enc h264-eac3.mkv $H264 -c:a eac3 -b:a 96k
enc h264-opus.mkv $H264 $opus
# FFmpeg's DTS encoder is experimental and some builds leave it out: the run then skips the row.
enc h264-dts.mkv $H264 -c:a dca -strict -2 -ar 48000 -ac 2 || rm -f h264-dts.mkv
enc hevc8-aac.mkv $h265 -pix_fmt yuv420p $aac
enc hevc10-aac.mkv $h265 -pix_fmt yuv420p10le $aac
enc av1-8-opus.mkv $av1 -pix_fmt yuv420p $opus
enc av1-10-opus.mp4 $av1 -pix_fmt yuv420p10le $opus -movflags +faststart
enc vp9-opus.webm -c:v libvpx-vp9 $vpx $opus
enc vp8-opus.webm -c:v libvpx $vpx $opus
enc mpeg4-mp3.avi -c:v mpeg4 -vtag XVID -b:v 200k -g 25 -c:a libmp3lame -b:a 64k
# A video cut into three raw pieces, as a chat holds it, and one stored (playable) and one deflated ZIP.
rm -f split.mkv.0* stored.zip deflated.zip
split -b $(($(wc -c <h264-aac.mkv) / 3 + 1)) -d -a 3 --numeric-suffixes=1 h264-aac.mkv split.mkv.
"$py" - <<'PY'
import zipfile
for name, method in (("stored", zipfile.ZIP_STORED), ("deflated", zipfile.ZIP_DEFLATED)):
    with zipfile.ZipFile(name + ".zip", "w", method) as z:
        z.write("h264-aac.mp4", "clip.mp4")
PY
# Not a video at all, under a video's name: the same bytes every run.
"$py" -c 'import random; random.seed(1); open("noise.mkv", "wb").write(random.randbytes(200000))'
}

case "${1:-}" in
    web) web ;;
    matrix) matrix "${2:?usage: make-media.sh matrix DIR}" ;;
    *) echo "usage: make-media.sh web | matrix DIR" >&2; exit 2 ;;
esac
