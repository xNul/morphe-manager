#!/usr/bin/env bash
# Installs a debug build on a device, launches it and walks a list of steps, failing on any crash.
#
# Usage: smoke_test.sh <apk> <output dir> [step ...]
#   A step is "tap:<text>" (taps the first element whose text or content description is <text>),
#   "see:<text>" (fails unless such an element is on screen) or "back".
#   A screenshot is saved after launch and after every step.
#
# The device is whatever adb talks to: set ANDROID_SERIAL to choose one.
set -euo pipefail

APK="$1"
OUT="$2"
shift 2

PACKAGE="app.morphe.manager.debug"
ACTIVITY="app.morphe.manager.MainActivity"
SETTLE_SECONDS="${SMOKE_SETTLE_SECONDS:-4}"
WAIT_SECONDS="${SMOKE_WAIT_SECONDS:-20}"

mkdir -p "$OUT"
shot=0

fail() {
    echo "FAIL: $*" >&2
    adb logcat -d -b crash > "$OUT/crash.log" 2>/dev/null || true
    adb logcat -d > "$OUT/logcat.log" 2>/dev/null || true
    exit 1
}

screenshot() {
    shot=$((shot + 1))
    local name
    name=$(printf '%02d-%s.png' "$shot" "$(echo "$1" | tr -c 'A-Za-z0-9' '-' | sed 's/-*$//')")
    adb exec-out screencap -p > "$OUT/$name"
}

assert_alive() {
    adb shell pidof "$PACKAGE" > /dev/null || fail "$PACKAGE is not running after: $1"
    if adb logcat -d -b crash | grep -q "Process: $PACKAGE"; then
        fail "$PACKAGE crashed during: $1"
    fi
}

# Prints the center "x y" of the first element whose text or content description is $1.
find_element() {
    adb shell uiautomator dump /sdcard/smoke_ui.xml > /dev/null
    adb exec-out cat /sdcard/smoke_ui.xml | python3 -c '
import re, sys, xml.etree.ElementTree as ET
wanted = sys.argv[1]
for node in ET.parse(sys.stdin).iter("node"):
    if wanted in (node.get("text"), node.get("content-desc")):
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
' "$1"
}

# Waits up to WAIT_SECONDS for an element, printing its center.
wait_for_element() {
    local deadline=$((SECONDS + WAIT_SECONDS)) found
    while (( SECONDS < deadline )); do
        found=$(find_element "$1" || true)
        if [[ -n "$found" ]]; then echo "$found"; return 0; fi
        sleep 1
    done
    return 1
}

echo "Installing $APK"
adb install -r "$APK" > /dev/null || fail "install"
adb logcat -c
# Not every device lets a shell clear the crash buffer; later checks only look for this package
adb logcat -c -b crash 2> /dev/null || true

echo "Launching $PACKAGE"
adb shell am start -W -n "$PACKAGE/$ACTIVITY" > /dev/null || fail "launch"
sleep "$SETTLE_SECONDS"
assert_alive "launch"
screenshot "launch"

for step in "$@"; do
    echo "Step: $step"
    case "$step" in
        tap:*)
            point=$(wait_for_element "${step#tap:}") || fail "nothing on screen reads '${step#tap:}'"
            # shellcheck disable=SC2086
            adb shell input tap $point
            ;;
        see:*)
            wait_for_element "${step#see:}" > /dev/null || fail "nothing on screen reads '${step#see:}'"
            ;;
        back)
            adb shell input keyevent KEYCODE_BACK
            ;;
        *)
            fail "unknown step '$step'"
            ;;
    esac
    sleep "$SETTLE_SECONDS"
    assert_alive "$step"
    screenshot "$step"
done

echo "PASS: $PACKAGE ran through launch and $# step(s); screenshots in $OUT"
