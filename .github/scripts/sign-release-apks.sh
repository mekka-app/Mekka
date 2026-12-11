#!/usr/bin/env bash
# Sign the two Mekka release variants. Never enable shell tracing in this script.
set -euo pipefail

if [[ $# != 3 || ! $1 =~ ^r[1-9][0-9]*$ ]]; then
    echo "Usage: $0 r<positive-number> <unsigned-apk-directory> <output-directory>" >&2
    exit 1
fi
tag=$1
input=$2
output=$3
: "${ANDROID_HOME:?ANDROID_HOME must point to the Android SDK}"
: "${MEKKA_KEYSTORE_BASE64:?Mekka keystore is missing}"
: "${MEKKA_KEYSTORE_PASSWORD:?Mekka keystore password is missing}"
: "${MEKKA_KEY_ALIAS:?Mekka key alias is missing}"
: "${MEKKA_KEY_PASSWORD:?Mekka key password is missing}"

build_tools=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d -printf '%f\n' | sort -V | tail -1)
zipalign="$ANDROID_HOME/build-tools/$build_tools/zipalign"
apksigner="$ANDROID_HOME/build-tools/$build_tools/apksigner"
[[ -x $zipalign && -x $apksigner ]] || { echo 'Android build tools are missing.' >&2; exit 1; }

umask 077
tmp=$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/mekka-sign.XXXXXXXX")
trap 'rm -rf "$tmp"' EXIT
printf '%s' "$MEKKA_KEYSTORE_BASE64" | base64 --decode > "$tmp/release.jks"
mkdir -p "$output"

for abi in arm64-v8a universal; do
    unsigned="$input/app-$abi-release-unsigned.apk"
    [[ -f $unsigned ]] || { echo "Missing APK: $unsigned" >&2; exit 1; }
    "$zipalign" -P 16 -f 4 "$unsigned" "$tmp/$abi-aligned.apk"
    "$apksigner" sign --ks "$tmp/release.jks" --ks-key-alias "$MEKKA_KEY_ALIAS" \
        --ks-pass env:MEKKA_KEYSTORE_PASSWORD --key-pass env:MEKKA_KEY_PASSWORD \
        --out "$output/Mekka-$abi-$tag.apk" "$tmp/$abi-aligned.apk"
    "$zipalign" -c -P 16 4 "$output/Mekka-$abi-$tag.apk"
    "$apksigner" verify --verbose --print-certs "$output/Mekka-$abi-$tag.apk"
done
