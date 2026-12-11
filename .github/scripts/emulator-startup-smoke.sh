#!/usr/bin/env bash
# Basic emulator smoke test; it is not a substitute for real-device performance tests.
set -euo pipefail
package=app.mekka.dev
activity=eu.kanade.tachiyomi.ui.main.MainActivity
apk=app/build/outputs/apk/debug/app-x86_64-debug.apk
[[ -f $apk ]] || { echo "Missing $apk" >&2; exit 1; }
adb install -r "$apk"
adb logcat -c
for launch in 1 2; do
    adb shell am force-stop "$package"
    echo "Cold launch $launch:"
    output=$(timeout 90s adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$package/$activity")
    printf '%s\n' "$output"
    grep -q 'Status: ok' <<< "$output"
    sleep 8
    adb shell pidof "$package" >/dev/null || { echo 'App is not running after launch.' >&2; exit 1; }
    adb shell dumpsys activity activities | grep -F "$package/" >/dev/null || {
        echo 'App activity is not present after launch.' >&2; exit 1;
    }
    frames=$(adb shell dumpsys gfxinfo "$package" | tr -d '\r' | sed -n 's/^[[:space:]]*Total frames rendered: //p' | head -1)
    [[ $frames =~ ^[0-9]+$ && $frames -gt 0 ]] || { echo "No rendered frames detected: $frames" >&2; exit 1; }
    echo "Rendered frames: $frames"
done
if adb logcat -d -v brief AndroidRuntime:E '*:S' | grep -F "Process: $package,"; then
    echo 'Fatal app exception found in logcat.' >&2
    exit 1
fi
