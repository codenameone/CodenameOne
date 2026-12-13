#!/usr/bin/env bash
#
# Runs the Python edition of the app against a real server.
#
# Assembles the edition (scripts/python-template.py: this project with the
# app written in Python, from python/), builds the server, starts it with the
# test profile and runs the edition's journey test (python-test/) in the
# simulator: home, sign-in, a cash game to its result, the trainer, a private table online, the boards and the shop. The screenshots land in
# target/python-e2e-shots.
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
PORT="${TELLS_PORT:-18095}"
LOG="$HERE/target/python-e2e-server.log"
SHOTS="$HERE/target/python-e2e-shots"
EDITION="$HERE/target/python-edition"
BUILD=1
for arg in "$@"; do
  case "$arg" in
    --prebuilt) BUILD=0 ;;
    *) echo "[tells-python-e2e] unknown option: $arg" >&2; exit 2 ;;
  esac
done

mkdir -p "$HERE/target"
rm -rf "$SHOTS" "$EDITION"
mkdir -p "$SHOTS"
python3 "$ROOT/scripts/python-template.py" tells "$EDITION"

if [ "$BUILD" = 1 ]; then
  "$HERE/backend/server.sh" build
fi

echo "[tells-python-e2e] starting the server on port $PORT"
CN1_PROFILE=test "$HERE/backend/server.sh" run --prebuilt --port "$PORT" >"$LOG" 2>&1 &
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
  echo "[tells-python-e2e] the server did not start; its log:" >&2
  cat "$LOG" >&2 || true
  exit 1
fi

RUNNER=()
if command -v xvfb-run >/dev/null 2>&1; then
  RUNNER=(xvfb-run -a -s "-screen 0 1280x1024x24")
fi

export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Xmx1536m -Dtells.server.url=http://localhost:$PORT -Dtells.shots.dir=$SHOTS"
set +e
${RUNNER[@]+"${RUNNER[@]}"} "$MVN" -B -f "$EDITION/pom.xml" -pl common -am -Dcodename1.platform=javase -Ptest verify
STATUS=$?
set -e
echo "[tells-python-e2e] screenshots: $(find "$SHOTS" -name '*.png' | wc -l | tr -d ' ') in $SHOTS"
for shot in home signed-in solo result trainer online-room online-table boards shop; do
  if [ ! -f "$SHOTS/python-$shot.png" ]; then
    echo "[tells-python-e2e] missing the $shot screenshot" >&2
    STATUS=1
  fi
done
exit "$STATUS"
