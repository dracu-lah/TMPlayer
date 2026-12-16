#!/usr/bin/env bash
# Builds xwayland-satellite (MPL-2.0) for the Linux desktop packages in an Ubuntu 22.04 container
# with podman, so it needs no newer glibc than the floor the downloads promise (2.35).
#
#   scripts/build-xwayland-satellite-linux.sh [output dir]    default ~/.cache/tmplayer-natives/satellite
#
# The output holds xwayland-satellite and the four libxcb helper libraries it loads that a stock
# install may lack (RUNPATH $ORIGIN), plus LICENSE and SOURCE.txt. desktop/packaging/linux/package.sh
# copies it to lib/satellite when SATELLITE_DIR points here. The app starts it only on a fractional
# output scale under sway and kin (desktop/.../os/XwaylandSatellite.kt).
set -euo pipefail

out="${1:-$HOME/.cache/tmplayer-natives/satellite}"
repo="https://github.com/Supreeeme/xwayland-satellite"
tag="v0.8.3"
commit="b83eab900644e4c7c77982ce3d44cb490f0c5e1d"   # what the tag v0.8.3 points at
rust="1.88.0"                                       # the crate's rust-version
rustup="1.28.2"                                     # rustup-init, pinned with its sha256 below
rustup_sha_x86_64="20a06e644b0d9bd2fbdbfd52d42540bdde820ea7df86e92e533c073da0cdd43c"
rustup_sha_aarch64="e3853c5a252fca15252d07cb23a1bdd9377a8c6f3efa01531109281ae47f841c"
image="docker.io/library/ubuntu:22.04"

mkdir -p "$out"
podman run --rm --security-opt label=disable -v "$out:/out" "$image" bash -euo pipefail -c "
  export DEBIAN_FRONTEND=noninteractive
  apt-get update -qq
  apt-get install -y -qq --no-install-recommends ca-certificates curl git build-essential pkg-config patchelf \
    clang libxcb1-dev libxcb-cursor-dev libxcb-render-util0-dev libxcb-image0-dev libxcb-util-dev libxcb-xfixes0-dev libxcb-composite0-dev
  case \"\$(uname -m)\" in
    x86_64) arch=x86_64; sum=$rustup_sha_x86_64 ;;
    aarch64) arch=aarch64; sum=$rustup_sha_aarch64 ;;
    *) echo \"unsupported arch\" >&2; exit 1 ;;
  esac
  curl -sSfo /tmp/rustup-init https://static.rust-lang.org/rustup/archive/$rustup/\$arch-unknown-linux-gnu/rustup-init
  echo \"\$sum  /tmp/rustup-init\" | sha256sum -c -
  chmod +x /tmp/rustup-init
  /tmp/rustup-init -y --profile minimal --default-toolchain $rust
  . \$HOME/.cargo/env
  git clone -q $repo /src && cd /src && git checkout -q $commit
  [ \"\$(git describe --tags --exact-match 2>/dev/null || echo $tag)\" = $tag ]
  cargo build --release --locked
  install -m755 target/release/xwayland-satellite /out/xwayland-satellite
  for lib in libxcb-cursor.so.0 libxcb-render-util.so.0 libxcb-image.so.0 libxcb-util.so.1; do
    cp -L \"\$(ldconfig -p | awk -v l=\$lib '\$1==l {print \$NF; exit}')\" /out/\$lib
  done
  patchelf --set-rpath '\\\$ORIGIN' /out/xwayland-satellite
  for lib in /out/libxcb-*.so.*; do patchelf --set-rpath '\\\$ORIGIN' \"\$lib\"; done
  cp LICENSE /out/LICENSE
  echo \"xwayland-satellite $tag ($commit), MPL-2.0. Source: $repo/tree/$tag\" > /out/SOURCE.txt
"
echo "done: $out"
