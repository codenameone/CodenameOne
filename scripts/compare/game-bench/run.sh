#!/usr/bin/env bash
# Game benchmark: Codename One (native Linux build) vs libGDX vs Godot 4 (C#) vs Bevy.
#   scripts/compare/game-bench/run.sh [rounds] [duration_s]     (defaults 5, 60; podman or docker, arm64)
# BENCH_ARMS and BENCH_NS narrow the arms and sizes (see bench.py); BENCH_CAPPED=1 runs the Codename
# One arm at Display's default frame-rate lock instead of uncapped. All three are passed through, and
# a run with any of them, or with a duration other than 60 s, is a diagnostic: it writes build/diag/
# instead of the published files.
# Builds the image (all arms, Xvfb, Mesa software GL), runs the interleaved rounds privileged
# (cold runs drop the page cache), then writes runs.jsonl, results.json and RESULTS.md.
# The Codename One input is translated on the host first (see build-cn1.sh).
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
ROUNDS=${1:-5}; DUR=${2:-60}
ENGINE=$(command -v podman || command -v docker)
ROOT=$(cd "$HERE/../../.." && pwd)
# The translator jar carries the C runtime (cn1_globals.h and friends), and translate.sh puts it ahead of the
# sources, so a source edit the jar does not have yet would be translated with the old runtime: refuse instead.
BCT_JAR="$ROOT/vm/ByteCodeTranslator/target/ByteCodeTranslator-1.0-SNAPSHOT.jar"
if [ ! -f "$BCT_JAR" ]; then
    echo "run.sh: no translator jar at $BCT_JAR; build it: mvn -f vm/ByteCodeTranslator/pom.xml -DskipTests package" >&2
    exit 1
fi
if [ -n "$(find "$ROOT/vm/ByteCodeTranslator/src" -type f -newer "$BCT_JAR" 2>/dev/null | head -1)" ]; then
    echo "run.sh: vm/ByteCodeTranslator/src is newer than $BCT_JAR; rebuild it: mvn -f vm/ByteCodeTranslator/pom.xml -DskipTests package" >&2
    exit 1
fi
# Re-translate when anything the translation reads is newer than the dist: the translator, core, the Linux port
# and its C natives, JavaAPI, the game, build-cn1.sh or translate.sh. Reusing a stale dist measures the old
# generated C and runtime without a word.
if [ ! -f "$HERE/build/out/dist/CMakeLists.txt" ] || [ -n "$(find "$ROOT/vm/ByteCodeTranslator/target/ByteCodeTranslator-1.0-SNAPSHOT.jar" \
        "$ROOT/vm/JavaAPI/target/JavaAPI-1.0-SNAPSHOT.jar" "$ROOT/maven/core/target/classes" "$ROOT/maven/linux/target/classes" \
        "$HERE/cn1/BenchGame.java" "$HERE/build-cn1.sh" \
        "$ROOT/Ports/LinuxPort/nativeSources" "$ROOT/scripts/embedded/translate.sh" \
        -type f -newer "$HERE/build/out/dist/CMakeLists.txt" 2>/dev/null | head -1)" ]; then
    "$HERE/build-cn1.sh"
fi
"$ENGINE" build --platform linux/arm64 --build-arg HOSTDIST="$HERE/build/out/dist" -t cn1-game-bench -f "$HERE/Containerfile" "$HERE"
CTL=$(mktemp -d "$HERE/build/ctl.XXXX")
# The container asks through $CTL/req; ack means the drop succeeded, fail that it did not (bench.py then
# records the run's cache_drop as unconfirmed and it is not counted as a cold start).
(while :; do if [ -e "$CTL/req" ]; then rm -f "$CTL/req"
    if if [ "$(uname)" = Linux ]; then sync && echo 3 | sudo -n tee /proc/sys/vm/drop_caches >/dev/null
       else "$ENGINE" machine ssh 'sudo sh -c "sync; echo 3 > /proc/sys/vm/drop_caches"'; fi
    then touch "$CTL/ack"; else touch "$CTL/fail"; fi; fi; sleep 0.05; done) & DROPPER=$!
trap 'kill $DROPPER 2>/dev/null' EXIT
OUT="$HERE"
if [ -n "${BENCH_CAPPED:-}${BENCH_ARMS:-}${BENCH_NS:-}" ] || [ "$DUR" != 60 ]; then
    OUT="$HERE/build/diag"; mkdir -p "$OUT"
    echo "run.sh: BENCH_CAPPED/BENCH_ARMS/BENCH_NS set or a duration other than 60 s, a diagnostic run: writing $OUT" >&2
fi
PART=$(mktemp "$HERE/build/runs.XXXX")
"$ENGINE" run --rm --privileged --platform linux/arm64 -e BENCH_DUR="$DUR" -e BENCH_CAPPED -e BENCH_ARMS -e BENCH_NS \
    -v "$HERE/bench.py:/w/bench.py:ro" -v "$HERE/cn1/BenchGame.java:/src/cn1.java:ro" -v "$HERE/libgdx/src/BenchGame.java:/src/gdx.java:ro" \
    -v "$HERE/godot-cs/Main.cs:/src/Main.cs:ro" -v "$HERE/bevy/src/main.rs:/src/main.rs:ro" -v "$CTL:/ctl" \
    cn1-game-bench python3 /w/bench.py "$ROUNDS" > "$PART"
# Only a series that ran to the end replaces the one on record: a run that fails or is interrupted leaves
# its rows in build/, and the tracked runs.jsonl as it was.
mv "$PART" "$OUT/runs.jsonl"
python3 "$HERE/aggregate.py" "$OUT/runs.jsonl" "$OUT/results.json" "$OUT/RESULTS.md"
