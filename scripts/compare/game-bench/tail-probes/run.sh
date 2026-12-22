#!/usr/bin/env bash
# What the game bench's 20k simulation-step tail is made of. Runs in the cn1-game-bench image that
# ../run.sh builds, so it measures the same container, display and software GL.
#
#   tail-probes/run.sh control [secs] [paint ms] [frame ms]
#                                              step-control.c: the step's shape and duty cycle with no
#                                              runtime at all, i.e. the tail the host produces by itself
#                                              (a frame of 0 never sleeps, as the uncapped arm does)
#   tail-probes/run.sh gc [secs] [N]           the Codename One arm rebuilt with -DCN1_GC_CONFORM and run
#                                              with CN1_GC_PROBE=1: every collector stop charged to a cause
#   tail-probes/run.sh threads <binary> [N]    per-thread CPU time, run-queue wait and timeslices over 20 s
#                                              (/proc/<pid>/task/*/schedstat), e.g. /w/cn1build/BenchGame or
#                                              /w/bevy-bin/bench-game
#
# BENCH_CAPPED=1 runs the Codename One arm (gc, threads) at Display's default frame-rate lock instead
# of uncapped, as ../run.sh does. Results for the series in ../RESULTS.md are in its notes.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
ENGINE=$(command -v podman || command -v docker)
MODE=${1:?control, gc or threads}
shift
run() { "$ENGINE" run --rm --platform linux/arm64 -v "$HERE:/p:ro" cn1-game-bench bash -c "$1"; }
XVFB='Xvfb :99 -screen 0 1280x800x24 +extension GLX 2>/dev/null & sleep 2; export DISPLAY=:99'
case "$MODE" in
control)
    run "clang-19 -O2 -o /tmp/ctl /p/step-control.c && /tmp/ctl ${1:-60} ${2:-12} ${3:-17}; echo \"cpu line (steal is the 8th number): \$(head -1 /proc/stat)\""
    ;;
gc)
    run "cmake -S /w/cn1dist -B /tmp/b -DCMAKE_BUILD_TYPE=Release -DCMAKE_C_COMPILER=clang-19 -DCMAKE_ASM_COMPILER=clang-19 \
           -DCN1_THIN_LTO=OFF -DCMAKE_C_FLAGS=-DCN1_GC_CONFORM >/dev/null && cmake --build /tmp/b -j\$(nproc) >/dev/null
         $XVFB BENCH_N=${2:-20000} BENCH_DUR=${1:-60} BENCH_CAPPED=${BENCH_CAPPED:-} CN1_GC_PROBE=1
         /tmp/b/BenchGame > /tmp/o.log 2>&1 || true
         grep -o 'RESULT.*' /tmp/o.log; grep '^\[GCSTALL\]' /tmp/o.log"
    ;;
threads)
    BIN=${1:?binary path inside the image}
    run "$XVFB BENCH_N=${2:-20000} BENCH_DUR=40 BENCH_CAPPED=${BENCH_CAPPED:-} WGPU_BACKEND=gl LIBGL_ALWAYS_SOFTWARE=1
         $BIN > /tmp/o.log 2>&1 & P=\$!
         snap() { for t in /proc/\$P/task/*; do echo \"\$(basename \$t) \$(tr ' ' _ < \$t/comm) \$(cat \$t/schedstat)\"; done; }
         sleep 12; snap > /tmp/a; sleep 20; snap > /tmp/b; wait \$P || true
         echo \"load \$(cat /proc/loadavg)\"; grep -o 'RESULT.*' /tmp/o.log
         awk 'NR==FNR {c[\$1]=\$3; w[\$1]=\$4; s[\$1]=\$5; next} (\$1 in c) {printf \"%-22s cpu %8.1f ms  runq-wait %8.1f ms  slices %6d\\n\", \$2, (\$3-c[\$1])/1e6, (\$4-w[\$1])/1e6, \$5-s[\$1]}' /tmp/a /tmp/b | sort -k3 -rn | head -14"
    ;;
*) echo "unknown mode $MODE" >&2; exit 2 ;;
esac
