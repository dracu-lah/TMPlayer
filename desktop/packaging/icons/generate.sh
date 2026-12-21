#!/usr/bin/env bash
# Regenerates the desktop app icons from art/icon-square.svg, the gray card on the soft white ground the Android
# launcher icon uses. Needs ImageMagick 7 with librsvg and Python 3 with Pillow.
#
#   desktop/packaging/icons/generate.sh
#
# Outputs, all committed:
#   tmplayer.svg             the scalable icon (hicolor/scalable, AppImage)
#   hicolor/<n>x<n>.png      the Linux icon theme sizes
#   tmplayer.png             512 px, the Compose Linux iconFile and the AppImage icon
#   tmplayer.ico             Windows, 16 to 256 px
#   tmplayer.icns            macOS, 16 to 1024 px: the square rounded and inset on Apple's icon grid
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../../.." && pwd)"
# XMAS=1 draws the Christmas variant (art/icon-square-xmas.svg) into icons/xmas/, leaving the normal icons alone.
svg="$root/art/icon-square${XMAS:+-xmas}.svg"
out="$here${XMAS:+/xmas}"
mkdir -p "$out"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

# The SVG is declared 108 px square at 96 dpi (its viewBox is 1024 units); this density makes librsvg rasterise it at exactly
# the target size, so each bitmap comes straight from the vector.
render() { # size out
  local density
  density="$(awk -v n="$1" 'BEGIN { printf "%.4f", 96 * n / 108 }')"
  magick -background none -density "$density" "$svg" -resize "${1}x${1}!" "PNG32:$2"
}

cp "$svg" "$out/tmplayer.svg"
mkdir -p "$out/hicolor"
for n in 16 24 32 48 64 128 256 512; do render "$n" "$out/hicolor/${n}x${n}.png"; done
cp "$out/hicolor/512x512.png" "$out/tmplayer.png"

for n in 16 20 24 32 40 48 64 128 256 1024; do render "$n" "$tmp/$n.png"; done
python3 - "$tmp" "$out" <<'EOF'
import sys
from PIL import Image
tmp, here = sys.argv[1], sys.argv[2]
def img(n): return Image.open(f"{tmp}/{n}.png").convert("RGBA")
ico_sizes = [16, 20, 24, 32, 40, 48, 64, 128, 256]
img(256).save(f"{here}/tmplayer.ico", format="ICO", sizes=[(n, n) for n in ico_sizes],
              append_images=[img(n) for n in ico_sizes if n != 256])

# macOS draws no mask of its own: an app icon is a rounded square of 824 on a 1024 canvas, with
# corners of about 185, and the transparent margin around it. The full bleed square is drawn that way.
from PIL import ImageDraw
tile = img(1024).resize((824, 824), Image.LANCZOS)
mask = Image.new("L", (824 * 4, 824 * 4), 0)
ImageDraw.Draw(mask).rounded_rectangle((0, 0, 824 * 4 - 1, 824 * 4 - 1), radius=185 * 4, fill=255)
tile.putalpha(Image.composite(tile.getchannel("A"), Image.new("L", (824, 824), 0), mask.resize((824, 824), Image.LANCZOS)))
mac = Image.new("RGBA", (1024, 1024), (0, 0, 0, 0))
mac.paste(tile, (100, 100), tile)
mac.save(f"{here}/tmplayer.icns", format="ICNS")
EOF
echo "icons written to $out"
