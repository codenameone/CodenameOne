#!/usr/bin/env bash
# Builds the sample ExtensionApplication into an unpacked extension, the way a JavaScript build
# does: translate it with ParparVM, then package it with the build engine's own code.
#
#   scripts/browser-extension-app/build.sh <out-dir>
#
# Needs core, parparvm and build-engine built (MAVEN_REPO_LOCAL names the local repository
# they were installed into; default ~/.m2/repository). Prints the extension directory.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
OUT=$(mkdir -p "$1" && cd "$1" && pwd)
JAVA_BIN=${JAVA_HOME:+$JAVA_HOME/bin/}
BUNDLE=$ROOT/maven/parparvm/target/bundle
CORE=$(ls "$ROOT"/maven/core/target/codenameone-core-*.jar | grep -v -e sources -e javadoc | head -1)
REPO=${MAVEN_REPO_LOCAL:-$HOME/.m2/repository}
rm -rf "$OUT/classes" "$OUT/appclasses" "$OUT/translated" "$OUT/build" "$OUT/harness"
mkdir -p "$OUT/classes" "$OUT/appclasses" "$OUT/build" "$OUT/harness"
(cd "$OUT/classes" && "${JAVA_BIN}jar" xf "$CORE" && "${JAVA_BIN}jar" xf "$BUNDLE/parparvm-java-api.jar")
cp -R "$ROOT/maven/parparvm/target/javascript-port-classes/." "$OUT/classes/"
"${JAVA_BIN}javac" -nowarn -encoding UTF-8 -source 8 -target 8 -cp "$CORE:$BUNDLE/JavaScriptPort.jar" \
    -d "$OUT/appclasses" $(find "$HERE/src" -name '*.java') 2>&1 | grep -v -e '^warning' -e bootstrap -e '^Note' || true
cp -R "$OUT/appclasses/." "$OUT/classes/"
"${JAVA_BIN}java" -Dcodename1.javascriptport.webapp="$ROOT/Ports/JavaScriptPort/src/main/webapp" \
    -cp "$BUNDLE/parparvm-compiler.jar" com.codename1.tools.translator.ByteCodeTranslator javascript \
    "$OUT/classes" "$OUT/translated" NotesExtMain com.example.notes Notes 1.0 ios none > "$OUT/translate.log" 2>&1 \
    || { tail -40 "$OUT/translate.log"; exit 1; }
DIST=$OUT/translated/dist/NotesExtMain-js
(cd "$ROOT/maven" && mvn -q -B -o -Dmaven.repo.local="$REPO" -pl build-engine dependency:build-classpath \
    -Dmdep.outputFile="$OUT/cp.txt" >/dev/null)
CP="$ROOT/maven/build-engine/target/classes:$(cat "$OUT/cp.txt")"
"${JAVA_BIN}javac" -nowarn -cp "$CP" -d "$OUT/harness" "$HERE/harness/com/codename1/builders/ExtHarness.java"
"${JAVA_BIN}java" -cp "$OUT/harness:$CP" com.codename1.builders.ExtHarness "$OUT/appclasses" "$OUT/build" "$DIST" >&2
echo "$OUT/build/Notes-extension"
