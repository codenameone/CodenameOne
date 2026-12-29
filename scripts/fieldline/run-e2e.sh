#!/usr/bin/env bash
#
# The end-to-end tests: starts the Fieldline server on the `test` profile, then
# runs the app's test suite against it in the Codename One simulator.
#
#   run-e2e.sh [--native] [--prebuilt]
#
#   --native     runs the tests against the compiled server
#   --prebuilt   uses the server as it was last built, without building it again
#
# The tests drive the real screens: they sign in as a technician and a
# dispatcher, register, and change the settings, while a second user acts
# through the API. They capture a few
# screens into target/e2e-shots and hold them against screenshots/, for those that
# have a golden there.
#
# Needs JAVA_HOME on JDK 17 or newer, and the Codename One artifacts this project
# builds against in the local Maven repository. The simulator needs a display:
# xvfb-run is used when there is one, which is what makes this run on a CI
# machine and in a container.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
MVN="${MVN:-mvn}"
PORT="${FIELDLINE_PORT:-18080}"
LOG="${FIELDLINE_SERVER_LOG:-$HERE/target/e2e-server.log}"
SHOTS="$HERE/target/e2e-shots"
MODE="--jvm"
BUILD=1
for arg in "$@"; do
  case "$arg" in
    --native) MODE="--native" ;;
    --prebuilt) BUILD=0 ;;
    *) echo "[fieldline-e2e] unknown option: $arg" >&2; exit 2 ;;
  esac
done

mkdir -p "$HERE/target"
rm -rf "$SHOTS"
mkdir -p "$SHOTS"

echo "[fieldline-e2e] java: $(java -version 2>&1 | head -1)"
if [ "$BUILD" = 1 ]; then
  "$HERE/backend/server.sh" build "$MODE"
fi

# The server keeps its data in a file for the length of the run, because some
# tests have it go away and come back (server(boolean) in E2e.java): a test asks
# by putting a file called "down" in CONTROL, and "is-down" says that it is.
# "stalled" is a server that takes every request and answers none.
CONTROL="$HERE/target/e2e-control"
DATA="$HERE/target/e2e.db"

answers() {
  curl -fs --max-time 5 -o /dev/null "http://localhost:$PORT/oauth2/jwks" 2>/dev/null
}

# Before anything is deleted: another run in this checkout uses the same files, also
# while its server is away.
OTHER="$(cat "$CONTROL/run" 2>/dev/null || true)"
# In a container each run has the same number, its own.
if [ -n "$OTHER" ] && [ "$OTHER" != "$$" ] && ps -p "$OTHER" -o args= 2>/dev/null | grep -q "run-e2e.sh"; then
  echo "[fieldline-e2e] another run is under way, as process $OTHER" >&2
  exit 1
fi
if answers; then
  echo "[fieldline-e2e] something else answers on port $PORT already" >&2
  exit 1
fi
rm -rf "$CONTROL"
rm -f "$DATA" "$DATA-wal" "$DATA-shm" "$DATA-journal"
mkdir -p "$CONTROL"
echo $$ >"$CONTROL/run"
: >"$LOG"

serve() {
  # Somebody else's server would pass for ours, and not stop when asked to.
  if answers; then
    echo "[fieldline-e2e] something else answers on port $PORT already" >>"$LOG"
    return 1
  fi
  CN1_DATASOURCE_URL="$DATA" CN1_PROFILE=test "$HERE/backend/server.sh" run "$MODE" --prebuilt \
    --port "$PORT" >>"$LOG" 2>&1 &
  SERVER_PID=$!
  for _ in $(seq 1 450); do
    kill -0 "$SERVER_PID" 2>/dev/null || return 1
    if answers; then
      return 0
    fi
    sleep 0.2
  done
  stop_server
  return 1
}

stop_server() {
  kill -CONT "$SERVER_PID" >/dev/null 2>&1 || true
  kill "$SERVER_PID" >/dev/null 2>&1 || true
  wait "$SERVER_PID" 2>/dev/null || true
}

