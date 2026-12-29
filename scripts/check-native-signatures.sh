#!/usr/bin/env bash
#
# Fails when a `native` method in one of our ParparVM-translated ports has no C
# implementation, or has one whose prototype does not match what the translator
# will call. ParparVM encodes the whole Java signature in the C function name --
# the "__" that opens the argument list, the per-argument "_", and the
# "_R_<returnType>" suffix -- and getting any of it wrong produces a function
# nothing links against, which the dead-code pass then reads as "this native
# method is unused". The build stays green and the feature is inert on device.
# See vm/ByteCodeTranslator/.../NativeSignatureVerifier for the full rules.
#
#   scripts/check-native-signatures.sh [--require-all] [--quiet-warnings]
#
# This is the offline half of the gate: it checks Codename One's own ports
# without needing a device build. Every real translation runs the same verifier
# over the generated project, which additionally covers the app, its cn1libs and
# the native-interface glue the builders inject.
#
# A port that has not been compiled is skipped with a note, so a partial local
# tree still gives a useful answer -- CI passes --require-all, because there a
# missing port means the gate silently stopped covering it.
set -euo pipefail

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_ROOT="$(CDPATH= cd -- "$SCRIPT_DIR/.." && pwd)"
TRANSLATOR="$REPO_ROOT/vm/ByteCodeTranslator/target/classes"

require_all=0
quiet_warnings=0
for arg in "$@"; do
  case "$arg" in
    --require-all) require_all=1 ;;
    --quiet-warnings) quiet_warnings=1 ;;
    *) echo "check-native-signatures: unknown argument: $arg" >&2; exit 2 ;;
  esac
done

if [[ ! -f "$TRANSLATOR/com/codename1/tools/translator/NativeSignatureVerifierCli.class" ]]; then
  echo "check-native-signatures: building the translator" >&2
  (cd "$REPO_ROOT/vm" && mvn -q -B -pl ByteCodeTranslator -am package -DskipTests)
fi

# Each port pairs the classes ParparVM translates with the native sources the
# generated project compiles alongside them. vm/JavaAPI and vm/ByteCodeTranslator/src
# (which holds nativeMethods.m and cn1_globals.m) are common to all three.
#
# Not covered: Android and JavaSE run on a real JVM with JNI, whose own name
# mangling is enforced by javah/the JNI linker rather than by this scheme.
# Built under target/ rather than in a temp directory because the loop below joins
# each entry onto REPO_ROOT. Left empty when the compile fails, which makes the
# entry SKIP with a message instead of passing over nothing.
BACKEND_CLASSES=""
if [[ -d "$REPO_ROOT/vm/backend/impl/parparvm" ]] && command -v javac >/dev/null 2>&1; then
  backend_build="vm/backend/target/parparvm-signature-classes"
  rm -rf "${REPO_ROOT:?}/$backend_build"
  mkdir -p "$REPO_ROOT/$backend_build"
  # Plus the core classes the backend shares (@SharedWithBackend), which live in
  # CodenameOne/src rather than under vm/backend.
  # vm/JavaAPI on the class path: the backend installs the class library's
  # file host (com.codename1.impl.JdkHost, PosixJdkHost), which only JavaAPI
  # has. The JDK still answers java.* -- the class path cannot override it.
  # The list goes through a file: past 128 KB xargs runs javac a second time, and
  # neither half compiles without the other.
  backend_list="$REPO_ROOT/$backend_build.sources"
  backend_log="$REPO_ROOT/$backend_build.log"
  if { find "$REPO_ROOT/vm/backend/src" "$REPO_ROOT/vm/backend/impl/parparvm" \
              -name '*.java' -print \
       && "$REPO_ROOT/vm/backend/shared-sources.sh"; } \
       | sed 's/.*/"&"/' > "$backend_list" \
     && javac -nowarn -cp "$REPO_ROOT/vm/JavaAPI/target/classes" \
           -d "$REPO_ROOT/$backend_build" "@$backend_list" > "$backend_log" 2>&1; then
    BACKEND_CLASSES="$backend_build"
  else
    echo "check-native-signatures: could not compile the backend's ParparVM sources" >&2
    tail -n 20 "$backend_log" >&2
  fi
