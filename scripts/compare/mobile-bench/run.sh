#!/usr/bin/env bash
# Mobile benchmark: Codename One vs Flutter vs React Native vs Jetpack Compose, release APKs on one
# headless emulator (adb only; start it first: emulator -avd <arm64 avd> -no-window -no-audio -no-snapshot).
#   scripts/compare/mobile-bench/run.sh [rounds]     (default 5)
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
[ -f "$HERE/build/apks/cn1.apk" ] || "$HERE/build.sh"
adb get-state >/dev/null
python3 "$HERE/bench.py" "$HERE/build/apks" "${1:-5}" > "$HERE/runs.jsonl"
python3 "$HERE/aggregate.py" "$HERE/runs.jsonl" "$HERE/results.json" "$HERE/RESULTS.md"
