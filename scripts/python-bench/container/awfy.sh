#!/bin/bash
# Builds AWFY (awfy/awfy.py) as a Codename One native binary and runs the
# interleaved table against CPython, CPython's JIT and PyPy, all inside the
# benchmark container so every arm sees one libc and one CPU budget.
# Arguments go to awfy.py:
#
#   scripts/python-bench/container/awfy.sh --rounds 5 --md /cn1/scripts/python-bench/target/awfy.md
#   scripts/python-bench/container/awfy.sh --rounds 3 --iterations 3 --bench Richards
#
# AWFY_NO_BUILD=1 reuses the binary from the last build. The framework comes
# from the checkout's own Maven repository, as in run.sh.
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../../.." && pwd)"
M2="${PYBENCH_M2:-$REPO/.m2-repo}"
ENGINE="$(command -v podman || command -v docker)"
IMAGE=cn1-python-bench
# The suite is fetched here, on the host: the image has no git.
[ -n "${AWFY_NO_BUILD:-}" ] || python3 "$HERE/../awfy/awfy.py" --stage "$HERE/../target/awfy-tree" > /dev/null
"$ENGINE" build -q -t "$IMAGE" -f "$HERE/Containerfile" "$HERE" > /dev/null
exec "$ENGINE" run --rm -v "$REPO":/cn1 -v "$M2":/m2 -w /cn1 \
    -e PYBENCH_M2=/m2 -e AWFY_NO_BUILD="${AWFY_NO_BUILD:-}" "$IMAGE" \
    sh -c 'set -e; export JAVA17_HOME=$(ls -d /usr/lib/jvm/java-17-openjdk-*); \
        B=scripts/python-bench; T=$B/target/awfy-tree; \
        if [ -z "$AWFY_NO_BUILD" ]; then \
            PY_TREE=$T $B/build_parparvm.sh harness; \
        fi; \
        exec python3 $B/awfy/awfy.py --src $T --python python-pbs --pypy /opt/pypy/bin/pypy3 \
            --cn1 $B/target/harness/harness "$@"' awfy "$@"
