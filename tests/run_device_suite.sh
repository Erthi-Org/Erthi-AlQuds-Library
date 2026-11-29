#!/usr/bin/env bash
set -euo pipefail

gradle_log=$(mktemp)
trap 'rm -f "$gradle_log"' EXIT
for attempt in 1 2 3; do
    if ./gradlew --no-daemon connectedDebugAndroidTest 2>&1 | tee "$gradle_log"; then
        exit 0
    else
        gradle_status=$?
    fi
    if [[ "$attempt" -eq 3 ]] || ! grep -Fq 'Received status code 429' "$gradle_log"; then
        break
    fi
    sleep "$((15 * attempt))"
done

adb logcat -b all -d -t 6500 > android-device-failure.log || true
python3 - <<'PYTHON' || true
from pathlib import Path
import xml.etree.ElementTree as ET

for report in Path('app/build/outputs/androidTest-results/connected').rglob('TEST-*.xml'):
    for case in ET.parse(report).iter('testcase'):
        failure = case.find('failure')
        if failure is not None:
            print(case.get('classname'), case.get('name'), flush=True)
            print(failure.text or failure.get('message'), flush=True)
PYTHON
grep -E "AlQudsExitTest|Fatal signal|FATAL EXCEPTION|Abort message|DEBUG .*#[0-9]+|am_crash|am_kill|has died|TestRunner: (failed|started: cancelAndConfirmedExit)" android-device-failure.log | tail -n 120 || true
exit "$gradle_status"
