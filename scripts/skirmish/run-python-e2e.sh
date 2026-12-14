#!/usr/bin/env bash
#
# Runs the Python edition of Skirmish against a real server.
#
# Assembles the edition (scripts/python-template.py: this project with the
# client written in Python, from python/), builds the server, starts it with
# the test profile and runs the edition's journey test (python-test/) in the
# simulator: every screen a player, a forger and an admin reach. The
# screenshots land in target/python-e2e-shots as python-<name>.png.
#
#   run-python-e2e.sh [--prebuilt] [--python-server]
#
# --python-server runs the journey against the server written in Python
# (python-backend/: Flask and SQLAlchemy, the game socket on FastAPI)
# instead of the Java one: scripts/python-backend/build.sh compiles the
# server to a native binary with the app kit's backend jar (push) and the
# shared module's jar (the game's rules) linked in, and the binary serves
# with the test profile. The transpiler runs on JAVA17_HOME (else JAVA_HOME)
# and the native build on JDK_8_HOME. Screenshots go to
# target/python-e2e-pyserver-shots. With --prebuilt it reuses
# target/skirmish-python-server.
#
# Needs codenameone-python-runtime, codenameone-python-transpiler and
# java-runtime installed in the Maven repository the build reads, beside what
# run-e2e.sh needs. On Linux the simulator runs under xvfb-run when installed.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
MVN="${MVN:-mvn}"
PORT="${SKIRMISH_PORT:-18102}"
LOG="$HERE/target/python-e2e-server.log"
TESTLOG="$HERE/target/python-e2e-test.log"
SHOTS="$HERE/target/python-e2e-shots"
EDITION="$HERE/target/python-edition"
BUILD=1
PYSERVER=0
PYBIN="$HERE/target/skirmish-python-server"
for arg in "$@"; do
  case "$arg" in
    --prebuilt) BUILD=0 ;;
    --python-server) PYSERVER=1 ;;
    *) echo "[skirmish-python-e2e] unknown option: $arg" >&2; exit 2 ;;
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
python3 "$ROOT/scripts/python-template.py" skirmish "$EDITION"

if [ "$PYSERVER" = 1 ]; then
  if [ "$BUILD" = 1 ]; then
    REPO="$("$MVN" -B -q -f "$HERE/pom.xml" help:evaluate -Dexpression=settings.localRepository -DforceStdout)"
    # The game's rules are the shared module, which the server calls as Java.
    JAVA_HOME="${JAVA17_HOME:-$JAVA_HOME}" "$MVN" -B -q -f "$HERE/pom.xml" -Dcodename1.platform=backend \
      -pl shared package -DskipTests
    # build.sh runs the transpiler on JDK 17 and the native build on JDK 8.
    # The app kit's push senders are what the server sends with.
    CN1_PY_EXTRA_JARS="$REPO/com/codenameone/cn1-app-kit-backend/8.0-SNAPSHOT/cn1-app-kit-backend-8.0-SNAPSHOT.jar:$HERE/shared/target/skirmish-shared-1.0-SNAPSHOT.jar" \
      JAVA17_HOME="${JAVA17_HOME:-$JAVA_HOME}" JAVA_HOME="${JDK_8_HOME:-$JAVA_HOME}" \
      "$ROOT/scripts/python-backend/build.sh" "$HERE/python-backend" "$PYBIN" "$REPO"
  fi
  echo "[skirmish-python-e2e] starting the Python server on port $PORT"
  CN1_PROFILE=test CN1_SERVER_PORT="$PORT" "$PYBIN" "$PORT" >"$LOG" 2>&1 &
  SERVER_PID=$!
else
  if [ "$BUILD" = 1 ]; then
    "$HERE/backend/server.sh" build
  fi
  echo "[skirmish-python-e2e] starting the server on port $PORT"
  CN1_PROFILE=test "$HERE/backend/server.sh" run --prebuilt --port "$PORT" >"$LOG" 2>&1 &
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
  echo "[skirmish-python-e2e] the server did not start; its log:" >&2
  cat "$LOG" >&2 || true
  exit 1
