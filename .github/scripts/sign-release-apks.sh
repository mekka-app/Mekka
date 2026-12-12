#!/usr/bin/env bash
# Sign the two Mekka release variants. Never enable shell tracing in this script.
set -euo pipefail

if [[ $# != 3 || ! $1 =~ ^r[1-9][0-9]*$ ]]; then
    echo "Usage: $0 r<positive-number> <unsigned-apk-directory> <output-directory>" >&2
    exit 1
fi
tag=$1
if (( ${#tag} > 11 || ${tag#r} > 2100000000 )); then
    echo 'Release tag is outside the supported Android version range.' >&2
    exit 1
fi
brand=Mekka
if (( ${tag#r} >= 3 )); then brand=Mekuri; fi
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
aapt="$ANDROID_HOME/build-tools/$build_tools/aapt"
[[ -x $zipalign && -x $apksigner && -x $aapt ]] || {
    echo "::error::Android build tools are missing from $build_tools (aapt=$([[ -x $aapt ]] && echo yes || echo no), apksigner=$([[ -x $apksigner ]] && echo yes || echo no), zipalign=$([[ -x $zipalign ]] && echo yes || echo no))." >&2
    exit 1
}

umask 077
tmp=$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/mekka-sign.XXXXXXXX")
trap 'rm -rf "$tmp"' EXIT
printf '%s' "$MEKKA_KEYSTORE_BASE64" | base64 --decode > "$tmp/release.jks"
mkdir -p "$output"

stage="initializing verification"
trap 'echo "::error::Release packaging failed while $stage" >&2' ERR
certificate=""
for abi in arm64-v8a universal; do
    unsigned="$input/app-$abi-release-unsigned.apk"
    [[ -f $unsigned ]] || { echo "Missing APK: $unsigned" >&2; exit 1; }
    stage="aligning $abi"
    "$zipalign" -P 16 -f 4 "$unsigned" "$tmp/$abi-aligned.apk"
    stage="signing $abi"
    "$apksigner" sign --ks "$tmp/release.jks" --ks-key-alias "$MEKKA_KEY_ALIAS" \
        --ks-pass env:MEKKA_KEYSTORE_PASSWORD --key-pass env:MEKKA_KEY_PASSWORD \
        --out "$output/$brand-$abi-$tag.apk" "$tmp/$abi-aligned.apk"
    stage="checking alignment for $abi"
    "$zipalign" -c -P 16 4 "$output/$brand-$abi-$tag.apk"
    stage="verifying signature for $abi"
    verification=$("$apksigner" verify --verbose --print-certs "$output/$brand-$abi-$tag.apk")
    printf '%s\n' "$verification"
    stage="checking certificate for $abi"
    fingerprint=$(printf '%s\n' "$verification" | sed -n 's/^.*Signer.*certificate SHA-256 digest: //p')
    [[ -n $fingerprint ]] || { echo 'Could not read signing certificate.' >&2; exit 1; }
    if [[ -n $certificate && $certificate != "$fingerprint" ]]; then
        echo 'APK signing certificates do not match.' >&2
        exit 1
    fi
    certificate=$fingerprint
    stage="reading Android package metadata for $abi"
    badging=$("$aapt" dump badging "$output/$brand-$abi-$tag.apk")
    package_line=${badging%%$'\n'*}
    stage="checking Android package metadata for $abi: $package_line"
    [[ $package_line == "package: name='app.mekka' versionCode='${tag#r}' "* ]] || {
        echo "Unexpected package identity/version: $package_line" >&2
        exit 1
    }
done
stage="checking native ABIs"
python3 "$(dirname "$0")/verify-apk-contents.py" "$tag" "$output"
