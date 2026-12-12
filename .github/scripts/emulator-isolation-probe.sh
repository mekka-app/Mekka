#!/usr/bin/env bash
# This only tests the debug isolation probe. It is not a test of an extension runtime.
set -euo pipefail
stage='setup'
output=''
diagnostics() {
    local status=$?
    if (( status != 0 )); then
        local details="Isolation probe failed during $stage: $output"
        local logs
        logs=$(adb logcat -d -v brief AndroidRuntime:E IsolationProbe:E '*:S' | tail -80 || true)
        details+=$'\n'$logs
        details=${details//'%'/'%25'}
        details=${details//$'\r'/'%0D'}
        details=${details//$'\n'/'%0A'}
        echo "::error::$details" >&2
    fi
}
trap diagnostics EXIT
stage='installing debug app'
output=$(adb install -r app/build/outputs/apk/debug/app-x86_64-debug.apk 2>&1)
printf '%s\n' "$output"
stage='finding test APK'
mapfile -t test_apks < <(find app/build/outputs/apk/androidTest/debug -maxdepth 1 -type f -name '*.apk')
[[ ${#test_apks[@]} -eq 1 ]] || { echo 'Expected one instrumentation APK.' >&2; exit 1; }
stage='installing test app'
output=$(adb install -r "${test_apks[0]}" 2>&1)
printf '%s\n' "$output"
# Clearing every log buffer can fail on older Android images because some
# buffers are inaccessible to the shell user; it is not required by the test.
stage='instrumentation'
output=$(timeout 120s adb shell am instrument -w -r \
    -e class app.mekuri.isolation.IsolationProbeTest,app.mekuri.extension.packageformat.PrivatePackageStoreAndroidTest,app.mekuri.sandbox.ExtensionProcessAndroidTest \
    app.mekka.dev.test/androidx.test.runner.AndroidJUnitRunner 2>&1)
printf '%s\n' "$output"
grep -Eq 'OK \(4 tests\)' <<< "$output"

# Verify the mode is snapshotted per process and defaults to sandbox. Each
# instrumentation invocation starts a fresh app process after the previous one.
for test in defaultSandboxAndRequestLegacy legacyAfterRestartAndRequestSandbox sandboxAfterRestart; do
    stage="extension mode: $test"
    adb shell am force-stop app.mekka.dev
    output=$(timeout 120s adb shell am instrument -w -r \
        -e class "app.mekuri.extension.mode.ExtensionModeAndroidTest#$test" \
        app.mekka.dev.test/androidx.test.runner.AndroidJUnitRunner 2>&1)
    printf '%s\\n' "$output"
    grep -Eq 'OK \(1 test\)' <<< "$output"
done
