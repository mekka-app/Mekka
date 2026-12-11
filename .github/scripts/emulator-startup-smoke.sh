#!/usr/bin/env bash
# Basic emulator smoke test; it is not a substitute for real-device performance tests.
set -euo pipefail
stage='initialization'
diagnostics() {
    local status=$?
    if (( status != 0 )); then
        echo "::error::Emulator startup smoke failed during $stage (exit $status)."
        local details=${output:-}
        details=${details//'%'/'%25'}
        details=${details//$'\r'/'%0D'}
        details=${details//$'\n'/'%0A'}
        [[ -z $details ]] || echo "::error::Activity manager output: $details"
        local logs
        logs=$(adb logcat -d -v brief AndroidRuntime:E '*:S' 2>/dev/null | tail -40 || true)
        logs=${logs//'%'/'%25'}
        logs=${logs//$'\n'/'%0A'}
        [[ -z $logs ]] || echo "::error::AndroidRuntime log: $logs"
    fi
}
trap diagnostics EXIT
package=app.mekka.dev
activity=eu.kanade.tachiyomi.ui.main.MainActivity
apk=app/build/outputs/apk/debug/app-x86_64-debug.apk
stage='finding the APK'
[[ -f $apk ]] || { echo "Missing $apk" >&2; exit 1; }
stage='installing the APK'
adb install -r "$apk"
adb logcat -c
for launch in 1 2; do
    adb shell am force-stop "$package"
    echo "Cold launch $launch:"
    stage="launch $launch"
    output=$(timeout 90s adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$package/$activity")
    printf '%s\n' "$output"
    stage="checking launch $launch status"
    # Android's own launch wait can time out on a slow emulator; require actual
    # process, activity and rendered-frame checks below even in that case.
    grep -Eq 'Status: (ok|timeout)' <<< "$output"
    sleep 8
    stage="checking launch $launch process"
    adb shell pidof "$package" >/dev/null || { echo 'App is not running after launch.' >&2; exit 1; }
    stage="checking launch $launch activity"
    adb shell dumpsys activity activities | grep -F "$package/" >/dev/null || {
        echo 'App activity is not present after launch.' >&2; exit 1;
    }
    stage="checking launch $launch rendered frames"
    frames=0
    for attempt in {1..25}; do
        frames=$(adb shell dumpsys gfxinfo "$package" | tr -d '\r' | sed -n 's/^[[:space:]]*Total frames rendered: //p' | head -1)
        if [[ $frames =~ ^[0-9]+$ && $frames -gt 0 ]]; then break; fi
        sleep 2
    done
    [[ $frames =~ ^[0-9]+$ && $frames -gt 0 ]] || { echo "No rendered frames detected: $frames" >&2; exit 1; }
    adb shell pidof "$package" >/dev/null || { echo 'App exited before rendering.' >&2; exit 1; }
    echo "Rendered frames: $frames"
done
stage='checking crash logs'
if adb logcat -d -v brief AndroidRuntime:E '*:S' | grep -F "Process: $package,"; then
    echo 'Fatal app exception found in logcat.' >&2
    exit 1
fi
