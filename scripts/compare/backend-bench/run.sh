#!/bin/bash
# Codename One Java backend vs Actix Web (Rust): the same tiny JSON service on both sides.
#   run.sh [rounds]     (default 5)    writes results.json and RESULTS.md
# Needs: cargo, JDK 8 (JDK_8_HOME), Maven, clang, and a checkout whose
# codenameone-backend + codenameone-maven-plugin 8.0-SNAPSHOT are installed in maven/.m2-repo.
# Maven uses the checkout's own repo, never ~/.m2. Both arms are interleaved every round.
set -e
cd "$(dirname "$0")"
export JAVA_HOME="${JDK_8_HOME:?set JDK_8_HOME to a JDK 8 home}"
export PATH="$JAVA_HOME/bin:$PATH"
export CN1_REPO="$(cd ../../.. && pwd)/maven/.m2-repo"
export CARGO_TARGET_DIR="$PWD/actix/target"
command -v ab >/dev/null || { echo "needs ApacheBench (ab)"; exit 1; }
exec python3 -I bench.py "${1:-5}"
