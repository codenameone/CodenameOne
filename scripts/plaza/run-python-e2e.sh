#!/usr/bin/env bash
#
# Runs the Python edition of Plaza against a real server.
#
# Assembles the edition (scripts/python-template.py: this project with the
# client written in Python, from python/), builds the server, starts it with
# the test profile and runs the edition's journey test (python-test/) in the
# simulator: the screens a member, a moderator and an admin reach. The
# screenshots land in target/python-e2e-shots as python-<name>.png.
#
#   run-python-e2e.sh [--prebuilt] [--python-server]
#
# --python-server runs the journey against the server written in Python
# (python-backend/: Flask and SQLAlchemy, the live socket on FastAPI) instead
# of the Java one: scripts/python-backend/build.sh compiles the server to a
# native binary with the app kit's backend jar (push) linked in, and the
# binary serves with the test profile. The transpiler runs on JAVA17_HOME
# (else JAVA_HOME) and the native build on JDK_8_HOME. Screenshots go to
# target/python-e2e-pyserver-shots. With --prebuilt it reuses
# target/plaza-python-server.
#
# Needs codenameone-python-runtime, codenameone-python-transpiler and
# java-runtime installed in the Maven repository the build reads, beside what
# run-e2e.sh needs. On Linux the simulator runs under xvfb-run when installed.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
MVN="${MVN:-mvn}"
PORT="${PLAZA_PYTHON_PORT:-18104}"
LOG="$HERE/target/python-e2e-server.log"
TESTLOG="$HERE/target/python-e2e-test.log"
SHOTS="$HERE/target/python-e2e-shots"
EDITION="$HERE/target/python-edition"
BUILD=1
PYSERVER=0
PYBIN="$HERE/target/plaza-python-server"
for arg in "$@"; do
  case "$arg" in
    --prebuilt) BUILD=0 ;;
    --python-server) PYSERVER=1 ;;
    *) echo "[plaza-python-e2e] unknown option: $arg" >&2; exit 2 ;;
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
python3 "$ROOT/scripts/python-template.py" plaza "$EDITION"

if [ "$PYSERVER" = 1 ]; then
  if [ "$BUILD" = 1 ]; then
    REPO="$("$MVN" -B -q -f "$HERE/pom.xml" help:evaluate -Dexpression=settings.localRepository -DforceStdout)"
    # build.sh runs the transpiler on JDK 17 and the native build on JDK 8.
    # The app kit's push senders are what the server sends with.
    CN1_PY_EXTRA_JARS="$REPO/com/codenameone/cn1-app-kit-backend/8.0-SNAPSHOT/cn1-app-kit-backend-8.0-SNAPSHOT.jar" \
      JAVA17_HOME="${JAVA17_HOME:-$JAVA_HOME}" JAVA_HOME="${JDK_8_HOME:-$JAVA_HOME}" \
      "$ROOT/scripts/python-backend/build.sh" "$HERE/python-backend" "$PYBIN" "$REPO"
  fi
  echo "[plaza-python-e2e] starting the Python server on port $PORT"
  CN1_PROFILE=test CN1_SERVER_PORT="$PORT" "$PYBIN" "$PORT" >"$LOG" 2>&1 &
  SERVER_PID=$!
else
  if [ "$BUILD" = 1 ]; then
    "$HERE/backend/server.sh" build --jvm
  fi
  echo "[plaza-python-e2e] starting the server on port $PORT"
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
  echo "[plaza-python-e2e] the server did not start; its log:" >&2
  cat "$LOG" >&2 || true
  exit 1
fi

RUNNER=()
if command -v xvfb-run >/dev/null 2>&1; then
  RUNNER=(xvfb-run -a -s "-screen 0 1280x1024x24")
fi

export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Xmx1536m -Dplaza.server.url=http://localhost:$PORT -Dplaza.shots.dir=$SHOTS"
set +e
${RUNNER[@]+"${RUNNER[@]}"} "$MVN" -B -f "$EDITION/pom.xml" -pl common -am -Dcodename1.platform=javase -Ptest verify \
  2>&1 | tee "$TESTLOG"
STATUS=${PIPESTATUS[0]}
set -e

# A green build is not enough: a run that found no test, or never reached
# the runner, passes too. The simulator's runner prints how many passed.
passes() {
  local passed
  passed=$(sed -n 's/.*All tests passed\. Total \([0-9][0-9]*\) tests passed.*/\1/p' "$1" | tail -1)
  [ -n "$passed" ] && [ "$passed" -ge 1 ]
}
if ! passes "$TESTLOG"; then
  echo "[plaza-python-e2e] the test runner did not report a passing test" >&2
  STATUS=1
fi

# The desktop pass, as run-e2e.sh's: the admin console in a desktop window
# with the platform's desktop theme. Linux only, where xvfb gives the window
# a display of its own.
DESKTOP_SHOTS=""
if [ "$STATUS" -eq 0 ] && [ "$(uname -s)" = "Linux" ]; then
  PREFS="$HERE/target/python-e2e-desktop-prefs"
  NODE="$PREFS/.java/.userPrefs/com/codename1/impl/javase"
  rm -rf "$PREFS"
  mkdir -p "$NODE"
  cat >"$NODE/prefs.xml" <<'XML'
<?xml version="1.0" encoding="UTF-8" standalone="no"?>
<!DOCTYPE map SYSTEM "http://java.sun.com/dtd/preferences.dtd">
<map MAP_XML_VERSION="1.0">
  <entry key="desktopSkin" value="true"/>
</map>
XML
  echo "[plaza-python-e2e] the desktop pass"
  DESKTOPLOG="$HERE/target/python-e2e-desktop-test.log"
  # The last two are the project's own build hints, which a test run started
  # in common/target/cn1-reports does not find (see run-e2e.sh).
  export JAVA_TOOL_OPTIONS="$JAVA_TOOL_OPTIONS -Dplaza.e2e.desktop=true -Djava.util.prefs.userRoot=$PREFS -Dcodename1.arg.nativeTheme=native -Dcodename1.arg.desktop.titleBar=native"
  set +e
  ${RUNNER[@]+"${RUNNER[@]}"} "$MVN" -B -f "$EDITION/pom.xml" -pl common -am -Dcodename1.platform=javase -Ptest verify \
    2>&1 | tee "$DESKTOPLOG"
  STATUS=${PIPESTATUS[0]}
  set -e
  if ! passes "$DESKTOPLOG"; then
    echo "[plaza-python-e2e] the desktop pass did not report a passing test" >&2
    STATUS=1
  fi
  DESKTOP_SHOTS="admin-desktop-dashboard admin-desktop-user settings-desktop feed-desktop"
elif [ "$STATUS" -eq 0 ]; then
  echo "[plaza-python-e2e] not on Linux: the desktop pass was skipped"
fi

echo "[plaza-python-e2e] screenshots: $(find "$SHOTS" -name '*.png' | wc -l | tr -d ' ') in $SHOTS"
for shot in welcome register verify-phone analytics-consent feed-home feed-latest post compose people \
    groups notifications profile circle settings settings-hebrew settings-dark member-home-dark \
    settings-analytics moderator-reports report admin-dashboard admin-trends admin-users admin-reason \
    admin-user admin-network $DESKTOP_SHOTS; do
  if [ ! -f "$SHOTS/python-$shot.png" ]; then
    echo "[plaza-python-e2e] missing the $shot screenshot" >&2
    STATUS=1
  fi
done
if [ "$STATUS" -ne 0 ]; then
  echo "[plaza-python-e2e] failed; the end of the server's log:" >&2
  tail -n 60 "$LOG" >&2 || true
fi
exit "$STATUS"
