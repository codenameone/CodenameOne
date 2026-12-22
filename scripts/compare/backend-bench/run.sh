#!/bin/bash
# Codename One Java backend vs Actix Web (Rust): the same tiny JSON service on both sides.
#   run.sh [rounds]     (default 5)    writes results.json (RESULTS.md is written by hand from it)
# Needs: cargo, JDK 8 (JDK_8_HOME), Maven, podman (linux/arm64 VM) with a localhost/cn1-headless image
# (scripts/embedded/bench/headless/Containerfile: oha, python3, taskset), a musl sysroot for
# cn1:backend-package (vm/backend/tools/musl-sysroot.sh arm64 ~/.codenameone/sysroot/musl-arm64) and
# codenameone-backend + codenameone-maven-plugin 8.0-SNAPSHOT installed in maven/.m2-repo.
# Maven uses the checkout's own repo, never ~/.m2, and only in this prepare step: the timed loops run no Maven.
set -e
cd "$(dirname "$0")"
export JAVA_HOME="${JDK_8_HOME:?set JDK_8_HOME to a JDK 8 home}"
export PATH="$JAVA_HOME/bin:$PATH"
export CN1_REPO="$(cd ../../.. && pwd)/maven/.m2-repo"
export CARGO_TARGET_DIR="$PWD/actix/target"
export WORK="${WORK:-$(mktemp -d "${TMPDIR:-/tmp}/bb-XXXXXX")}"; mkdir -p "$WORK/bin" "$WORK/share"
MVN="mvn -o -q -B -Dmaven.repo.local=$CN1_REPO"
( cd cn1
  $MVN test-compile dependency:build-classpath -Dmdep.outputFile="$WORK/cptest.txt" -Dmdep.includeScope=test
  $MVN dependency:build-classpath -Dmdep.outputFile="$WORK/cp.txt" -Dmdep.includeScope=runtime
  # Linux (static musl arm64) servers, built once. The second carries Realtime.setMemoryLimit(96 MB)
  # in a static initializer of the Api class (the generated main is not nameable from user code).
  PK="$MVN -DskipTests -Dcn1.backend.target=musl-arm64 package com.codenameone:codenameone-maven-plugin:8.0-SNAPSHOT:backend-package"
  $PK; cp target/hellobench "$WORK/bin/cn1"
  cp src/main/java/bench/Api.java "$WORK/Api.orig"
  python3 -I - <<'PY'
p="src/main/java/bench/Api.java"; s=open(p).read()
open(p,"w").write(s.replace("public class Api {","public class Api {\n    static { com.codename1.realtime.Realtime.getInstance().setMemoryLimit(96L * 1024L * 1024L); }\n",1))
PY
  $PK; cp target/hellobench "$WORK/bin/cn1-limit"; cp "$WORK/Api.orig" src/main/java/bench/Api.java )
podman run --rm -v "$PWD/actix:/src:ro" -v "$WORK/bin:/out" localhost/cn1-headless \
  sh -c 'cp -r /src /work && cd /work && cargo build --release -q && cp target/release/hellobench /out/actix'
exec python3 -I bench.py "${1:-5}"