supervise() {
  trap 'stop_server; exit 0' TERM
  serve || { touch "$CONTROL/failed"; exit 1; }
  touch "$CONTROL/ready"
  while :; do
    if [ -e "$CONTROL/down" ] && [ ! -e "$CONTROL/is-down" ]; then
      stop_server
      touch "$CONTROL/is-down"
    elif [ ! -e "$CONTROL/down" ] && [ -e "$CONTROL/is-down" ]; then
      serve || { touch "$CONTROL/failed"; exit 1; }
      rm -f "$CONTROL/is-down"
    elif [ -e "$CONTROL/stalled" ] && [ ! -e "$CONTROL/is-stalled" ]; then
      # One that is gone would otherwise end this loop without a word.
      kill -STOP "$SERVER_PID" || { touch "$CONTROL/failed"; exit 1; }
      touch "$CONTROL/is-stalled"
    elif [ ! -e "$CONTROL/stalled" ] && [ -e "$CONTROL/is-stalled" ]; then
      kill -CONT "$SERVER_PID" || { touch "$CONTROL/failed"; exit 1; }
      rm -f "$CONTROL/is-stalled"
    fi
    sleep 0.2
  done
}

echo "[fieldline-e2e] starting the server on port $PORT"
supervise &
SUPERVISOR=$!
cleanup() {
  kill "$SUPERVISOR" >/dev/null 2>&1 || true
  wait "$SUPERVISOR" 2>/dev/null || true
}
trap cleanup EXIT

while [ ! -e "$CONTROL/ready" ] && [ ! -e "$CONTROL/failed" ] && kill -0 "$SUPERVISOR" 2>/dev/null; do
  sleep 0.2
done
if [ ! -e "$CONTROL/ready" ]; then
  echo "[fieldline-e2e] the server did not start; its log:" >&2
  cat "$LOG" >&2 || true
  exit 1
fi

RUNNER=()
if command -v xvfb-run >/dev/null 2>&1; then
  RUNNER=(xvfb-run -a -s "-screen 0 1280x1024x24")
fi

# The simulator is a JVM the build forks, and JAVA_TOOL_OPTIONS is what reaches
# it: where the server is, where the captures go and where the goldens are.
# The heap is given a ceiling too. Left alone a JVM takes a quarter of the
# machine's memory before it collects anything, which on a shared runner is
# enough to have the kernel end it between two tests.
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Xmx768m -Dfieldline.server.url=http://localhost:$PORT -Dfieldline.control.dir=$CONTROL -Dfieldline.shots.dir=$SHOTS -Dfieldline.goldens.dir=$HERE/screenshots"

set +e
${RUNNER[@]+"${RUNNER[@]}"} "$MVN" -B -f "$HERE/pom.xml" -Dcodename1.platform=javase -Ptest verify
STATUS=$?
set -e

# The second pass: the same tests with the simulator as a desktop window and
# not a phone, which is where the admin console is laid out side by side and
# wears the platform's own theme. Each test knows which pass it is for and
# passes untouched in the other (E2e.desktop()).
#
# The simulator is a desktop when its "desktopSkin" preference says so; there
# is no switch for it on the command line. Java keeps preferences in files only
# on Linux, where java.util.prefs.userRoot can point them at a directory of
# this run's own -- so that is where this pass runs, which covers CI and a
# container. Elsewhere it would mean rewriting the developer's own simulator
# preferences, and it is skipped with a word.
if [ "$STATUS" -eq 0 ] && [ "$(uname -s)" = "Linux" ]; then
  PREFS="$HERE/target/e2e-desktop-prefs"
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
  echo "[fieldline-e2e] the desktop pass"
  # The last two are the project's own build hints, from
  # common/codenameone_settings.properties. A packaged desktop app is given
  # them by its launcher; a test run starts the simulator in
  # common/target/cn1-reports, from where it does not find the project's
  # settings, so it has to be told.
  export JAVA_TOOL_OPTIONS="$JAVA_TOOL_OPTIONS -Dfieldline.e2e.desktop=true -Djava.util.prefs.userRoot=$PREFS -Dcodename1.arg.nativeTheme=native -Dcodename1.arg.desktop.titleBar=native"
  set +e
  ${RUNNER[@]+"${RUNNER[@]}"} "$MVN" -B -f "$HERE/pom.xml" -Dcodename1.platform=javase -Ptest verify
  STATUS=$?
  set -e
elif [ "$STATUS" -eq 0 ]; then
  echo "[fieldline-e2e] not on Linux: the desktop pass was skipped"
fi

if [ "$STATUS" -ne 0 ]; then
  echo "[fieldline-e2e] the tests failed; the end of the server's log:" >&2
  tail -n 80 "$LOG" >&2 || true
  exit "$STATUS"
fi
echo "[fieldline-e2e] passed; captures are in $SHOTS"
