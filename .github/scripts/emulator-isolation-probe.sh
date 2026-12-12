#!/usr/bin/env bash
# This only tests the debug isolation probe. It is not a test of an extension runtime.
set -euo pipefail
adb install -r app/build/outputs/apk/debug/app-x86_64-debug.apk
mapfile -t test_apks < <(find app/build/outputs/apk/androidTest/debug -maxdepth 1 -type f -name '*.apk')
[[ ${#test_apks[@]} -eq 1 ]] || { echo '::error::Expected one instrumentation APK.' >&2; exit 1; }
adb install -r "${test_apks[0]}"
adb logcat -c
output=$(timeout 120s adb shell am instrument -w -r \
    -e class app.mekuri.isolation.IsolationProbeTest \
    app.mekka.dev.test/androidx.test.runner.AndroidJUnitRunner 2>&1) || {
    echo '::error::Instrumentation command failed.' >&2
    exit 1
}
printf '%s\n' "$output"
if ! grep -Eq 'OK \(1 test\)' <<< "$output"; then
    message=${output//'%'/'%25'}
    message=${message//$'\r'/'%0D'}
    message=${message//$'\n'/'%0A'}
    echo "::error::Isolation instrumentation failed: $message" >&2
    logs=$(adb logcat -d -v brief AndroidRuntime:E '*:S' | tail -80 || true)
    logs=${logs//'%'/'%25'}
    logs=${logs//$'\r'/'%0D'}
    logs=${logs//$'\n'/'%0A'}
    [[ -z $logs ]] || echo "::error::AndroidRuntime: $logs" >&2
    exit 1
fi
