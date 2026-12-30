#!/usr/bin/env bash
# Builds the Linux release packages from the app image that `:desktop:createReleaseDistributable` makes.
#
#   ./gradlew :desktop:createReleaseDistributable -PdesktopVersion=1.18.0
#   desktop/packaging/linux/package.sh 1.18.0 [tar] [appimage]
#
# With no format named it builds both into desktop/build/packages (OUT overrides):
#
#   TMPlayer-<v>-linux-x64.tar.xz   by hand on any distribution; what the AUR PKGBUILD builds from
#   TMPlayer-<v>-x86_64.AppImage    any distribution, nothing installed
#   TMPlayer-<v>-x86_64.AppImage.zsync  the AppImage's block map, when zsyncmake is installed
#
# The natives are stripped once in a staging copy (the app image itself is left alone) and both
# formats are compressed hard (xz for the tarball, zstd at its top level with 1 MB blocks for the
# AppImage, whose runtime reads no other compressor), which is what makes the jars' stored entries
# pay off.
#
# The AppImage comes from appimagetool; set APPIMAGETOOL to its path if it is not on PATH. The
# deb, rpm and Flatpak that earlier releases carried are no longer built.
#
# The AppImage carries its update information (the AppImage spec's gh-releases-zsync form), which
# tells AppImageUpdate, AppImageLauncher, AM and the like to fetch the .zsync from the latest
# GitHub release and download only the blocks that changed. appimagetool writes that .zsync beside
# the AppImage when zsyncmake (the zsync package) is on PATH, and silently skips it otherwise, so
# CI installs it and checks the file is there. The app's own updater does not use it: it replaces
# the whole file, which works the same whether or not the information is embedded.
#
# The floor is glibc 2.35 and GCC 12's libstdc++ (GLIBCXX_3.4.30): Ubuntu 22.04, Pop!_OS 22.04,
# Debian 12, Mint 21, Fedora 36, openSUSE Leap 15.5, RHEL 9 or Arch, or newer (issue #30). The
# published TDLib and libmpv were linked on Ubuntu 24.04 against glibc 2.38, so a release builds the
# app image with -PtmplayerLinuxNatives=<dir>: desktop/build.gradle.kts then swaps in the TDLib,
# libmpv, libmediampv and their six Ubuntu libraries that scripts/build-tdlib-linux.sh and
# scripts/build-mpv-linux-2-35.sh build on Ubuntu 22.04, each checked against
# natives/linux-2-35/PINS.txt. glibc-floor.sh checks the result (MAX_GLIBC, MAX_GLIBCXX).
set -euo pipefail

version="${1:?usage: package.sh <version> [tar] [appimage]}"
shift
formats=("$@")
[ ${#formats[@]} -eq 0 ] && formats=(tar appimage)
for f in "${formats[@]}"; do
  case "$f" in tar|appimage) ;; *) echo "unknown format: $f (tar or appimage)" >&2; exit 1 ;; esac
done

here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../../.." && pwd)"
app="${APP_IMAGE:-$root/desktop/build/compose/binaries/main-release/app/TMPlayer}"
out="${OUT:-$root/desktop/build/packages}"
work="${WORK:-$root/desktop/build/packaging-work}"
id="io.github.dracu_lah.TMPlayer"
icons="$root/desktop/packaging/icons"

[ -x "$app/bin/TMPlayer" ] || { echo "no app image at $app; run :desktop:createReleaseDistributable first" >&2; exit 1; }
release_date="$(git -C "$root" log -1 --format=%cs 2>/dev/null || date -u +%F)"

rm -rf "$work"
mkdir -p "$work" "$out"

