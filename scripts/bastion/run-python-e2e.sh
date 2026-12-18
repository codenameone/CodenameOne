#!/usr/bin/env bash
#
# Runs the Python edition of the app against a real server.
#
# Assembles the edition (scripts/python-template.py: this project with the
# app written in Python, from python/), builds the server, starts it with the
# test profile and runs the edition's journey test (python-test/) in the
# simulator: every screen a customer sees, from signing in to the lock, and
# the staff console of an administrator and an auditor.
# The screenshots land in target/python-e2e-shots.
#
#   run-python-e2e.sh [--prebuilt] [--python-server]
#
# --python-server runs the journey against the server written in Python
# (python-backend/, Flask and SQLAlchemy) instead of the Java one: the
# shared module's jar is built, scripts/python-backend/build.sh compiles the
# server to a native binary with that jar linked in, and the binary serves
# with the test profile. The transpiler runs on JAVA17_HOME (else JAVA_HOME)
# and the native build on JDK_8_HOME. Screenshots go to
# target/python-e2e-pyserver-shots. With --prebuilt it reuses
# target/bastion-python-server.
#
# Needs codenameone-python-runtime, codenameone-python-transpiler and
# java-runtime installed in the Maven repository the build reads, beside what
# run-e2e.sh needs. On Linux the simulator runs under xvfb-run when installed.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
MVN="${MVN:-mvn}"
PORT="${BASTION_PORT:-18098}"
LOG="$HERE/target/python-e2e-server.log"
TESTLOG="$HERE/target/python-e2e-test.log"
SHOTS="$HERE/target/python-e2e-shots"
EDITION="$HERE/target/python-edition"
BUILD=1
PYSERVER=0
PYBIN="$HERE/target/bastion-python-server"
SHOTS_EXPECTED="sign-in dashboard-unregistered dashboard account-history statement transaction totp-enrolment sign-in-code cards payees transfer transfer-confirm receipt exchange order-book order-filled withdraw security-center settings lock console-overview console-journal console-entry audit-grid console-t-account console-evidence console-approvals console-approve console-auditor console-phone"
for arg in "$@"; do
  case "$arg" in
    --prebuilt) BUILD=0 ;;
    --python-server) PYSERVER=1 ;;
    *) echo "[bastion-python-e2e] unknown option: $arg" >&2; exit 2 ;;
  esac
done

if [ "$PYSERVER" = 1 ]; then
  LOG="$HERE/target/python-e2e-pyserver.log"
  TESTLOG="$HERE/target/python-e2e-pyserver-test.log"
  SHOTS="$HERE/target/python-e2e-pyserver-shots"
fi
mkdir -p "$HERE/target"
rm -rf "$SHOTS" "$EDITION"
mkdir -p "$SHOTS"
python3 "$ROOT/scripts/python-template.py" bastion "$EDITION"

if [ "$PYSERVER" = 1 ]; then
  if [ "$BUILD" = 1 ]; then
    "$MVN" -B -q -f "$HERE/pom.xml" -Dcodename1.platform=backend -pl shared -am install -DskipTests
    REPO="$("$MVN" -B -q -f "$HERE/pom.xml" help:evaluate -Dexpression=settings.localRepository -DforceStdout)"
    # build.sh runs the transpiler on JDK 17 and the native build on JDK 8.
    # The shared module carries the signed-request contract the server checks.
    CN1_PY_EXTRA_JARS="$HERE/shared/target/bastion-shared-1.0-SNAPSHOT.jar" \
      JAVA17_HOME="${JAVA17_HOME:-$JAVA_HOME}" JAVA_HOME="${JDK_8_HOME:-$JAVA_HOME}" \
      "$ROOT/scripts/python-backend/build.sh" "$HERE/python-backend" "$PYBIN" "$REPO"
  fi
  echo "[bastion-python-e2e] starting the Python server on port $PORT"
  CN1_PROFILE=test CN1_SERVER_PORT="$PORT" "$PYBIN" "$PORT" >"$LOG" 2>&1 &
  SERVER_PID=$!
else
  if [ "$BUILD" = 1 ]; then
    "$HERE/backend/server.sh" build --jvm
  fi
  echo "[bastion-python-e2e] starting the server on port $PORT"
  CN1_PROFILE=test "$HERE/backend/server.sh" run --jvm --prebuilt --port "$PORT" >"$LOG" 2>&1 &
  SERVER_PID=$!
fi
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
  echo "[bastion-python-e2e] the server did not start; its log:" >&2
  cat "$LOG" >&2 || true
  exit 1
fi

RUNNER=()
if command -v xvfb-run >/dev/null 2>&1; then
  RUNNER=(xvfb-run -a -s "-screen 0 1280x1024x24")
fi

export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Xmx1536m -Dbastion.server.url=http://localhost:$PORT -Dbastion.shots.dir=$SHOTS"
set +e
${RUNNER[@]+"${RUNNER[@]}"} "$MVN" -B -f "$EDITION/pom.xml" -pl common -am -Dcodename1.platform=javase -Ptest verify \
  2>&1 | tee "$TESTLOG"
STATUS=${PIPESTATUS[0]}
set -e

# A green build is not enough: a run that found no test, or never reached
# the runner, passes too. The simulator's runner prints how many passed.
passed=$(sed -n 's/.*All tests passed\. Total \([0-9][0-9]*\) tests passed.*/\1/p' "$TESTLOG" | tail -1)
if [ -z "$passed" ] || [ "$passed" -lt 1 ]; then
  echo "[bastion-python-e2e] the test runner did not report a passing test" >&2
  STATUS=1
fi

echo "[bastion-python-e2e] screenshots: $(find "$SHOTS" -name '*.png' | wc -l | tr -d ' ') in $SHOTS"
for shot in $SHOTS_EXPECTED; do
  if [ ! -f "$SHOTS/python-$shot.png" ]; then
    echo "[bastion-python-e2e] missing the $shot screenshot" >&2
    STATUS=1
  fi
done
if [ "$STATUS" -ne 0 ]; then
  echo "[bastion-python-e2e] failed; the end of the server's log:" >&2
  tail -n 60 "$LOG" >&2 || true
fi
exit "$STATUS"
