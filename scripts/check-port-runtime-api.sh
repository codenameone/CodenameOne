#!/usr/bin/env bash
#
# Fails when a class of ours that ParparVM translates as it is -- the core and the
# native ports -- names a java.* class or member vm/JavaAPI does not have. Such a
# reference compiles against the JDK and is an undefined symbol at the link of
# every application that reaches it. An application's own classes are checked by
# its build (BytecodeCompliance), which never reads a port. See RuntimeApiVerifier.
#
#   scripts/check-port-runtime-api.sh [--require-all]
#
# No baseline and no exclusions. A module that is not built is skipped with a
# note; CI passes --require-all.
set -euo pipefail

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_ROOT="$(CDPATH= cd -- "$SCRIPT_DIR/.." && pwd)"
TRANSLATOR="$REPO_ROOT/vm/ByteCodeTranslator/target/classes"
RUNTIME="$REPO_ROOT/vm/JavaAPI/target/classes"
# The core first: every port is checked together with it.
MODULES=(core ios mac windows linux)

require_all=0
for arg in "$@"; do
  case "$arg" in
    --require-all) require_all=1 ;;
    *) echo "check-port-runtime-api: unknown argument: $arg" >&2; exit 2 ;;
  esac
done

if [[ ! -f "$TRANSLATOR/com/codename1/tools/translator/RuntimeApiVerifier.class" ]]; then
  echo "check-port-runtime-api: building the translator" >&2
  (cd "$REPO_ROOT/vm" && mvn -q -B -pl ByteCodeTranslator -am package -DskipTests)
fi

missing=0
roots=()
for module in "${MODULES[@]}"; do
  if [[ -d "$REPO_ROOT/maven/$module/target/classes" ]]; then
    roots+=("$REPO_ROOT/maven/$module/target/classes")
  else
    echo "check-port-runtime-api: skipping $module (not built)" >&2
    missing=1
  fi
done
if [[ ! -d "$RUNTIME" || ! -d "$REPO_ROOT/maven/core/target/classes" ]]; then
  echo "check-port-runtime-api: vm/JavaAPI or the core is not built" >&2
  exit 2
fi
if [[ "$require_all" -eq 1 && "$missing" -eq 1 ]]; then
  echo "check-port-runtime-api: --require-all was passed but a module is not built" >&2
  exit 2
fi
exec java -cp "$TRANSLATOR" com.codename1.tools.translator.RuntimeApiVerifier \
  --runtime "$RUNTIME" "${roots[@]}"
