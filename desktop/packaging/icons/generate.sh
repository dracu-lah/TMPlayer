#!/usr/bin/env bash
# Regenerates the desktop app icons from site/public/logo.svg and site/public/favicon.svg.
# Needs ImageMagick 7 with librsvg and Python 3 with Pillow.
#
#   desktop/packaging/icons/generate.sh
#
# Outputs, all committed:
#   tmplayer.svg             the scalable icon (hicolor/scalable, AppImage)
#   hicolor/<n>x<n>.png      the Linux icon theme sizes
#   tmplayer.png             512 px, the Compose Linux iconFile and the AppImage icon
#   tmplayer.ico             Windows, 16 to 256 px
#   tmplayer.icns            macOS, 16 to 1024 px: the superellipse squircle on Apple's 824/1024 Dock grid
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../../.." && pwd)"
svg="$root/site/public/logo.svg"
fav_svg="$root/site/public/favicon.svg"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

# Rasterise at 2x target resolution via librsvg and downsample to crisp 8-bit RGBA.
# Sizes up to 32 px use the micro-optical favicon variant so small taskbar icons stay sharp.
render() { # size out
	local size="$1" out="$2" src="$svg" base=512 density
	if ((size <= 32)); then
		src="$fav_svg"
		base=108
	fi
	density="$(awk -v n="$size" -v b="$base" 'BEGIN { printf "%.4f", 96 * (2 * n) / b }')"
	magick -background none -density "$density" "$src" -resize "${size}x${size}!" -strip -depth 8 -define png:exclude-chunks=date,time "PNG32:$out"
}

cp "$svg" "$here/tmplayer.svg"
mkdir -p "$here/hicolor"
for n in 16 24 32 48 64 128 256 512; do render "$n" "$here/hicolor/${n}x${n}.png"; done
cp "$here/hicolor/512x512.png" "$here/tmplayer.png"

for n in 16 20 24 32 40 48 64 128 256 1024; do render "$n" "$tmp/$n.png"; done
python3 - "$tmp" "$here" <<'EOF'
import sys
from PIL import Image
tmp, here = sys.argv[1], sys.argv[2]
def img(n): return Image.open(f"{tmp}/{n}.png").convert("RGBA")
ico_sizes = [16, 20, 24, 32, 40, 48, 64, 128, 256]
img(256).save(f"{here}/tmplayer.ico", format="ICO", sizes=[(n, n) for n in ico_sizes],
              append_images=[img(n) for n in ico_sizes if n != 256])

# macOS draws no mask of its own: an app icon is an 824 px squircle centered on a 1024 canvas.
tile = img(1024).resize((824, 824), Image.LANCZOS)
mac = Image.new("RGBA", (1024, 1024), (0, 0, 0, 0))
mac.paste(tile, (100, 100), tile)
mac.save(f"{here}/tmplayer.icns", format="ICNS")
EOF
echo "icons written to $here"