# The freedesktop integration both formats share: launcher, icons, AppStream metadata, licence.
share="$work/share"
install -Dm644 "$here/$id.desktop" "$share/applications/$id.desktop"
for png in "$icons"/hicolor/*.png; do
  size="$(basename "$png" .png)"
  install -Dm644 "$png" "$share/icons/hicolor/$size/apps/$id.png"
done
install -Dm644 "$icons/tmplayer.svg" "$share/icons/hicolor/scalable/apps/$id.svg"
mkdir -p "$share/metainfo"
sed -e "s/@VERSION@/$version/" -e "s/@DATE@/$release_date/" \
  "$here/$id.metainfo.xml" > "$share/metainfo/$id.metainfo.xml"
install -Dm644 "$root/LICENSE" "$share/doc/tmplayer/copyright"
install -Dm644 "$root/LICENSE-OPENSSL-EXCEPTION.md" "$share/doc/tmplayer/LICENSE-OPENSSL-EXCEPTION.md"
install -Dm644 "$root/THIRD_PARTY_NOTICES.md" "$share/doc/tmplayer/THIRD_PARTY_NOTICES.md"
install -Dm644 "$root/ui/src/jvmMain/resources/fonts/OFL.txt" "$share/doc/tmplayer/OFL-Noto.txt"
# Checked here rather than by appimagetool, which only knows the older .appdata.xml name.
if command -v desktop-file-validate >/dev/null; then desktop-file-validate "$share/applications/$id.desktop"; fi
if command -v appstreamcli >/dev/null; then appstreamcli validate --no-net "$share/metainfo/$id.metainfo.xml"; fi

# One staging copy of the app image, with the unstripped ELF natives stripped, shared by both formats.
stage="$work/app"
cp -a "$app" "$stage"
if command -v strip >/dev/null; then
  is_elf() { [ "$(head -c4 "$1" 2>/dev/null | od -An -c | tr -d ' ')" = '177ELF' ]; }
  while IFS= read -r -d '' f; do
    if is_elf "$f"; then strip --strip-unneeded "$f" 2>/dev/null || true; fi
  done < <(find "$stage/lib/app" "$stage/lib/runtime" -type f \( -name '*.so' -o -name '*.so.*' -o -path '*/runtime/bin/*' \) -print0 2>/dev/null)
fi

# xwayland-satellite (MPL-2.0), built by scripts/build-xwayland-satellite-linux.sh: the app starts it
# on a fractional output scale under sway and kin (XwaylandSatellite.kt). SATELLITE_DIR unset
# (a local build) ships without it and the app falls back to a system one, or to soft text.
if [ -n "${SATELLITE_DIR:-}" ]; then
  [ -x "$SATELLITE_DIR/xwayland-satellite" ] || { echo "no xwayland-satellite in $SATELLITE_DIR" >&2; exit 1; }
  mkdir -p "$stage/lib/satellite"
  cp -a "$SATELLITE_DIR/." "$stage/lib/satellite/"
  install -Dm644 "$SATELLITE_DIR/LICENSE" "$share/doc/tmplayer/LICENSE-xwayland-satellite-MPL-2.0.txt"
  install -Dm644 "$SATELLITE_DIR/SOURCE.txt" "$share/doc/tmplayer/SOURCE-xwayland-satellite.txt"
fi

has() { local f; for f in "${formats[@]}"; do [ "$f" = "$1" ] && return 0; done; return 1; }

if has tar; then
  top="TMPlayer-$version"
  mkdir -p "$work/tar/$top"
  cp -a "$stage/." "$work/tar/$top/"
  cp -a "$share" "$work/tar/$top/share"
  # AppRun's twin for the unpacked tarball and the AUR package.
  cat > "$work/tar/$top/bin/tmplayer-start" <<'START'
#!/bin/sh
# Starts TMPlayer with its class archive (lib/app/tmplayer.jsa), which names each jar through
# descriptor 9. bin/TMPlayer starts without it.
HERE="$(dirname "$(readlink -f "$0")")"
unset _JPACKAGE_LAUNCHER
# A folder that cannot be opened must not stop the start.
[ -r "$HERE/../lib/app" ] && exec 9<"$HERE/../lib/app"
exec "$HERE/TMPlayer" "$@"
START
  chmod 755 "$work/tar/$top/bin/tmplayer-start"
  tar -C "$work/tar" --owner=0 --group=0 -cf - "$top" | xz -9 -T0 > "$out/TMPlayer-$version-linux-x64.tar.xz"
  echo "built $out/TMPlayer-$version-linux-x64.tar.xz"
fi

if has appimage; then
  tool="${APPIMAGETOOL:-$(command -v appimagetool || true)}"
  [ -n "$tool" ] || { echo "appimagetool not found; set APPIMAGETOOL" >&2; exit 1; }
  tool="$(cd "$(dirname "$tool")" && pwd)/$(basename "$tool")"
  appdir="$work/TMPlayer.AppDir"
  mkdir -p "$appdir/usr/lib"
  cp -a "$stage" "$appdir/usr/lib/tmplayer"
  cp -a "$share" "$appdir/usr/share"
  install -m755 "$here/AppRun" "$appdir/AppRun"
  cp "$share/applications/$id.desktop" "$appdir/$id.desktop"
  cp "$icons/hicolor/256x256.png" "$appdir/$id.png"
  ln -s "$id.png" "$appdir/.DirIcon"
  # appimagetool runs as an AppImage itself; extracting it first works without FUSE (CI, containers).
  # It writes the .zsync into the directory it runs in, not beside the AppImage, so it runs in $out.
  out_abs="$(cd "$out" && pwd)"
  appdir_abs="$(cd "$appdir" && pwd)"
  # A release follows GitHub's "latest", which never names a pre-release. A test version
  # (x.y.z-beta.N, or any other suffix) follows "latest-all", the newest release or pre-release:
  # under "latest" AppImageUpdate would "update" it back to the older release before it, since
  # zsync compares blocks, not versions.
  channel="latest"
  case "$version" in *-*) channel="latest-all" ;; esac
  (cd "$out_abs" && ARCH=x86_64 APPIMAGE_EXTRACT_AND_RUN=1 "$tool" --no-appstream --comp zstd \
    --updateinformation "gh-releases-zsync|dracu-lah|TMPlayer|$channel|TMPlayer-*-x86_64.AppImage.zsync" \
    --mksquashfs-opt -Xcompression-level --mksquashfs-opt 22 --mksquashfs-opt -b --mksquashfs-opt 1M \
    "$appdir_abs" "$out_abs/TMPlayer-$version-x86_64.AppImage")
  echo "built $out/TMPlayer-$version-x86_64.AppImage"
  if [ -f "$out/TMPlayer-$version-x86_64.AppImage.zsync" ]; then
    echo "built $out/TMPlayer-$version-x86_64.AppImage.zsync"
  else
    echo "no zsyncmake, so no .zsync: delta updates need it next to the AppImage" >&2
  fi
fi

ls -la "$out"
