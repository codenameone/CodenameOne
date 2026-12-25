#!/usr/bin/env bash
# Builds Quantum Office for the browser, serves it from its own backend and drives it
# with Playwright: the file list loads, a new document takes typed text, a spreadsheet takes
# a value, nothing throws. Needs node with Playwright (scripts/ has the package.json).
#
#   apps/office/run-web-e2e.sh [--prebuilt]
#
# MAVEN_OPTS should name a local repository, such as -Dmaven.repo.local=$PWD/.m2-repo.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
PORT="${OFFICE_WEB_PORT:-18093}"
OUT="${OFFICE_WEB_OUT:-$HERE/target/web-e2e}"
# The native server binary by default, which is what deploys (it needs clang);
# OFFICE_SERVER_MODE=jvm serves from the JDK instead, for a quick local run.
SERVER_MODE="${OFFICE_SERVER_MODE:-native}"
LOG="$OUT/server.log"
PREBUILT=0
for arg in "$@"; do
  case "$arg" in
    --prebuilt) PREBUILT=1 ;;
    *) echo "[office-web] unknown argument $arg" >&2; exit 2 ;;
  esac
done
if ! command -v node >/dev/null 2>&1; then
  echo "[office-web] node is not on the PATH; the browser is driven with Playwright" >&2
  exit 2
fi
rm -rf "$OUT"
mkdir -p "$OUT"

if [ "$PREBUILT" = 0 ]; then
  "$HERE/backend/server.sh" build --"$SERVER_MODE" --web
fi
if [ ! -f "$HERE/backend/target/webapp/index.html" ]; then
  echo "[office-web] no web app is staged in backend/target/webapp" >&2
  exit 1
fi

echo "[office-web] starting the server on port $PORT"
CN1_PROFILE=test "$HERE/backend/server.sh" run --"$SERVER_MODE" --prebuilt --port "$PORT" >"$LOG" 2>&1 &
SERVER_PID=$!
cleanup() {
  kill "$SERVER_PID" >/dev/null 2>&1 || true
  wait "$SERVER_PID" 2>/dev/null || true
}
trap cleanup EXIT

ready=0
for _ in $(seq 1 90); do
  if curl -fs -o /dev/null "http://localhost:$PORT/.well-known/cn1-office" 2>/dev/null; then
    ready=1
    break
  fi
  if ! kill -0 "$SERVER_PID" 2>/dev/null; then
    break
  fi
  sleep 1
done
if [ "$ready" != "1" ]; then
  echo "[office-web] the server did not start; its log:" >&2
  tail -40 "$LOG" >&2 || true
  exit 1
fi

# The website at /, the app beneath it at /app/
for path in / /app/; do
  headers="$(curl -fsS -D - -o /dev/null "http://localhost:$PORT$path")" || {
    echo "[office-web] FAILED: the server did not answer at $path" >&2; exit 1; }
  echo "$headers" | grep -qi '^content-type: text/html' || {
    echo "[office-web] FAILED: $path is not served as a page" >&2; exit 1; }
done

set +e
URL="http://localhost:$PORT/app/" OUT="$OUT" node "$HERE/web-e2e.mjs"
STATUS=$?
set -e
if [ "$STATUS" != 0 ]; then
  echo "[office-web] the server's log ends:" >&2
  tail -30 "$LOG" >&2 || true
fi
exit "$STATUS"
