#!/usr/bin/env bash
#
# Fails when a class of ours that ParparVM translates as it is -- the core, the
# ports and the backend runtime -- names a java.* class or member vm/JavaAPI does
# not have. Such a reference compiles against the JDK and is an undefined symbol
# in every application that reaches it. An application's own classes are checked
# by its build (BytecodeCompliance), which never reads a port. See
# RuntimeApiVerifier.
#
#   scripts/check-port-runtime-api.sh [--require-all]
#
# No baseline and no exclusions. A module that is not built is skipped with a
# note; CI passes --require-all. The JavaScript port and the backend have no
# module of their own with the translated classes, so they are compiled here.
set -euo pipefail

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_ROOT="$(CDPATH= cd -- "$SCRIPT_DIR/.." && pwd)"
TRANSLATOR="$REPO_ROOT/vm/ByteCodeTranslator/target/classes"
RUNTIME="$REPO_ROOT/vm/JavaAPI/target/classes"
CORE="$REPO_ROOT/maven/core/target/classes"

require_all=0
for arg in "$@"; do
  case "$arg" in
    --require-all) require_all=1 ;;
    *) echo "check-port-runtime-api: unknown argument: $arg" >&2; exit 2 ;;
  esac
done

# Every directory of Ports/ is in here, so a new port is checked or the gate
# fails: one that nobody listed is how the web port went unread.
modules=()
javascript=0
for dir in "$REPO_ROOT"/Ports/*/; do
  port="$(basename "$dir")"
  case "$port" in
    iOSPort) modules+=(ios) ;;
    MacPort) modules+=(mac) ;;
    WindowsPort) modules+=(windows) ;;
    LinuxPort) modules+=(linux) ;;
    JavaScriptPort) javascript=1 ;;
    # These run on a JDK, on Android's own library or on .NET, and CLDC11 is the
    # API that applications compile against. None is translated by ParparVM.
    Android|JavaSE|JavaSEWithSVGSupport|UWP|CLDC11) ;;
    *)
      echo "check-port-runtime-api: Ports/$port is not listed in this script: say whether ParparVM translates it" >&2
      exit 2 ;;
  esac
done

if [[ ! -d "$RUNTIME" || ! -d "$CORE" ]]; then
  echo "check-port-runtime-api: vm/JavaAPI or the core is not built" >&2
  exit 2
fi
if [[ ! -f "$TRANSLATOR/com/codename1/tools/translator/RuntimeApiVerifier.class" ]]; then
  echo "check-port-runtime-api: building the translator" >&2
  (cd "$REPO_ROOT/vm" && mvn -q -B -pl ByteCodeTranslator -am package -DskipTests)
fi

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

# compile <name> <class path>: the sources listed on standard input. A failure
# fails the gate: part of a port is not the port.
compile() {
  mkdir -p "$WORK/$1"
  sed 's/.*/"&"/' > "$WORK/$1.sources"
  if ! javac -nowarn -encoding UTF-8 -proc:none -cp "$2" -d "$WORK/$1" "@$WORK/$1.sources" \
      > "$WORK/$1.log" 2>&1; then
    echo "check-port-runtime-api: could not compile $1" >&2
    tail -n 20 "$WORK/$1.log" >&2
    exit 2
  fi
}

# The core first: every port is checked together with it.
missing=0
roots=("$CORE")
for module in "${modules[@]}"; do
  if [[ -d "$REPO_ROOT/maven/$module/target/classes" ]]; then
    roots+=("$REPO_ROOT/maven/$module/target/classes")
  else
    echo "check-port-runtime-api: skipping $module (not built)" >&2
    missing=1
  fi
done
if [[ "$require_all" -eq 1 && "$missing" -eq 1 ]]; then
  echo "check-port-runtime-api: --require-all was passed but a module is not built" >&2
  exit 2
fi
if [[ "$javascript" -eq 1 ]]; then
  find "$REPO_ROOT/Ports/JavaScriptPort/src/main/java" -name '*.java' ! -name 'Stub.java' \
    | compile javascript "$CORE"
  roots+=("$WORK/javascript")
fi
# The production half of the backend with the core classes it shares, as
# check-native-signatures.sh compiles it.
{ find "$REPO_ROOT/vm/backend/src" "$REPO_ROOT/vm/backend/impl/parparvm" -name '*.java'
  "$REPO_ROOT/vm/backend/shared-sources.sh"; } | compile backend "$RUNTIME"
roots+=("$WORK/backend")

java -cp "$TRANSLATOR" com.codename1.tools.translator.RuntimeApiVerifier \
  --runtime "$RUNTIME" "${roots[@]}"
