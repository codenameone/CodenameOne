#!/bin/bash
# Builds a Python web application (Flask or FastAPI) as a native backend
# binary: Python -> Java -> bytecode, then vm/backend/build.sh translates it
# with the backend runtime and its HTTP server into C and compiles it.
#
#   build.sh [--jvm] <dir with src/main.py> <out binary> [maven repo]
#
# --jvm stops before the native build and writes <out> as a launcher that
# runs the same application on a JVM (JAVA17_HOME) over the backend jar's
# JavaSE runtime: no clang, no translator, seconds to build. What
# e2e-test.sh drives.
#
# The application serves itself the usual way -- `app.run(port=...)` or
# `uvicorn.run(app, ...)` -- and the transpiler bridges that to the backend's
# HttpServer because the backend is on the class path.
#
# Inputs come from the checkout's own Maven repository (third argument, else
# <repo>/.m2-repo). Install them first:
#
#   cd maven && mvn -Dmaven.repo.local=$(pwd)/../.m2-repo -pl core,python-transpiler,backend -am install -DskipTests
#   JAVA_HOME=$JAVA17_HOME mvn -Dmaven.repo.local=$(pwd)/../.m2-repo -Pflutter-modules -pl python-runtime install -DskipTests
#   mvn -Dmaven.repo.local=$(pwd)/../.m2-repo -f ../vm/pom.xml -pl JavaAPI,ByteCodeTranslator -am install -DskipTests
#
# CN1_PY_EXTRA_JARS: Java libraries the application imports under `java.`
# (a template's shared REST contract and game rules, say), separated by
# colons. They are on the transpiler's and javac's class path and are
# shipped inside the server, the native binary and the --jvm launcher alike.
#
# Needs JAVA17_HOME (javac for the generated code) and JDK_8_HOME or
# JAVA_HOME (the backend build and the translator), and clang.
set -e
JVM=0
if [ "$1" = "--jvm" ]; then JVM=1; shift; fi
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
APP="$(cd "${1:?usage: build.sh <app dir> <out binary> [maven repo]}" && pwd)"
OUT="${2:?usage: build.sh <app dir> <out binary> [maven repo]}"
case "$OUT" in /*) ;; *) OUT="$(pwd)/$OUT" ;; esac
M2="${3:-$REPO/.m2-repo}"
J17="${JAVA17_HOME:?set JAVA17_HOME}"
art() { echo "$M2/$1/$2/$3/$2-$3.jar"; }
CORE=$(art com/codenameone codenameone-core 8.0-SNAPSHOT)
RUNTIME=$(art com/codenameone codenameone-python-runtime 8.0-SNAPSHOT)
TRANSPILER=$(art com/codenameone codenameone-python-transpiler 8.0-SNAPSHOT)
BACKEND=$(art com/codenameone codenameone-backend 8.0-SNAPSHOT)
ENGINE=$(art com/codenameone codenameone-build-engine 8.0-SNAPSHOT)
ASM=$(art org/ow2/asm asm 9.8)
JAVAAPI=$(art com/codename1/parparvm JavaAPI 1.0-SNAPSHOT)
for j in "$CORE" "$RUNTIME" "$TRANSPILER" "$BACKEND" "$JAVAAPI" "$ENGINE" "$ASM"; do
    [ -f "$j" ] || { echo "missing $j -- install it (see the header of this script)" >&2; exit 1; }
done
EXTRA="${CN1_PY_EXTRA_JARS:-}"
IFS=: read -r -a EXTRA_JARS <<< "$EXTRA"
for j in ${EXTRA_JARS[@]+"${EXTRA_JARS[@]}"}; do
    [ -f "$j" ] || { echo "CN1_PY_EXTRA_JARS names $j, which does not exist" >&2; exit 1; }
done

W="$APP/target/backend"
mkdir -p "$W"
W="$(cd "$W" && pwd)"
GEN="$W/gen"
CLASSES="$W/classes"
DEMO="$W/demo"
mkdir -p "$GEN" "$CLASSES" "$DEMO"
# CN1_PY_VT_STACK: the C stack a request's virtual thread gets, as the
# codename1.arg.python.virtualThreadStack build hint takes it (2MB, 512KB,
# bytes). Unset keeps the transpiler's 1MB. The runtime is on the class
# path the transpiler reads: a Python class implementing a Java interface
# (Lingo's certificate signer) is generated over its JavaBridge.
"$J17/bin/java" -cp "$TRANSPILER" com.codename1.python.transpiler.api.Main -cp "$JAVAAPI:$CORE:$BACKEND:$RUNTIME${EXTRA:+:$EXTRA}" \
    ${CN1_PY_VT_STACK:+-vtstack "$CN1_PY_VT_STACK"} "$APP/src" "$GEN" main
[ -f "$GEN/com/codename1/generated/python/BackendServer.java" ] || {
    echo "the application does not serve anything (no Flask/FastAPI run): nothing to build" >&2; exit 1; }
mkdir -p "$GEN/com/pybackend"
cat > "$GEN/com/pybackend/PyBackendMain.java" <<JAVA
package com.pybackend;

public class PyBackendMain {
    public static void main(String[] args) {
        // Module code runs before app.run() reaches the server, and a module
        // that draws a secret or a digest at import (secrets, hashlib) needs
        // the class library's host already installed.
        com.codename1.backend.Backend.prepareRuntime();
        com.codename1.python.runtime.Py.setArgv("main", args);
        System.exit(com.codename1.generated.python.PythonModules.runMain());
    }
}
JAVA
# The runtime, the one core package it uses, and the host file system shim.
# PyImageNative is PIL's client engine over the UI, which a server lacks; the
# transpiler generates BackendImage over com.codename1.backend.image instead.
(cd "$CLASSES" && unzip -qo "$RUNTIME" 'com/*' -x 'com/codename1/python/runtime/PyImageNative*' \
    && unzip -qo "$CORE" 'com/codename1/util/*')
# The application's own Java libraries ship inside it, minus their manifests.
for j in ${EXTRA_JARS[@]+"${EXTRA_JARS[@]}"}; do
    (cd "$CLASSES" && unzip -qo "$j" -x 'META-INF/*')
done
"$J17/bin/javac" -nowarn --release 17 -d "$CLASSES" $(find "$REPO/scripts/python-bench/hostfs" -name '*.java')
"$J17/bin/javac" -nowarn --release 17 -cp "$CLASSES:$BACKEND" -d "$CLASSES" $(find "$GEN" -name '*.java')
# Line numbers and source file of the Python, for stack traces and debuggers.
"$J17/bin/java" -cp "$ENGINE:$ASM" com.codename1.maven.PythonLineMapper "$CLASSES"

if [ "$JVM" = 1 ]; then
    # sqlite3 (and SQLAlchemy over it) opens through the backend's Db, which
    # on a JVM is sqlite-jdbc -- an optional dependency of the backend jar,
    # so not in it. Without the driver on the class path every connect,
    # ":memory:" included, failed with "unable to open database file".
    # sqlite-jdbc also needs slf4j-api beside it, or DriverManager reports
    # "no suitable driver". The versions are the backend pom's.
    SQLITE=""
    for j in "$(art org/xerial sqlite-jdbc 3.46.1.0)" "$(art org/slf4j slf4j-api 1.7.36)"; do
        if [ -f "$j" ]; then
            SQLITE="$SQLITE:$j"
        else
            echo "warning: $j is missing; sqlite3 will not open databases under --jvm" >&2
        fi
    done
    mkdir -p "$(dirname "$OUT")"
    printf '#!/bin/sh\nexec "%s/bin/java" -cp "%s:%s%s" com.pybackend.PyBackendMain "$@"\n' \
        "$J17" "$CLASSES" "$BACKEND" "$SQLITE" > "$OUT"
    chmod +x "$OUT"
    exit 0
fi

# The backend build compiles a demo directory with JDK 8; the application is
# already compiled, so it is an empty one and the classes come in through
# CN1_BACKEND_EXTRA_CLASSES.
export JDK_8_HOME="${JDK_8_HOME:-$JAVA_HOME}"
cd "$REPO/vm/backend"
CN1_BACKEND_DEMO="$DEMO" CN1_BACKEND_STANDALONE_DEMO=1 CN1_BACKEND_EXTRA_CLASSES="$CLASSES" \
    ./build.sh PyBackendMain com.pybackend "$OUT"
