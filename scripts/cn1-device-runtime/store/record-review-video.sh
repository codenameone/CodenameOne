#!/usr/bin/env bash
#
# Records the App Review video of a real computer push, on the iOS simulator.
#
#   scripts/cn1-device-runtime/store/record-review-video.sh [output.mp4]
#
# Needs a person: the device prompts for the pairing code the push prints in
# this terminal, and for Once/Always. Nothing here types or taps for you --
# pairing that answered itself would not be pairing.
#
# The app must already be installed on the simulator; build and install it
# with scripts/run-device-runtime-ios.sh. M2_LOCAL is passed to cn1-push.sh
# (the local Maven repository holding codenameone-core and -parparvm).
#
# The recording shows the simulator screen only, not this terminal.
#
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../../.." && pwd)"
OUT="${1:-$HERE/review-video.mp4}"
BUNDLE_ID=com.codenameone.devruntime
SAMPLE="$ROOT/scripts/cn1-device-runtime/sample-push"

SIM_UDID="${CN1_SIM_UDID:-$(xcrun simctl list devices booted -j | python3 -c '
import json,sys
for devs in json.load(sys.stdin)["devices"].values():
    for d in devs:
        if "iPhone" in d["name"]:
            print(d["udid"]); raise SystemExit
')}"
if [ -z "$SIM_UDID" ]; then
    echo "no booted iPhone simulator; boot one (or set CN1_SIM_UDID) and install the app" >&2
    echo "with scripts/run-device-runtime-ios.sh" >&2
    exit 1
fi
if ! xcrun simctl get_app_container "$SIM_UDID" "$BUNDLE_ID" >/dev/null 2>&1; then
    echo "the app is not installed on $SIM_UDID; run scripts/run-device-runtime-ios.sh first" >&2
    exit 1
fi
open -a Simulator
xcrun simctl terminate "$SIM_UDID" "$BUNDLE_ID" >/dev/null 2>&1 || true
xcrun simctl launch "$SIM_UDID" "$BUNDLE_ID" >/dev/null

rm -f "$OUT"
LOG="$(mktemp)"
xcrun simctl io "$SIM_UDID" recordVideo --codec=h264 --force "$OUT" > "$LOG" 2>&1 &
REC=$!
stop_recording() {
    if kill -0 "$REC" 2>/dev/null; then
        # SIGINT is what finalizes the file; anything harsher leaves it unplayable.
        kill -INT "$REC" 2>/dev/null || true
        wait "$REC" 2>/dev/null || true
    fi
    rm -f "$LOG"
}
trap stop_recording EXIT
for _ in $(seq 1 20); do
    grep -q "Recording started" "$LOG" 2>/dev/null && break
    sleep 0.5
done

echo
echo "Recording. On the simulator: open the computer icon (top left) so the"
echo "pairing screen shows, then press Enter here to push."
read -r _
echo "When the code appears below, type it on the device, tap Pair, then Always."
"$ROOT/scripts/cn1-push.sh" "$SAMPLE" 18234 || echo "the push did not complete; recording continues"
echo
echo "Tap around in the program for a few seconds, then press Enter to stop it."
read -r _
"$ROOT/scripts/cn1-push.sh" --stop 18234 || true
sleep 3
stop_recording
trap - EXIT
if [ -s "$OUT" ]; then
    echo "video: $OUT ($(du -h "$OUT" | cut -f1))"
else
    echo "no video was written" >&2
    exit 1
fi
