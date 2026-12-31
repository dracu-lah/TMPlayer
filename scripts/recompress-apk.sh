#!/usr/bin/env bash
# Deflates a signed release APK again with Zopfli, aligns it and signs it again with the release
# key. Lossless: every entry unpacks to the same bytes and stored entries stay stored; only the
# download is smaller (about 1.2 MB of the universal APK, 2026-12-31). Takes some minutes.
#
#   scripts/recompress-apk.sh <apk>
#
# The APK is replaced only when every step passed. The key is the one the build signed with:
# keystore.properties at the repository root (KEYSTORE_PROPERTIES overrides). Passwords reach
# apksigner through its environment, never its command line, and nothing prints them. The gates
# (verify-apk-signer.sh, check-16kb.sh, method sizes, baseline profile) run on the result.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
apk="${1:-}"
[ -s "$apk" ] || { echo "usage: $0 <apk>" >&2; exit 2; }
props="${KEYSTORE_PROPERTIES:-$root/keystore.properties}"
[ -s "$props" ] || { echo "$props is missing, so the APK could not be signed again" >&2; exit 1; }
# Read as Gradle read it when the build signed: spaces around "=", backslash escapes.
prop() { python3 -I "$root/scripts/read-property.py" "$props" "$1"; }

# find_tool <name>: the newest build-tools copy of an Android SDK tool, or nothing.
find_tool() {
  local name="$1" sdk
  local -a sdks=("${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}")
  [ -f "$root/local.properties" ] && sdks+=("$(sed -n 's/^sdk\.dir=//p' "$root/local.properties")")
  sdks+=("$HOME/Android/Sdk")
  for sdk in "${sdks[@]}"; do
    [ -n "$sdk" ] && [ -d "$sdk/build-tools" ] || continue
    find "$sdk/build-tools" -maxdepth 2 -name "$name" -type f 2>/dev/null | sort -rV | sed -n 1p | grep . && return 0
  done
  command -v "$name" 2>/dev/null || true
}
zipalign="${ZIPALIGN:-$(find_tool zipalign)}"
apksigner="${APKSIGNER:-$(find_tool apksigner)}"
[ -n "$zipalign" ] && [ -n "$apksigner" ] || { echo "zipalign or apksigner not found: install Android build-tools" >&2; exit 1; }

store="$(prop storeFile)"
case "$store" in /*) ;; *) store="$root/$store" ;; esac

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
"$zipalign" -f -P 16 -z 4 "$apk" "$work/aligned.apk"
TM_STORE_PASSWORD="$(prop storePassword)" TM_KEY_PASSWORD="$(prop keyPassword)" \
  "$apksigner" sign --ks "$store" --ks-key-alias "$(prop keyAlias)" \
  --ks-pass env:TM_STORE_PASSWORD --key-pass env:TM_KEY_PASSWORD \
  --v1-signer-name CERT \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled false --v4-signing-enabled false \
  --out "$work/signed.apk" "$work/aligned.apk"
# The v1 signature's file names, which apksigner would otherwise take from the key alias.
entries="$(unzip -Z1 "$work/signed.apk")"
for f in META-INF/CERT.SF META-INF/CERT.RSA; do
  grep -qx "$f" <<<"$entries" || { echo "the signed APK has no $f" >&2; exit 1; }
done
before="$(wc -c < "$apk")"
mv "$work/signed.apk" "$apk"
echo "Recompressed $apk: $before to $(wc -c < "$apk") bytes"
