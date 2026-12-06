#!/usr/bin/env bash
# Records the gameplay demo with sound into the directory given (default
# target/demo). Runs on a desktop with a display: the simulator's recorder
# films its own window. Preferences are kept in memory for the run
# (MemoryPreferences), so the developer's own simulator settings are untouched.
#
#   record-demo.sh [dir] [seconds]
#
# With seconds, it records only that long at the cash table: a quick look at
# the motion without the whole tour.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
OUT="$(mkdir -p "${1:-$HERE/target/demo}" && cd "${1:-$HERE/target/demo}" && pwd)"
SECONDS_ONLY="${2:-0}"
MVN="${MVN:-mvn}"
PORT="${TELLS_PORT:-18091}"
LOG="$HERE/target/demo-server.log"
mkdir -p "$HERE/target"

"$HERE/backend/server.sh" build
CN1_PROFILE=test "$HERE/backend/server.sh" run --prebuilt --port "$PORT" >"$LOG" 2>&1 &
SERVER_PID=$!
trap 'kill "$SERVER_PID" >/dev/null 2>&1 || true; wait "$SERVER_PID" 2>/dev/null || true' EXIT
for _ in $(seq 1 90); do
  curl -fs -o /dev/null "http://localhost:$PORT/oauth2/jwks" 2>/dev/null && break
  kill -0 "$SERVER_PID" 2>/dev/null || { cat "$LOG" >&2; exit 1; }
  sleep 1
done

JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Xmx2560m -Dtells.server.url=http://localhost:$PORT -Dtells.demo.dir=$OUT -Dtells.demo.seconds=$SECONDS_ONLY -Dtells.e2e.only=DemoVideoTest -Djava.util.prefs.PreferencesFactory=com.codenameone.examples.tells.MemoryPreferences" \
  "$MVN" -B -f "$HERE/pom.xml" -Dcodename1.platform=javase -Ptest verify
# The captions are burned in afterwards, as real type (tools/finish-demo.py).
if [ -f "$OUT/tells-demo-raw.mp4" ] && [ -f "$OUT/tells-demo-captions.txt" ]; then
  python3 -I "$HERE/tools/finish-demo.py" "$OUT/tells-demo-raw.mp4" "$OUT/tells-demo-captions.txt" "$OUT/tells-demo.mp4"
fi
ls -l "$OUT"
