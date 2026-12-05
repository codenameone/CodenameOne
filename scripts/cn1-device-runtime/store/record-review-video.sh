#!/usr/bin/env bash
#
# Records the App Review video of a real computer push, on the iOS simulator,
# with nobody at it.
#
#   scripts/cn1-device-runtime/store/record-review-video.sh [output-dir]
#
# Needs the recording build of the app installed on a booted simulator:
#
#   CN1_REVIEW_RECORDING=1 scripts/run-device-runtime-ios.sh \
#       scripts/cn1-device-runtime/sample-push
#
# That build (Maven profile review-recording) forgets its pairings at launch
# and answers the pairing prompts itself: this script reads the code the push
# prints and writes it into the app's Documents, and the prompt types it and
# presses Pair, then Always. The device checks the code like a typed one.
# Never submit that build; a normal build deletes the marker it depends on.
#
# Writes to output-dir (default: this directory, not committed):
#   simulator.mp4  the simulator's own display, recorded by simctl
#   push.log       the push tool's output, each line prefixed with its time
#   t0             when the recording started, in the same clock
# compose-review-video.py turns the three into the reviewer video.
#
# M2_LOCAL is passed to cn1-push.sh (the local Maven repository holding
# codenameone-core and -parparvm).
#
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../../.." && pwd)"
OUTDIR="${1:-$HERE}"
mkdir -p "$OUTDIR"
OUT="$OUTDIR/simulator.mp4"
PUSHLOG="$OUTDIR/push.log"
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
if ! kill -0 "$REC" 2>/dev/null; then
    # "Host recording is already in progress" outlives a recorder that was
    # killed rather than interrupted; xcrun simctl shutdown + boot clears it.
    echo "the simulator recorder did not start:" >&2
    cat "$LOG" >&2
    exit 1
fi

date +%s.%N | sed 's/N$//' > "$OUTDIR/t0"
sleep 3
DATA="$(xcrun simctl get_app_container "$SIM_UDID" "$BUNDLE_ID" data)"
mkdir -p "$DATA/Documents"
rm -f "$DATA/Documents/cn1-recording-code" "$PUSHLOG"
# Each line stamped with the time it appeared, for the terminal panel.
( "$ROOT/scripts/cn1-push.sh" "$SAMPLE" 18234 2>&1 | grep --line-buffered -v '^Note:' \
    | perl -MTime::HiRes=time -ne '$|=1; printf "%.2f\t%s", time, $_' > "$PUSHLOG" ) &
PUSH=$!
CODE=""
for _ in $(seq 1 240); do
    CODE="$(sed -n 's/.*Pairing code: *\([0-9]\{6\}\).*/\1/p' "$PUSHLOG" 2>/dev/null | tail -1)"
    [ -n "$CODE" ] && break
    kill -0 "$PUSH" 2>/dev/null || break
    sleep 0.5
done
if [ -n "$CODE" ]; then
    printf '%s' "$CODE" > "$DATA/Documents/cn1-recording-code"
fi
wait "$PUSH" || echo "the push did not complete; see $PUSHLOG" >&2
# A few seconds of the program running.
sleep 8
sleep 3
stop_recording
trap - EXIT
if [ -s "$OUT" ]; then
    echo "video: $OUT ($(du -h "$OUT" | cut -f1)), log: $PUSHLOG"
else
    echo "no video was written" >&2
    exit 1
fi
