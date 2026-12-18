#!/bin/bash
# TEMPORARY DIAGNOSTIC -- remove once the mechanism below is found.
#
#   diagnose-perf-regression.sh <platform> <outDir>
#
# Called by ci-perf-gate.sh after the measurement, and does something only when
# <outDir>/perf-results.json reports a TIME regression in a Bench workload on Linux.
# It never changes the gate's verdict: it reads the results, writes
# <outDir>/perf-diagnostic.txt (and the same text to the step log), and exits 0
# whatever happens. A variant that does not compile prints its error and is skipped.
#
# Why it exists. The `recursion` workload (fib) fails the gate on ONE runner CPU model
# and we cannot choose the runner, so the next run that lands there has to answer the
# question by itself. Measured:
#   - the same commit ran 4.63x on an AMD EPYC 9V45 and 1.36x on a Xeon 6973P-C;
#   - all 7 retained runs on the EPYC 9V45 were 4.44x-4.67x, across master and
#     unrelated pull requests; all 15 on other CPUs were 0.94x-1.45x;
#   - ParparVM is slower there in absolute terms (347ms against 135ms on an EPYC
#     9V74) while the JDK is faster (75ms against 101ms);
#   - the C generated for fib is byte for byte what it was when the 9V45 baseline
#     (1.34x) was recorded, and no other workload moved.
# So this is about how that CPU runs unchanged code, and the variants below each
# remove one suspect: the frameless stack-overflow guard (a forced frame address and
# a load per call), code alignment, ThinLTO's layout, and the frame pointer.
#
# The variants are throwaway binaries built from the C the gate already translated.
# None of them is a product option, and nothing here is measured against a baseline.
set -u
PLATFORM="${1:?platform}"; OUT="${2:?outDir}"
HERE="$(cd "$(dirname "$0")" && pwd)"
PYTHON="$(command -v python3 || command -v python)"
CC="${CN1_SELFHOST_CC:-clang}"
TARGET="$HERE/target"
SRC="$TARGET/bench-out/dist/Bench-src"
SHIPPED="$TARGET/bench-O3"
RESULTS="$OUT/perf-results.json"
REPORT="$OUT/perf-diagnostic.txt"
WORK="$TARGET/perf-diagnostic"
ROUNDS=3
REPS=5

case "$PLATFORM" in linux-*) ;; *) exit 0 ;; esac
[ -f "$RESULTS" ] && [ -d "$SRC" ] && [ -x "$SHIPPED" ] || exit 0

# The Bench workloads whose time regressed, two at most: this has minutes, not an hour.
# hello and translator are other binaries and are not what this is for.
REGRESSED="$("$PYTHON" - "$RESULTS" <<'PY' 2>/dev/null
import json, sys
try:
    report = json.load(open(sys.argv[1]))
except (OSError, ValueError):
    sys.exit(0)
names = []
for bench, per_cores in report.get('results', {}).items():
    if bench in ('hello', 'translator') or not isinstance(per_cores, dict):
        continue
    for entry in per_cores.values():
        if isinstance(entry, dict) and entry.get('time', {}).get('verdict') == 'regression':
            if bench not in names:
                names.append(bench)
print(' '.join(names[:2]))
PY
)"
[ -n "$REGRESSED" ] || exit 0

