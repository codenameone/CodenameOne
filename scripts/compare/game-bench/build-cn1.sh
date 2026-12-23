#!/usr/bin/env bash
# Compiles and translates the Codename One game on the host (JDK 8; core, linux port, JavaAPI
# and the translator built per scripts/embedded/README.md). Output: build/out/dist
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd); ROOT=$(cd "$HERE/../../.." && pwd)
B=$HERE/build; rm -rf "$B"; mkdir -p "$B/classes" "$B/cn1res" "$B/src"
cp "$HERE/cn1/BenchGame.java" "$B/src/BenchGame.java"; echo x > "$B/cn1res/placeholder.txt"
javac -source 1.8 -target 1.8 -cp "$ROOT/maven/core/target/classes:$ROOT/maven/linux/target/classes" -d "$B/classes" "$B/src/BenchGame.java"
CN1_EMBEDDED=false "$ROOT/scripts/embedded/translate.sh" "$B/classes" BenchGame "$B/out" "$B/cn1res"
