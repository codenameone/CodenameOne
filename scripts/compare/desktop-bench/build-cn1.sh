#!/usr/bin/env bash
# Compiles and translates the Codename One app on the host (JDK 8; core, linux port,
# JavaAPI and the translator built per scripts/embedded/README.md). Output: build/out/dist
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd); ROOT=$(cd "$HERE/../../.." && pwd)
B=$HERE/build; rm -rf "$B"; mkdir -p "$B/classes" "$B/cn1res" "$B/src"
cp "$HERE/cn1/src_BenchApp.java" "$B/src/BenchApp.java"; cp "$HERE/shared/records.json" "$B/cn1res/"
javac -source 1.8 -target 1.8 -cp "$ROOT/maven/core/target/classes:$ROOT/maven/linux/target/classes" -d "$B/classes" "$B/src/BenchApp.java"
CN1_EMBEDDED=false "$ROOT/scripts/embedded/translate.sh" "$B/classes" BenchApp "$B/out" "$B/cn1res"
