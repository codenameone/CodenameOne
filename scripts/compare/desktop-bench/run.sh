#!/usr/bin/env bash
# Desktop app benchmark: Codename One (native Linux desktop build) vs Electron vs Tauri.
#   scripts/compare/desktop-bench/run.sh [rounds]     (default 5; needs podman or docker, arm64)
# Builds the image (all three apps, Xvfb), runs the interleaved rounds privileged
# (cold runs drop the page cache), then writes results.json and RESULTS.md.
# The Codename One input is translated on the host first (see build-cn1.sh).
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
ROUNDS=${1:-5}
ENGINE=$(command -v podman || command -v docker)
[ -d "$HERE/build/out/dist" ] || "$HERE/build-cn1.sh"
"$ENGINE" build --platform linux/arm64 -t cn1-desktop-bench -f "$HERE/Containerfile" "$HERE"
"$ENGINE" build --platform linux/arm64 -t cn1-desktop-bench-arms -f "$HERE/Containerfile.arms" --build-arg BASE=localhost/cn1-desktop-bench "$HERE"
# A rootless container cannot write /proc/sys/vm/drop_caches; bench.py then asks
# this loop, which drops the cache in the podman machine's VM (shared by the container).
CTL=$(mktemp -d "$HERE/build/ctl.XXXX" 2>/dev/null || mktemp -d); rm -f "$CTL"/*
(while :; do if [ -e "$CTL/req" ]; then rm -f "$CTL/req"
    if [ "$(uname)" = Linux ]; then sync; echo 3 | sudo tee /proc/sys/vm/drop_caches >/dev/null
    else "$ENGINE" machine ssh 'sudo sh -c "sync; echo 3 > /proc/sys/vm/drop_caches"'; fi
    touch "$CTL/ack"; fi; sleep 0.05; done) & DROPPER=$!
trap 'kill $DROPPER 2>/dev/null' EXIT
"$ENGINE" run --rm --privileged --platform linux/arm64 -v "$HERE/bench.py:/w/bench.py:ro" -v "$CTL:/ctl" \
    cn1-desktop-bench-arms python3 /w/bench.py "$ROUNDS" > "$HERE/runs.jsonl"
python3 "$HERE/aggregate.py" "$HERE/runs.jsonl" "$HERE/results.json" "$HERE/RESULTS.md"
