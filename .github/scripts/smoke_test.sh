#!/usr/bin/env bash
# Installs a debug build on a device, launches it and walks a list of steps, failing on any crash.
#
# Usage: smoke_test.sh <apk> <output dir> [step ...]
#   A step is "tap:<text>" (taps the first element whose text or content description is <text>),
#   "see:<text>" (fails unless such an element is on screen), "type:<text>" (types into the field
#   in focus) or "back". An element below the
#   fold is scrolled to, so a step does not depend on the size of the screen.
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
MAX_SCROLLS="${SMOKE_MAX_SCROLLS:-12}"
NETWORK_WAIT_SECONDS="${SMOKE_NETWORK_WAIT_SECONDS:-90}"
# Where the default patch source is fetched from, which the app needs to list anything
NETWORK_HOST="raw.githubusercontent.com"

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
    adb exec-out cat /sdcard/smoke_ui.xml 2> /dev/null | python3 -c '
import re, sys, xml.etree.ElementTree as ET
wanted = sys.argv[1]
for node in ET.parse(sys.stdin).iter("node"):
    if wanted in (node.get("text"), node.get("content-desc")):
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
' "$1" 2> /dev/null
}

# The screen's "width height" in pixels.
screen_size() {
    adb shell wm size | sed -n 's/.*: \([0-9]*\)x\([0-9]*\).*/\1 \2/p' | tail -1
}

# Scrolls the content up by about a third of the screen, from its middle.
scroll_down() {
    local width height
    read -r width height <<< "$(screen_size)"
    adb shell input swipe $((width / 2)) $((height * 3 / 5)) $((width / 2)) $((height / 4)) 400
    sleep 1
}

# Taps the element reading $1. One in the bottom quarter of the screen, where footers and the
# navigation float over the content, is scrolled up first, so the tap lands on it and not on them.
tap_element() {
    local point x y width height
    point=$(wait_for_element "$1") || return 1
    read -r x y <<< "$point"
    read -r width height <<< "$(screen_size)"
    if (( y > height * 3 / 4 )); then
        scroll_down
        point=$(find_element "$1" || true)
        [[ -n "$point" ]] && read -r x y <<< "$point"
    fi
    adb shell input tap "$x" "$y"
}

# Waits up to WAIT_SECONDS for an element, then scrolls down to it, printing its center.
wait_for_element() {
    local deadline=$((SECONDS + WAIT_SECONDS)) found scrolls
    while (( SECONDS < deadline )); do
        found=$(find_element "$1" || true)
        if [[ -n "$found" ]]; then echo "$found"; return 0; fi
        sleep 1
    done
    for (( scrolls = 0; scrolls < MAX_SCROLLS; scrolls++ )); do
        scroll_down
        found=$(find_element "$1" || true)
        if [[ -n "$found" ]]; then echo "$found"; return 0; fi
    done
    return 1
}

# A freshly booted emulator can launch the app before its network is up, leaving the sources
# unloaded for the whole run. ping prints its PING line once the name resolves, whether or not
# the echo itself gets through, which on CI runners it does not, so only that line is read and
# not ping's exit status.
resolves() {
    local reply
    reply=$(adb shell ping -c 1 -W 1 "$NETWORK_HOST" 2>&1 || true)
    grep -q "^PING" <<< "$reply"
}

echo "Waiting for the device to resolve $NETWORK_HOST"
network_deadline=$((SECONDS + NETWORK_WAIT_SECONDS))
until resolves; do
    (( SECONDS < network_deadline )) || fail "the device cannot resolve $NETWORK_HOST"
    sleep 2
done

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
            tap_element "${step#tap:}" || fail "nothing on screen reads '${step#tap:}'"
            ;;
        see:*)
            wait_for_element "${step#see:}" > /dev/null || fail "nothing on screen reads '${step#see:}'"
            ;;
        type:*)
            # input text takes a space as %s
            adb shell input text "$(printf '%s' "${step#type:}" | sed 's/ /%s/g')"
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
