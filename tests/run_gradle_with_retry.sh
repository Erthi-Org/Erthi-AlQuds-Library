#!/usr/bin/env bash
set -euo pipefail

gradle_log=$(mktemp)
trap 'rm -f "$gradle_log"' EXIT
for attempt in 1 2 3; do
    if ./gradlew "$@" 2>&1 | tee "$gradle_log"; then
        exit 0
    else
        gradle_status=$?
    fi
    if [[ "$attempt" -eq 3 ]] || ! grep -Fq 'Received status code 429' "$gradle_log"; then
        break
    fi
    sleep "$((15 * attempt))"
done

exit "$gradle_status"
