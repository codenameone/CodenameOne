#!/usr/bin/env bash
#
# Runs the Python edition of Slate against a real server.
#
# Assembles the edition (scripts/python-template.py: this project with the
# client written in Python, from python/), builds the server, starts it with
# the test profile and runs the edition's journey test (python-test/) in the
# simulator: every screen a client, a provider and an owner reach. The
# screenshots land in target/python-e2e-shots as python-<name>.png.
#
#   run-python-e2e.sh [--prebuilt]
#
# Needs codenameone-python-runtime, codenameone-python-transpiler and
# java-runtime installed in the Maven repository the build reads, beside what
# run-e2e.sh needs. On Linux the simulator runs under xvfb-run when installed.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
MVN="${MVN:-mvn}"
PORT="${SLATE_PYTHON_PORT:-18101}"
LOG="$HERE/target/python-e2e-server.log"
TESTLOG="$HERE/target/python-e2e-test.log"
SHOTS="$HERE/target/python-e2e-shots"
EDITION="$HERE/target/python-edition"
BUILD=1
for arg in "$@"; do
  case "$arg" in
    --prebuilt) BUILD=0 ;;
    *) echo "[slate-python-e2e] unknown option: $arg" >&2; exit 2 ;;
  esac
done

mkdir -p "$HERE/target"
rm -rf "$SHOTS" "$EDITION"
mkdir -p "$SHOTS"
python3 "$ROOT/scripts/python-template.py" slate "$EDITION"

if [ "$BUILD" = 1 ]; then
  "$HERE/backend/server.sh" build --jvm
fi
echo "[slate-python-e2e] starting the server on port $PORT"
CN1_PROFILE=test SLATE_DEMO_HISTORY=true "$HERE/backend/server.sh" run --jvm --prebuilt --port "$PORT" >"$LOG" 2>&1 &
SERVER_PID=$!
cleanup() {
  kill "$SERVER_PID" >/dev/null 2>&1 || true
  wait "$SERVER_PID" 2>/dev/null || true
}
trap cleanup EXIT

ready=0
for _ in $(seq 1 90); do
  if curl -fs -o /dev/null "http://localhost:$PORT/oauth2/jwks" 2>/dev/null; then
    ready=1
    break
  fi
  if ! kill -0 "$SERVER_PID" 2>/dev/null; then
    break
  fi
  sleep 1
done
if [ "$ready" != "1" ]; then
  echo "[slate-python-e2e] the server did not start; its log:" >&2
  cat "$LOG" >&2 || true
  exit 1
fi

RUNNER=()
if command -v xvfb-run >/dev/null 2>&1; then
  RUNNER=(xvfb-run -a -s "-screen 0 1280x1024x24")
fi

export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Xmx1536m -Dslate.server.url=http://localhost:$PORT -Dslate.shots.dir=$SHOTS"
set +e
${RUNNER[@]+"${RUNNER[@]}"} "$MVN" -B -f "$EDITION/pom.xml" -pl common -am -Dcodename1.platform=javase -Ptest verify \
  2>&1 | tee "$TESTLOG"
STATUS=${PIPESTATUS[0]}
set -e

# A green build is not enough: a run that found no test, or never reached
# the runner, passes too. The simulator's runner prints how many passed.
passed=$(sed -n 's/.*All tests passed\. Total \([0-9][0-9]*\) tests passed.*/\1/p' "$TESTLOG" | tail -1)
if [ -z "$passed" ] || [ "$passed" -lt 1 ]; then
  echo "[slate-python-e2e] the test runner did not report a passing test" >&2
  STATUS=1
fi

echo "[slate-python-e2e] screenshots: $(find "$SHOTS" -name '*.png' | wc -l | tr -d ' ') in $SHOTS"
for shot in welcome register verify-phone client-home book-slots book-confirm book-booked appointment \
    provider-day provider-week provider-calendars provider-hours owner-dashboard owner-board owner-staffing \
    owner-preview settings settings-hebrew settings-dark client-home-dark; do
  if [ ! -f "$SHOTS/python-$shot.png" ]; then
    echo "[slate-python-e2e] missing the $shot screenshot" >&2
    STATUS=1
  fi
done
if [ "$STATUS" -ne 0 ]; then
  echo "[slate-python-e2e] failed; the end of the server's log:" >&2
  tail -n 60 "$LOG" >&2 || true
fi
exit "$STATUS"
