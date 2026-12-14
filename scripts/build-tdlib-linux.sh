#!/usr/bin/env bash
# Builds TDLib's JNI library, libtdjsonjava.so, for the desktop Linux build so that it runs on
# glibc 2.35 (Ubuntu 22.04, Pop!_OS 22.04, Mint 21; issue #30).
#
# The library that came inside tdl-coroutines-jvm-15.0.0.jar (linux/x64/libtdjsonjava.so) was
# built on Ubuntu 24.04 with GCC 13: it asked for glibc 2.38 through one symbol (__isoc23_strtol,
# the C23 alias the 2.38 headers pick) and for GLIBCXX_3.4.32 / CXXABI_1.3.9 from the system's
# libstdc++. Ubuntu 22.04 has glibc 2.35 and GLIBCXX up to 3.4.30, so sign in never started there.
# From 16.0.0 upstream builds on Ubuntu 22.04 (its #165; the 17.0.0 jar's library needs GLIBC_2.34
# and GLIBCXX_3.4.29), but this build is kept: it is reproducible, smoke tested, and needs no
# GLIBCXX_ from the system at all.
#
# This script builds the same library from the same source on an Ubuntu 22.04 base, with the C++
# runtime linked in statically:
#   - Source: tdl-coroutines 18.0.0 pins its `td` submodule to g000sha256/TDLib at the commit below
#     (TDLib 1.8.70). The jar's library carries the same commit hash and version string, so the
#     TL schema the Kotlin API was generated from is exactly the one built here. The archive is
#     fetched from GitHub's permanent address for that commit and checked against its SHA-256.
#   - Steps: the ones tdl-coroutines' "Build JVM Linux x64" job runs (see
#     natives/tdlib-linux/build-in-container.sh for the two deliberate differences).
#   - Toolchain: natives/tdlib-linux/Containerfile, a digest-pinned ubuntu:22.04 with packages from
#     a dated Ubuntu snapshot.
#   - Dependencies: like the jar's library it links OpenSSL 3 (libssl.so.3, libcrypto.so.3) and zlib
#     (libz.so.1) dynamically, so the system's security updates still apply.
#
# The result goes outside the repository, to ~/.cache/tmplayer-natives/tdlib/libtdjsonjava.so
# (override with TMPLAYER_NATIVES), then check-floor.sh and the smoke test run on it. The download
# and the container images are kept, so a second run only rebuilds.
#
# Usage: scripts/build-tdlib-linux.sh [--no-smoke] [--patch-streaming|--no-patch-streaming]
#   --patch-streaming     apply natives/tdlib-linux/streaming-fast-start.patch (512 KiB streaming
#                         parts on >= 8 MiB downloads and 0 ms initial stagger on priority-32 streams)
#   --no-patch-streaming  build unmodified upstream TDLib 1.8.70
#   JOBS=n                parallel compile jobs, default 4, at most 6 (the machine is shared; each
#                         TDLib job can take 2 to 3 GB of memory)
# Needs podman (rootless is fine). Took 14 minutes on 6 jobs (12 threads, 2026-11-18).
set -euo pipefail

smoke=true
patch_streaming=false
for arg in "$@"; do
	case "$arg" in
	--no-smoke)
		smoke=false
		;;
	--patch-streaming)
		patch_streaming=true
		;;
	--no-patch-streaming)
		patch_streaming=false
		;;
	*)
		echo "unknown argument: $arg" >&2
		echo "usage: $0 [--no-smoke] [--patch-streaming|--no-patch-streaming]" >&2
		exit 2
		;;
	esac
done

TDL_VERSION="18.0.0"
TD_COMMIT="23383aef218a3123f02b744bfa91bde21056a814"
TD_VERSION="1.8.70"
TD_URL="https://github.com/g000sha256/TDLib/archive/$TD_COMMIT.tar.gz"
TD_SHA256="73ee798edef93cd4aaa2e10fad5a60404196d6e2c022b7ef98f3d62280d19609"

root=$(CDPATH='' cd -- "$(dirname -- "$0")/.." && pwd)
here="$root/natives/tdlib-linux"
natives="${TMPLAYER_NATIVES:-$HOME/.cache/tmplayer-natives}"
out="$natives/tdlib"
downloads="$out/downloads"
jobs="${JOBS:-4}"

