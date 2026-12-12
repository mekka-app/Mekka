#!/usr/bin/env bash
# Keep CI failures readable in GitHub check annotations as well as full logs.
set -euo pipefail
log=$(mktemp "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/mekka-gradle.XXXXXXXX")
trap 'rm -f "$log"' EXIT
if ./gradlew "$@" 2>&1 | tee "$log"; then
    exit 0
fi
# Prioritize the actual Gradle error instead of spending annotation space on task progress.
message=$(sed -n '/^\* What went wrong:/,/^\* Try:/p' "$log" | head -120 | tr '\n' '|' | cut -c1-20000)
if [[ -z "$message" ]]; then
    message=$(tail -80 "$log" | tr '\n' '|' | cut -c1-20000)
fi
message=${message//'%'/'%25'}
echo "::error::Gradle check failed: $message" >&2
exit 1