diagnose() {
    echo "perf-diagnostic: a time regression in: $REGRESSED"
    echo "This is a diagnostic. It does not take part in the gate's verdict."
    echo
    echo "== machine =="
    echo "cpu:       $(grep -m1 'model name' /proc/cpuinfo 2>/dev/null | cut -d: -f2-)"
    echo "microcode: $(grep -m1 microcode /proc/cpuinfo 2>/dev/null | cut -d: -f2-)"
    echo "family/model/stepping: $(grep -m1 'cpu family' /proc/cpuinfo 2>/dev/null | cut -d: -f2-)" \
         "/$(grep -m1 '^model[[:space:]]*:' /proc/cpuinfo 2>/dev/null | cut -d: -f2-)" \
         "/$(grep -m1 stepping /proc/cpuinfo 2>/dev/null | cut -d: -f2-)"
    echo "kernel:    $(uname -srv)"
    echo "compiler:  $("$CC" --version 2>&1 | head -1)"
    echo "hypervisor: $(grep -m1 -o 'hypervisor' /proc/cpuinfo 2>/dev/null || echo none reported)"
    # The mitigations the kernel applies are per CPU model, and several cost a call or a return.
    for f in /sys/devices/system/cpu/vulnerabilities/*; do
        [ -f "$f" ] && echo "  $(basename "$f"): $(cat "$f" 2>/dev/null)"
    done
    echo

    rm -rf "$WORK"; mkdir -p "$WORK"
    # The guard is a macro of the generated header, so the variant without it is a copy
    # of the sources with the macro redefined to nothing after the header's own text.
    NOGUARD="$WORK/src-noguard"
    cp -R "$SRC" "$NOGUARD"
    printf '\n#undef CN1_FRAMELESS_SOE_GUARD\n#define CN1_FRAMELESS_SOE_GUARD(retval) ((void)0)\n' \
        >> "$NOGUARD/cn1_globals.h"

    # What compile-dist.sh passes, without the -flto=thin build-bench.sh adds for -O3.
    BASE="-O3 -w -fwrapv -fno-strict-aliasing -fno-builtin-fmod -fno-builtin-fmodf -ffp-contract=off"
    LTO="-flto=thin ${CN1_SELFHOST_CFLAGS:-}"
    # --foreground on every limit in this script: without it timeout(1) puts
    # its command in a process group of its own, and the limit ci-perf-gate.sh
    # sets on the whole diagnostic would return while a compile or a run went on.
    TIMEOUT=""
    command -v timeout >/dev/null 2>&1 && TIMEOUT="timeout --foreground 300"

    VARIANTS="shipped"
    build() {
        # build <name> <sourceDir> <flags...>
        name="$1"; srcdir="$2"; shift 2
        find "$srcdir" -maxdepth 1 \( -name '*.c' -o -name '*.S' \) | sed 's/.*/"&"/' > "$WORK/$name.rsp"
        echo "== build $name: $CC $* =="
        # shellcheck disable=SC2086,SC2068
        if $TIMEOUT "$CC" $@ -I"$srcdir" @"$WORK/$name.rsp" -lm -lpthread -o "$WORK/bench-$name" \
                > "$WORK/$name.log" 2>&1; then
            VARIANTS="$VARIANTS $name"
        else
            echo "   FAILED (skipped):"
            tail -15 "$WORK/$name.log" | sed 's/^/   /'
        fi
    }
    # shellcheck disable=SC2086
    {
        # A rebuild with the shipped flags: if it does not time like `shipped`, the
        # other variants are not comparable with it either.
        build rebuilt      "$SRC"     $BASE $LTO
        build noguard      "$NOGUARD" $BASE $LTO
        build aligned      "$SRC"     $BASE $LTO -falign-functions=64 -falign-loops=32
        build nolto        "$SRC"     $BASE
        build omitfp       "$SRC"     $BASE $LTO -fomit-frame-pointer
        build noguard-omitfp "$NOGUARD" $BASE $LTO -fomit-frame-pointer
    }
    echo

    binary_of() { if [ "$1" = shipped ]; then echo "$SHIPPED"; else echo "$WORK/bench-$1"; fi; }
    # The median of one process's measured repetitions, in ms; empty when it did not run.
    median_ms() {
        # shellcheck disable=SC2086
        ${TIMEOUT:+timeout --foreground 120} "$(binary_of "$1")" "$REPS" "$2" 2>/dev/null \
            | sed -n "s/^BENCH $2 rep [0-9]* ns=\([0-9]*\) .*/\1/p" | sort -n \
            | awk '{v[NR]=$1} END {if (NR) printf "%.1f", v[int((NR+1)/2)]/1000000}'
    }

    for bench in $REGRESSED; do
        echo "== $bench: ParparVM ms per variant (median of $REPS repetitions; $ROUNDS interleaved rounds) =="
        : > "$WORK/$bench.times"
        round=1
        while [ "$round" -le "$ROUNDS" ]; do
            for v in $VARIANTS; do
                ms="$(median_ms "$v" "$bench")"
                echo "$v ${ms:-failed}" >> "$WORK/$bench.times"
            done
            round=$((round + 1))
        done
        fastest=""; best=""
        for v in $VARIANTS; do
            all="$(awk -v v="$v" '$1==v {printf "%s ", $2}' "$WORK/$bench.times")"
            low="$(awk -v v="$v" '$1==v && $2!="failed" {print $2}' "$WORK/$bench.times" | sort -n | head -1)"
            printf '  %-16s %s\n' "$v" "$all"
            if [ -n "$low" ] && { [ -z "$best" ] || awk -v a="$low" -v b="$best" 'BEGIN {exit !(a<b)}'; }; then
                best="$low"; fastest="$v"
            fi
        done
        echo "  fastest: ${fastest:-none} (${best:-n/a} ms)"
        if command -v perf >/dev/null 2>&1; then
            counted="shipped"
            [ -n "$fastest" ] && [ "$fastest" != shipped ] && counted="shipped $fastest"
            for v in $counted; do
                echo "== perf stat, $bench, $v =="
                # shellcheck disable=SC2086
                ${TIMEOUT:+timeout --foreground 120} perf stat -e cycles,instructions,branches,branch-misses \
                    -- "$(binary_of "$v")" "$REPS" "$bench" 2>&1 >/dev/null | grep -v '^$' | tail -14
            done
        else
            echo "  (perf is not installed on this runner: no counters)"
        fi
        echo
    done
    rm -rf "$WORK"
}

diagnose 2>&1 | tee "$REPORT"
exit 0