case "$jobs" in
'' | *[!0-9]*)
	echo "JOBS must be a number, got '$jobs'" >&2
	exit 1
	;;
esac
if [ "$jobs" -lt 1 ] || [ "$jobs" -gt 6 ]; then
	echo "JOBS must be 1 to 6, got $jobs" >&2
	exit 1
fi

# A tdl-coroutines bump means another TDLib commit, so this library would answer a different
# schema than the Kotlin API expects and the first request would fail.
used="$(sed -n 's/^tdl = "\(.*\)"$/\1/p' "$root/gradle/libs.versions.toml")"
if [ "$used" != "$TDL_VERSION" ]; then
	echo "tdl-coroutines is $used in libs.versions.toml, but this script builds TDLib for $TDL_VERSION." >&2
	echo "Read the td submodule commit of the new tag on github.com/g000sha256/tdl-coroutines and update the pins." >&2
	exit 1
fi

command -v podman >/dev/null || {
	echo "podman is needed (docker is not supported here)" >&2
	exit 1
}

mkdir -p "$downloads"
tarball="$downloads/td-$TD_COMMIT.tar.gz"
default_tarball="$HOME/.cache/tmplayer-natives/tdlib/downloads/td-$TD_COMMIT.tar.gz"
if [ ! -f "$tarball" ] && [ -f "$default_tarball" ]; then
	cp "$default_tarball" "$tarball"
fi
if [ ! -f "$tarball" ]; then
	curl -fL --retry 3 -o "$tarball.part" "$TD_URL"
	mv "$tarball.part" "$tarball"
fi
actual="$(sha256sum "$tarball" | cut -d' ' -f1)"
if [ "$actual" != "$TD_SHA256" ]; then
	echo "SHA-256 mismatch for $tarball" >&2
	echo "  expected $TD_SHA256" >&2
	echo "  got      $actual" >&2
	exit 1
fi

input_dir="$downloads"
patch_tmp=""
cleanup() {
	if [ -n "$patch_tmp" ] && [ -d "$patch_tmp" ]; then
		rm -rf "$patch_tmp"
	fi
}
trap cleanup EXIT

if $patch_streaming; then
	patch_file="$here/streaming-fast-start.patch"
	[ -f "$patch_file" ] || {
		echo "missing patch file: $patch_file" >&2
		exit 1
	}
	patch_tmp="$(mktemp -d)"
	tar -xzf "$tarball" -C "$patch_tmp"
	if command -v git >/dev/null; then
		git -C "$patch_tmp/TDLib-$TD_COMMIT" apply "$patch_file"
	elif command -v patch >/dev/null; then
		patch -d "$patch_tmp/TDLib-$TD_COMMIT" -p1 <"$patch_file"
	else
		echo "git or patch is needed to apply $patch_file" >&2
		exit 1
	fi
	mkdir -p "$patch_tmp/in"
	tar -czf "$patch_tmp/in/td-$TD_COMMIT.tar.gz" -C "$patch_tmp" "TDLib-$TD_COMMIT"
	rm -rf "$patch_tmp/TDLib-$TD_COMMIT"
	input_dir="$patch_tmp/in"
fi

image="localhost/tmplayer-tdlib-linux-build"
podman build --target build -t "$image" -f "$here/Containerfile" "$here"

start=$(date +%s)
rm -f "$out/libtdjsonjava.so"
podman run --rm \
	--security-opt label=disable \
	-v "$input_dir:/in:ro" \
	-v "$out:/out" \
	"$image" \
	build-in-container.sh "/in/td-$TD_COMMIT.tar.gz" "$TD_COMMIT" "$jobs" /out
end=$(date +%s)

lib="$out/libtdjsonjava.so"
[ -s "$lib" ] || {
	echo "the build left no $lib" >&2
	exit 1
}
echo "Built $lib in $(((end - start) / 60)) min"
sha256sum "$lib"

"$here/check-floor.sh" "$lib"

if $smoke; then
	"$here/smoke-test.sh" "$lib" "$TD_VERSION" "$TD_COMMIT"
fi
