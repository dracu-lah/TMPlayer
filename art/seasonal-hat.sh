#!/usr/bin/env bash
# Swaps the static assets that cannot switch themselves between the normal logo and the Christmas hat
# variant (design/logo-hat-2026-12-21, locked V2a). Run before building a release that ships inside the
# season (Dec 1 to Jan 6), and run `off` for the first release after it.
#
#   art/seasonal-hat.sh on     copy the variants over the normal files (working tree only, nothing is committed)
#   art/seasonal-hat.sh off    restore the normal files from git (git checkout)
#
# Swapped: the Android launcher foreground (ic_launcher_foreground.xml), the TV banner art
# (tv_banner_art.webp) and the desktop icons (desktop/packaging/icons/tmplayer.*, hicolor/).
# Not swapped, because they switch by date at runtime: the in-app mark (Seasonal.kt), the site header and
# favicon (site/src/scripts/app.js), the web player (webapp/src/ui/seasonal.ts).
# The Android themed (monochrome) layer and the splash icon stay clean on purpose: a tint or a mask would
# flatten the hat.
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$root"
res=app/src/main/res
icons=desktop/packaging/icons
targets=("$res/drawable/ic_launcher_foreground.xml" "$res/drawable-xhdpi/tv_banner_art.webp" "$icons/tmplayer.svg" "$icons/tmplayer.png" "$icons/tmplayer.ico" "$icons/tmplayer.icns" "$icons/hicolor")
case "${1:-}" in
  on)
    cp art/xmas/android/res/drawable/ic_launcher_foreground.xml "$res/drawable/"
    cp art/xmas/android/res/drawable-xhdpi/tv_banner_art.webp "$res/drawable-xhdpi/"
    cp -r "$icons/xmas/." "$icons/"
    echo "Christmas hat assets in place. Build, then run: art/seasonal-hat.sh off"
    ;;
  off)
    git checkout -- "${targets[@]}"
    echo "Normal assets restored."
    ;;
  *) echo "usage: art/seasonal-hat.sh on|off" >&2; exit 2 ;;
esac
