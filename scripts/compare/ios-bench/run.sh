#!/usr/bin/env bash
# Build everything, run 5 interleaved rounds on one simulator, aggregate. RESULTS.md is hand-edited around table.md.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
[ "${SKIP_BUILD:-}" = 1 ] || "$HERE/build.sh"
python3 "$HERE/bench.py"
python3 "$HERE/aggregate.py"
