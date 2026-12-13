#!/usr/bin/env bash
# Transpiles every Python twin of the developer guide's Java snippets
# (docs/demos/common/src/main/python/developer_guide/snippets) and compiles the
# result against Codename One, so a twin the guide shows is code that builds.
# The demos build does the same through the transpile-python goal; this is the
# fast loop for writing twins.
#
# Needs core, python-runtime and python-transpiler installed in the checkout's
# repository (maven/.m2-repo, or MAVEN_REPO_LOCAL) and JDK 17+ on JAVA_HOME.
#
# Usage: check-python-twins.sh [twin.py ...]   (default: every twin)
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
REPO="${MAVEN_REPO_LOCAL:-${ROOT}/maven/.m2-repo}"
V="${CN1_VERSION:-8.0-SNAPSHOT}"
jar() { echo "${REPO}/com/codenameone/$1/${V}/$1-${V}.jar"; }
CORE="$(jar codenameone-core)"; RUNTIME="$(jar codenameone-python-runtime)"; TRANSPILER="$(jar codenameone-python-transpiler)"
for j in "$CORE" "$RUNTIME" "$TRANSPILER"; do
  [ -f "$j" ] || { echo "Missing $j -- install it into ${REPO} first." >&2; exit 2; }
done
SNIPPETS="${ROOT}/docs/demos/common/src/main/python/developer_guide/snippets"
WORK="$(mktemp -d "${TMPDIR:-/tmp}/cn1-python-twins.XXXXXX")"
trap '[ -n "${KEEP_WORK:-}" ] || rm -rf "$WORK"' EXIT
mkdir -p "$WORK/src/developer_guide/snippets" "$WORK/java" "$WORK/classes"
touch "$WORK/src/developer_guide/__init__.py"
if [ $# -gt 0 ]; then
  cp "$SNIPPETS/__init__.py" "$@" "$WORK/src/developer_guide/snippets/"
else
  cp "$SNIPPETS"/*.py "$WORK/src/developer_guide/snippets/"
fi
if LC_ALL=C grep -n '[^[:print:][:space:]]' "$WORK"/src/developer_guide/snippets/*.py >&2; then
  echo "FAILED: twins must be ASCII; write \\uXXXX escapes" >&2
  exit 1
fi
CP="${CORE}:${RUNTIME}"
java -cp "${TRANSPILER}" com.codename1.python.transpiler.api.Main -cp "$CP" "$WORK/src" "$WORK/java"
find "$WORK/java" -name '*.java' > "$WORK/sources.txt"
if ! javac -nowarn -encoding UTF-8 -proc:none -cp "$CP" -d "$WORK/classes" "@$WORK/sources.txt" > "$WORK/javac.log" 2>&1; then
  grep -v '^Note:' "$WORK/javac.log" | head -40 >&2
  echo "FAILED: transpiled twins do not compile" >&2
  exit 1
fi
# The device's java.* (vm/JavaAPI's API, as the java-runtime jar), so a twin
# may use java.util.Date but not a JDK class no device has.
JAVA_RUNTIME="${REPO}/com/codenameone/java-runtime/${V}/java-runtime-${V}.jar"
[ -f "$JAVA_RUNTIME" ] || { echo "Missing $JAVA_RUNTIME -- install it into ${REPO} first." >&2; exit 2; }
python3 "${ROOT}/scripts/developer-guide/lint-python-twins.py" "${CP}:${JAVA_RUNTIME}" "$WORK"/src/developer_guide/snippets/*.py
python3 "${ROOT}/scripts/developer-guide/snippet-twin-coverage.py" --language python --summary
echo "Python twins OK: $(grep -c . "$WORK/sources.txt") generated sources compiled."
