#!/bin/bash
# Builds the Design Import tool against this working tree and runs it.
#
#   ./design-import.sh                         the desktop app, run from inside a Codename One
#                                              project or with DESIGNIMPORT_PROJECT set (set DESIGNIMPORT_MCP_PORT to
#                                              also serve MCP on a loopback port)
#   ./design-import.sh DESIGN OUT_DIR [Class]  headless: import, emit into OUT_DIR, write
#                                              preview.png and design.png, print the score
#   ./design-import.sh --script ops.json       headless: play [{op, args}] and print results
#   ./design-import.sh --mcp-stdio             headless MCP server on stdin/stdout
#   ./design-import.sh --mcp-smoke             checks the MCP server answers a real session
#
# Builds against the checkout's own Maven repository, never ~/.m2 (see CLAUDE.md).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
REPO="${MAVEN_REPO_LOCAL:-$ROOT/maven/.m2-repo}"
export MAVEN_OPTS="${MAVEN_OPTS:-} -Dmaven.repo.local=$REPO"
# shellcheck disable=SC1091
# Only when no working JDK is set: env.sh names a workstation's own JDK paths, and on a CI
# runner it would replace a valid JAVA_HOME with one that does not exist there.
if [ -z "${JAVA_HOME:-}" ] || [ ! -x "${JAVA_HOME}/bin/java" ]; then
  source "$ROOT/tools/env.sh" >/dev/null 2>&1 || true
fi

# The project the forms go into: where the script was started, unless DESIGNIMPORT_PROJECT says.
PROJECT="${DESIGNIMPORT_PROJECT:-$PWD}"
cd "$HERE"
if [ "${DESIGNIMPORT_SKIP_BUILD:-}" != "1" ]; then
  mvn -B -q ${DESIGNIMPORT_MVN_OFFLINE--o} install -DskipTests -Dmaven.repo.local="$REPO" >&2
fi
CP_FILE="$HERE/javase/target/designimport.classpath"
(cd javase && mvn -B -q ${DESIGNIMPORT_MVN_OFFLINE--o} dependency:build-classpath -Dmdep.outputFile="$CP_FILE" -Dmaven.repo.local="$REPO" >&2)
CP="$HERE/javase/target/classes:$(cat "$CP_FILE")"

if [ "${1:-}" = "--mcp-smoke" ]; then
  DESIGN="$ROOT/docs/developer-guide/sketch/new-gui-builder-drag-button.sketch"
  OUT="$(mktemp -d)"
  trap 'rm -rf "$OUT"' EXIT
  {
    printf '%s\n' '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05","capabilities":{},"clientInfo":{"name":"smoke","version":"1"}}}' \
      '{"jsonrpc":"2.0","method":"notifications/initialized"}' \
      '{"jsonrpc":"2.0","id":2,"method":"tools/list"}' \
      "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"designimport_open\",\"arguments\":{\"path\":\"$DESIGN\"}}}" \
      '{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"designimport_run","arguments":{}}}' \
      '{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"designimport_score","arguments":{}}}'
    sleep "${DESIGNIMPORT_SMOKE_WAIT:-30}"
  } | java -Djava.awt.headless=true -cp "$CP" com.codename1.designimport.DesignImportCli --mcp-stdio >"$OUT/out" 2>"$OUT/err" &
  PID=$!
  # Bounded: a server that ignores the closed stream must not hang the check.
  ( sleep $(( ${DESIGNIMPORT_SMOKE_WAIT:-30} + 30 )); pkill -f "DesignImportCli --mcp-stdio" 2>/dev/null ) &
  KILLER=$!
  wait "$PID" || true
  kill "$KILLER" 2>/dev/null || true
  wait "$KILLER" 2>/dev/null || true
  python3 - "$OUT/out" <<'PY'
import json, sys
seen = {}
for line in open(sys.argv[1]):
    line = line.strip()
    if not line:
        continue
    msg = json.loads(line)  # anything but JSON-RPC on stdout breaks a client
    seen[msg.get("id")] = msg.get("result", {})
names = {t["name"] for t in seen.get(2, {}).get("tools", [])}
missing = {"designimport_" + o for o in "open frames options run tree issues set resolve preview score emit".split()} - names
assert not missing, "tools missing: %s" % sorted(missing)
for i in (3, 4, 5):
    body = json.loads(seen[i]["content"][0]["text"])
    assert body.get("success"), "call %d failed: %s" % (i, body)
score = json.loads(seen[5]["content"][0]["text"])["fidelity"]
print("mcp smoke ok: %d tools, layout %.2f, pixels %.2f" % (len(names), score["layoutOverlap"], score["pixelSimilarity"]))
PY
  exit 0
fi

if [ $# -gt 0 ]; then
  exec java -Djava.awt.headless=true -cp "$CP" com.codename1.designimport.DesignImportCli "$@"
fi
exec java ${DESIGNIMPORT_MCP_PORT:+-Ddesignimport.mcp.port=$DESIGNIMPORT_MCP_PORT} -Ddesignimport.project="$PROJECT" -cp "$CP" com.codename1.designimport.DesignImportLauncher
