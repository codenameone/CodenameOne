#!/usr/bin/env bash
# Captures what a hung iOS purchase test run leaves behind, so a timeout is
# not a cancelled job with no log: the simulator's unified log, a sample of
# every live xcodebuild / test runner / app process, the simulator's crash
# reports and the list of processes. Best effort throughout -- every command
# may fail (nothing booted, process already gone) and none may fail the
# caller.
#
# Usage: capture-hang-diagnostics.sh <output-dir> [label]
set -u
OUT="${1:?output dir}"
LABEL="${2:-hang}"
# The simulator the run used; "booted" may pick another booted device.
DEVICE="${SIM_UDID:-booted}"
DIR="$OUT/diagnostics-$LABEL-$(date +%H%M%S)"
mkdir -p "$DIR"
d_log() { echo "[capture-hang-diagnostics] $1"; }
d_log "Writing diagnostics to $DIR"

xcrun simctl list devices booted > "$DIR/booted-devices.txt" 2>&1 || true
ps -axww -o pid,ppid,etime,%cpu,stat,command > "$DIR/ps.txt" 2>&1 || true

# Simulator processes run as host processes, so the host's `sample` reaches
# the app, the xctest runner and xcodebuild alike. The app binary carries the
# scheme's name; match broadly and sample everything plausible.
PIDS="$(pgrep -f 'xcodebuild|xctest|XCTRunner|\.app/[^/ ]+$|CoreSimulator/Devices/.*/data/Containers/Bundle' 2>/dev/null | sort -u || true)"
for pid in $PIDS; do
  [ "$pid" = "$$" ] && continue
  name="$(ps -o comm= -p "$pid" 2>/dev/null | xargs basename 2>/dev/null || echo unknown)"
  d_log "Sampling $pid ($name)"
  sample "$pid" 5 -file "$DIR/sample-$pid-$name.txt" >/dev/null 2>&1 || true
done

# The unified log of the booted simulator: the app, StoreKit's daemons and
# the test runner. Bounded by time so the artifact stays small.
xcrun simctl spawn "$DEVICE" log show --last 30m --style compact \
  --predicate 'subsystem BEGINSWITH "com.apple.storekit" OR process CONTAINS[c] "storekit" OR process CONTAINS[c] "itunesstored" OR process CONTAINS[c] "xctest" OR process CONTAINS[c] "Runner" OR senderImagePath CONTAINS[c] ".app/"' \
  > "$DIR/simulator-log.txt" 2>&1 || true
# And the whole log for the last few minutes, in case the predicate misses
# the process that hung.
xcrun simctl spawn "$DEVICE" log show --last 5m --style compact \
  > "$DIR/simulator-log-all-5m.txt" 2>&1 || true

# Crash and hang reports from the simulator and the host.
for udid in $(xcrun simctl list devices booted 2>/dev/null | grep -oE '[0-9A-F-]{36}'); do
  find "$HOME/Library/Developer/CoreSimulator/Devices/$udid/data/Library/Logs" \
    -type f -mmin -90 -exec cp {} "$DIR/" \; 2>/dev/null || true
done
find "$HOME/Library/Logs/DiagnosticReports" -type f -mmin -90 \
  -exec cp {} "$DIR/" \; 2>/dev/null || true

d_log "Done"
exit 0
