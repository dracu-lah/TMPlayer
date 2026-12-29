#!/usr/bin/env bash
# tv-install.sh SERIAL APK: install a build for measuring, with its code compiled, and prove it.
#
# `adb install -r` on Android 9 compiles with an empty profile and still says
# status=speed-profile, so the status proves nothing. This compiles the app once with no profile,
# notes the size of its odex, installs again with the APK's own dex metadata (.dm) and fails
# unless the odex grew. Installs only: no uninstall, no data cleared.
#
# tv-install.sh --no-profile SERIAL APK installs the APK alone and leaves it uncompiled, as a viewer's
# update on Android 10 and 11 or a sideload is. State both figures with any television measurement.
#
# tv-install.sh --check SERIAL installs nothing: it prints the dexopt line and the sizes of
# base.odex and base.vdex of PKG, and fails unless the odex is the larger (compiled: 58 against
# 17 MB; not compiled: 0.4 against 19 MB). For a measuring script, before its first number.
#
# ADB names the adb to use, PKG the package (else read with aapt2), TV_WARMUP the seconds the app
# runs before the fallback compile (20).
set -euo pipefail

die() { echo "tv-install: $*" >&2; exit 1; }

check=
plain=
if [ "${1:-}" = --check ]; then check=1; shift; fi
if [ "${1:-}" = --no-profile ]; then plain=1; shift; fi
if [ -n "$check" ]; then
	[ $# -eq 1 ] && [ -n "${PKG:-}" ] || { echo "usage: PKG=name tv-install.sh --check SERIAL" >&2; exit 2; }
else
	[ $# -eq 2 ] || { echo "usage: tv-install.sh [--no-profile] SERIAL APK | --check SERIAL" >&2; exit 2; }
fi
serial=$1
apk=${2:-}
[ -n "$check" ] || [ -f "$apk" ] || die "no APK at $apk"
adb=${ADB:-adb}
a() { "$adb" -s "$serial" shell "$@" </dev/null | tr -d '\r'; }

pkg=${PKG:-}
if [ -z "$pkg" ]; then
	aapt2=$(ls "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1 || true)
	[ -n "$aapt2" ] || die "no aapt2 to read the package name: set PKG"
	pkg=$("$aapt2" dump packagename "$apk")
fi
[[ $pkg =~ ^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$ ]] || die "bad package name: $pkg"

state() { a dumpsys package "$pkg" | awk '/Dexopt state:/{on=1} on && /status=/{print; exit}' | sed 's/^ *//'; }

# oat_size odex|vdex: the size in bytes of that file of the installed package.
oat_size() {
	local path isa size
	path=$(a pm path "$pkg" | sed -n 's/^package://p' | head -1)
	[[ $path == /*/base.apk ]] || die "cannot find the installed $pkg"
	isa=$(state | sed -n 's/^\([a-z0-9_]*\):.*/\1/p')
	[ -n "$isa" ] || die "dumpsys shows no dexopt state for $pkg"
	size=$(a stat -c %s "${path%/base.apk}/oat/$isa/base.$1" 2>/dev/null || true)
	[[ $size =~ ^[0-9]{1,18}$ ]] || die "cannot read the size of the $1, so compiled code cannot be proven"
	echo "$size"
}

if [ -n "$check" ]; then
	odex=$(oat_size odex)
	vdex=$(oat_size vdex)
	echo "$(state)"
	echo "odex $odex bytes, vdex $vdex bytes"
	[ "$odex" -gt "$vdex" ] || die "not compiled: install with scripts/perf/tv-install.sh"
	exit 0
fi

install_plain() {
	local out
	out=$("$adb" -s "$serial" install -r "$1" 2>&1) || die "install failed: $out"
	grep -q Success <<<"$out" || die "install failed: $out"
}

if [ -n "$plain" ]; then
	install_plain "$apk"
	a cmd package compile --reset "$pkg" >/dev/null 2>&1 || true
	a cmd package compile -m verify -f "$pkg" >/dev/null
	echo "$(state)"
	echo "odex $(oat_size odex) bytes, vdex $(oat_size vdex) bytes: installed with no profile"
	exit 0
fi

sdk=$(a getprop ro.build.version.sdk)
[[ $sdk =~ ^[0-9]+$ ]] || die "cannot read the device's Android version"
[ "$sdk" -ge 28 ] || die "Android $sdk has no dex metadata: Android 9 or later only"
dm=assets/updates/base-28.dm
[ "$sdk" -lt 31 ] || dm=assets/updates/base.dm

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cp "$apk" "$work/base.apk"
unzip -p "$apk" "$dm" >"$work/base.dm" 2>/dev/null && [ -s "$work/base.dm" ] || die "the APK holds no $dm"

# The yardstick: the same build compiled with an empty profile. A television that lets only the
# system clear a profile (Mi TV, Android 9: SecurityException) gives one with no compiled code instead.
install_plain "$work/base.apk"
if a cmd package compile --reset "$pkg" >/dev/null 2>&1; then
	a cmd package compile -m speed-profile -f "$pkg" >/dev/null
else
	echo "the profile cannot be cleared here, measuring against no compiled code"
	a cmd package compile -m verify -f "$pkg" >/dev/null
fi
empty=$(oat_size odex)

if out=$("$adb" -s "$serial" install-multiple -r "$work/base.apk" "$work/base.dm" 2>&1) && grep -q Success <<<"$out"; then
	echo "installed with its dex metadata"
else
	echo "dex metadata refused, compiling from a run instead: $(tail -1 <<<"$out")"
	install_plain "$work/base.apk"
	a am start -W -n "$pkg/com.tmplayer.MainActivity" >/dev/null
	sleep "${TV_WARMUP:-20}"
	a am force-stop "$pkg"
	a cmd package compile -m speed-profile -f "$pkg" >/dev/null
fi

compiled=$(oat_size odex)
echo "$(state)"
echo "odex $compiled bytes ($empty with no profile)"
[ "$compiled" -gt "$empty" ] || die "the odex is no larger than with no profile: nothing was compiled"
