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
# Every probe fails as a whole: a build that did not compile, an arm that crashed or exited non-zero, or
# a run that printed no RESULT is an error, never a table of whatever was left over.
run() { "$ENGINE" run --rm --platform linux/arm64 -v "$HERE:/p:ro" cn1-game-bench bash -c "set -eo pipefail; $1"; }
# The arm's own RESULT line, or the end of its log and a failure; then its exit status, which ends the
# probe if it was not 0.
VERDICT='grep -o "RESULT.*" /tmp/o.log || { echo "no RESULT line; the arm exited $rc:" >&2; tail -20 /tmp/o.log >&2; exit 1; }'
ENDED='[ "$rc" = 0 ] || { echo "the arm exited $rc" >&2; exit 1; }'
XVFB='Xvfb :99 -screen 0 1280x800x24 +extension GLX 2>/dev/null & sleep 2; export DISPLAY=:99'
case "$MODE" in
control)
    run "clang-19 -O2 -o /tmp/ctl /p/step-control.c; /tmp/ctl ${1:-60} ${2:-12} ${3:-17}; echo \"cpu line (steal is the 8th number): \$(head -1 /proc/stat)\""
    ;;
gc)
    run "cmake -S /w/cn1dist -B /tmp/b -DCMAKE_BUILD_TYPE=Release -DCMAKE_C_COMPILER=clang-19 -DCMAKE_ASM_COMPILER=clang-19 \
           -DCN1_THIN_LTO=OFF -DCMAKE_C_FLAGS=-DCN1_GC_CONFORM >/dev/null; cmake --build /tmp/b -j\$(nproc) >/dev/null
         $XVFB BENCH_N=${2:-20000} BENCH_DUR=${1:-60} BENCH_CAPPED=${BENCH_CAPPED:-} CN1_GC_PROBE=1
         rc=0; /tmp/b/BenchGame > /tmp/o.log 2>&1 || rc=\$?
         $VERDICT
         grep '^\[GCSTALL\]' /tmp/o.log || { echo 'no [GCSTALL] line: the arm was not built with -DCN1_GC_CONFORM' >&2; exit 1; }
         $ENDED"
    ;;
threads)
    BIN=${1:?binary path inside the image}
    run "$XVFB BENCH_N=${2:-20000} BENCH_DUR=40 BENCH_CAPPED=${BENCH_CAPPED:-} WGPU_BACKEND=gl LIBGL_ALWAYS_SOFTWARE=1
         $BIN > /tmp/o.log 2>&1 & P=\$!
         snap() { [ -d /proc/\$P ] || { echo \"the arm ended before the snapshot\" >&2; return 1; }
                  for t in /proc/\$P/task/*; do echo \"\$(basename \$t) \$(tr ' ' _ < \$t/comm) \$(cat \$t/schedstat)\"; done; }
         sleep 12; snap > /tmp/a; sleep 20; snap > /tmp/b; rc=0; wait \$P || rc=\$?
         echo \"load \$(cat /proc/loadavg)\"; $VERDICT
         awk 'NR==FNR {c[\$1]=\$3; w[\$1]=\$4; s[\$1]=\$5; next} (\$1 in c) {printf \"%-22s cpu %8.1f ms  runq-wait %8.1f ms  slices %6d\\n\", \$2, (\$3-c[\$1])/1e6, (\$4-w[\$1])/1e6, \$5-s[\$1]}' /tmp/a /tmp/b | sort -k3 -rn > /tmp/t
         [ -s /tmp/t ] || { echo 'no thread lived through both snapshots' >&2; exit 1; }
         sed -n 1,14p /tmp/t
         $ENDED"
    ;;
*) echo "unknown mode $MODE" >&2; exit 2 ;;
esac
