#!/usr/bin/env bash
# Regenerates the desktop app icons from art/icon-square.svg, keeping only the gray card: the soft white ground
# is dropped and the viewBox cropped to the card, so every icon is the logo on a transparent background. Needs ImageMagick 7 with librsvg and Python 3 with Pillow.
#
#   desktop/packaging/icons/generate.sh
#
# Outputs, all committed:
#   tmplayer.svg             the scalable icon (hicolor/scalable, AppImage)
#   hicolor/<n>x<n>.png      the Linux icon theme sizes
#   tmplayer.png             512 px, the Compose Linux iconFile and the AppImage icon
#   tmplayer.ico             Windows, 16 to 256 px
#   tmplayer.icns            macOS, 16 to 1024 px: the card inset on Apple's icon grid
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../../.." && pwd)"
svg="$root/art/icon-square.svg"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

# The SVG is declared 108 px square at 96 dpi (its viewBox is 1024 units); this density makes librsvg rasterise it at exactly
# the target size, so each bitmap comes straight from the vector.
# The card sits at 30,30 and spans 48 of the 108 units; the ground rect is removed.
card="$tmp/card.svg"
sed -e '/<rect width="108" height="108"/d' \
    -e 's/viewBox="0 0 108 108" width="108" height="108"/viewBox="30 30 48 48" width="48" height="48"/' \
    -e 's/a full bleed square of the graphite ground (#3A3A46), never pre-rounded, because every/the card only, on a transparent ground (the Android launcher icon adds the graphite ground), because every/' \
    "$svg" > "$card"
grep -q 'viewBox="30 30 48 48"' "$card" || { echo "card.svg crop failed" >&2; exit 1; }
! grep -q '<rect' "$card" || { echo "ground rect still present" >&2; exit 1; }

render() { # size out
  local density
  density="$(awk -v n="$1" 'BEGIN { printf "%.4f", 96 * n / 48 }')"
  magick -background none -density "$density" "$card" -resize "${1}x${1}!" "PNG32:$2"
}

cp "$card" "$here/tmplayer.svg"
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

# macOS draws no mask of its own: the card (already a squircle) is inset to 824 on a 1024 canvas, with the
# transparent margin around it.
tile = img(1024).resize((824, 824), Image.LANCZOS)
mac = Image.new("RGBA", (1024, 1024), (0, 0, 0, 0))
mac.paste(tile, (100, 100), tile)
mac.save(f"{here}/tmplayer.icns", format="ICNS")
EOF
echo "icons written to $here"

# The splash (os/FirstPaint): the whole square, Graphite ground and all, with the card 128 px across at
# 100 %, the size the window's loader draws it at (48 of the 108 units, so the picture is 288 px).
mkdir -p "$here/../splash"
for pair in 288:splash.png 360:splash@125pct.png 432:splash@150pct.png 576:splash@200pct.png; do
  n="${pair%%:*}"
  density="$(awk -v n="$n" 'BEGIN { printf "%.4f", 96 * n / 108 }')"
  magick -background none -density "$density" "$svg" -resize "${n}x${n}!" "PNG24:$here/../splash/${pair#*:}"
done