fi

RUNNER=()
if command -v xvfb-run >/dev/null 2>&1; then
  RUNNER=(xvfb-run -a -s "-screen 0 1280x1024x24")
fi

export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Xmx1536m -Dskirmish.server.url=http://localhost:$PORT -Dskirmish.shots.dir=$SHOTS"
set +e
${RUNNER[@]+"${RUNNER[@]}"} "$MVN" -B -f "$EDITION/pom.xml" -pl common -am -Dcodename1.platform=javase -Ptest verify \
  2>&1 | tee "$TESTLOG"
STATUS=${PIPESTATUS[0]}
set -e

# A green build is not enough: a run that found no test, or never reached
# the runner, passes too. The simulator's runner prints how many passed.
passed=$(sed -n 's/.*All tests passed\. Total \([0-9][0-9]*\) tests passed.*/\1/p' "$TESTLOG" | tail -1)
if [ -z "$passed" ] || [ "$passed" -lt 1 ]; then
  echo "[skirmish-python-e2e] the test runner did not report a passing test" >&2
  STATUS=1
fi

echo "[skirmish-python-e2e] screenshots: $(find "$SHOTS" -name '*.png' | wc -l | tr -d ' ') in $SHOTS"
for shot in signin register-name tutorial-first-visit home deck settings friends forge-home forge-pack \
    forge-mission-story forge-editor forge-arena forge-card forge-mission-editor online-battle admin-overview \
    admin-promote admin-flags admin-player battle finale-sweep finale replay result shop tutorial-welcome \
    tutorial-towers tutorial-pick tutorial-drag tutorial-defend tutorial-spell tutorial-free reward-levelup; do
  if [ ! -f "$SHOTS/python-$shot.png" ]; then
    echo "[skirmish-python-e2e] missing the $shot screenshot" >&2
    STATUS=1
  fi
done

# The second pass, as run-e2e.sh's: the simulator as a desktop window, where
# the admin console is a side bar and a page. The simulator is a desktop when
# its "desktopSkin" preference says so, and Java keeps preferences in files
# of this run's own only on Linux; elsewhere the pass is skipped with a word.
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
  echo "[skirmish-python-e2e] the desktop pass"
  export JAVA_TOOL_OPTIONS="$JAVA_TOOL_OPTIONS -Dskirmish.e2e.desktop=true -Djava.util.prefs.userRoot=$PREFS -Dcodename1.arg.desktop.titleBar=native"
  set +e
  ${RUNNER[@]+"${RUNNER[@]}"} "$MVN" -B -f "$EDITION/pom.xml" -pl common -am -Dcodename1.platform=javase -Ptest verify \
    2>&1 | tee "$TESTLOG.desktop"
  STATUS=${PIPESTATUS[0]}
  set -e
  passed=$(sed -n 's/.*All tests passed\. Total \([0-9][0-9]*\) tests passed.*/\1/p' "$TESTLOG.desktop" | tail -1)
  if [ -z "$passed" ] || [ "$passed" -lt 1 ]; then
    echo "[skirmish-python-e2e] the desktop pass did not report a passing test" >&2
    STATUS=1
  fi
  for shot in desktop-admin-overview desktop-admin-reports desktop-admin-query desktop-admin-pipelines \
      desktop-admin-pipeline-edit desktop-admin-promote desktop-admin-broadcast desktop-admin-broadcast-confirm \
      desktop-admin-spotlight desktop-home-spotlight; do
    if [ ! -f "$SHOTS/python-$shot.png" ]; then
      echo "[skirmish-python-e2e] missing the $shot screenshot" >&2
      STATUS=1
    fi
  done
elif [ "$STATUS" -eq 0 ]; then
  echo "[skirmish-python-e2e] not on Linux: the desktop pass was skipped"
fi
if [ "$STATUS" -ne 0 ]; then
  echo "[skirmish-python-e2e] failed; the end of the server's log:" >&2
  tail -n 60 "$LOG" >&2 || true
fi
exit "$STATUS"
