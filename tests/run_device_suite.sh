#!/usr/bin/env bash
set -eu

if gradle --no-daemon connectedDebugAndroidTest; then
    exit 0
else
    gradle_status=$?
fi

adb logcat -d -t 3500 -s AndroidRuntime ActivityManager TestRunner > android-device-failure.log || true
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
tail -n 250 android-device-failure.log
exit "$gradle_status"