fi

PORTS=(
  "ios|maven/ios/target/classes|Ports/iOSPort/nativeSources"
  # The macOS port shares most of its natives with iOS, minus the UIKit-bound
  # ones named in Ports/MacPort/shared-natives.exclude. It is therefore checked
  # against the MATERIALIZED set its build stages -- exactly what clang sees --
  # and never against Ports/iOSPort/nativeSources directly: pointing it at the
  # unfiltered tree would let an excluded UIKit file satisfy a symbol this port
  # never compiles, which is the whole hole the gate exists to close. Requires
  # `mvn -pl mac package`, not just compile.
  "mac|maven/mac/target/classes|maven/mac/target/generated-natives/mac"
  "windows|maven/windows/target/classes|Ports/WindowsPort/nativeSources"
  "linux|maven/linux/target/classes|Ports/LinuxPort/nativeSources"
  # The backend is translated by the same ParparVM and mangles names the same way,
  # so a wrong symbol here is silent in exactly the same fashion: it compiles, it
  # links, the Java method is dropped as unused and the feature is simply inert.
  #
  # Its classes are built below rather than taken from maven/backend/target/classes.
  # That directory holds the JavaSE half, which has no natives at all, so pointing
  # at it checked nothing and said so in the same words as a real pass.
  "backend|$BACKEND_CLASSES|vm/backend/native"
)
COMMON_CLASSES=("vm/JavaAPI/target/classes" "maven/core/target/classes")
COMMON_NATIVES=("vm/ByteCodeTranslator/src")

# The backend publishes its ParparVM half as SOURCE (see maven/backend/pom.xml), so
# unlike every other port there are no compiled classes to read. Compile them here.
# Left empty when that fails or when javac is absent, which makes the entry skip
# with a message rather than pass over nothing.
status=0
checked=0
missing_port=0

for entry in "${PORTS[@]}"; do
  IFS='|' read -r name port_classes port_natives <<< "$entry"
  args=()
  ready=1
  # An EMPTY classes path is a port that could not be built, not a port with no
  # classes. It has to be said out loud here, because "$REPO_ROOT/" is a
  # directory and passes every test below: the entry would take the repository
  # root as its classes, find no natives to disagree with, and report the same
  # success as a real pass -- while --require-all counted it as covered. That is
  # the one failure this gate cannot afford, since it exists to catch a mistake
  # that is otherwise silent.
  if [[ -z "$port_classes" ]]; then
    echo "check-native-signatures: skipping $name (its classes could not be built)" >&2
    missing_port=1
    continue
  fi
  for dir in "${COMMON_CLASSES[@]}" "$port_classes"; do
    if [[ -n "$dir" && -d "$REPO_ROOT/$dir" ]]; then
      args+=(--classes "$REPO_ROOT/$dir")
    else
      echo "check-native-signatures: skipping $name ($dir is not built)" >&2
      ready=0
      missing_port=1
      break
    fi
  done
  [[ "$ready" -eq 1 ]] || continue
  for dir in "${COMMON_NATIVES[@]}" "$port_natives"; do
    args+=(--natives "$REPO_ROOT/$dir")
  done
  if [[ "$quiet_warnings" -eq 1 ]]; then
    args+=(--no-orphans)
  fi

  echo "== $name"
  if ! java -cp "$TRANSLATOR" \
       com.codename1.tools.translator.NativeSignatureVerifierCli "${args[@]}"; then
    status=1
  fi
  checked=$((checked + 1))
done

if [[ "$require_all" -eq 1 && "$missing_port" -eq 1 ]]; then
  echo "check-native-signatures: --require-all was passed but a port is not built;" >&2
  echo "  the gate would have covered less than it claims. Build it and re-run." >&2
  exit 2
fi
if [[ "$checked" -eq 0 ]]; then
  echo "check-native-signatures: nothing to check -- no port is built" >&2
  exit 2
fi
exit "$status"
