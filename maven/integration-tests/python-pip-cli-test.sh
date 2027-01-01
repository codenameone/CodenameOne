#!/bin/bash
# End to end over the `codenameone` pip package (tools/python-cli), the way a
# Python developer meets Codename One:
#
#  1. pip installs the package into a fresh virtualenv; its unit tests pass.
#  2. `cn1 new` creates a pyproject.toml project with no build files in it.
#  3. The first `cn1` build downloads a JDK and Gradle into an empty CN1_HOME
#     (skipped with CN1_JAVA_HOME set), generates .cn1/ and compiles the app.
#     css/ and java/ are read in place, not copied into .cn1/.
#  4. A PyPI dependency added to pyproject.toml is downloaded on the next
#     build, into python-packages with its python.lock.
#  5. A cloud build stages an upload jar holding the transpiled modules.
#  6. Every cn1 line of the guide's python-getting-started.sh parses with
#     cn1's own argument parser, and its server and command-line blocks run:
#     each is created, run on the JVM, built native and run again.
#  7. `cn1 new --template` makes a full-stack edition as two pip projects,
#     and both build; the server starts under `cn1 run` and answers.
#
# Needs the reactor installed (mvn install) -- see inc/gradle.sh for
# MAVEN_REPO_LOCAL -- and python3 with venv.
SCRIPTPATH="$( cd "$(dirname "$0")" ; pwd -P )"
set -e
source "$SCRIPTPATH/inc/env.sh"
source "$SCRIPTPATH/inc/gradle.sh"
fail() { echo "FAIL: $*" >&2; exit 1; }

WORKDIR="$SCRIPTPATH/build/python-pip-cli"
rm -rf "$WORKDIR"
mkdir -p "$WORKDIR"
CLI_SRC="$SCRIPTPATH/../../tools/python-cli"

echo "== install"
python3 -m venv "$WORKDIR/venv"
"$WORKDIR/venv/bin/python" -m pip install -q "$CLI_SRC" > "$WORKDIR/pip.log" 2>&1 \
  || { cat "$WORKDIR/pip.log"; fail "pip install"; }
CN1="$WORKDIR/venv/bin/cn1"
[ -x "$CN1" ] || fail "pip installed no cn1 command"
(cd "$CLI_SRC" && "$WORKDIR/venv/bin/python" -m unittest discover -s tests) > "$WORKDIR/unit.log" 2>&1 \
  || { cat "$WORKDIR/unit.log"; fail "unit tests"; }

export CN1_HOME="$WORKDIR/cn1-home"
export CN1_REPOSITORY="$CN1_REPO"
# The default downloads Zulu, which is what is under test; set
# CN1_TEST_JAVA_HOME to reuse a local JDK instead.
if [ -n "${CN1_TEST_JAVA_HOME:-}" ]; then
  export CN1_JAVA_HOME="$CN1_TEST_JAVA_HOME"
fi

echo "== new"
cd "$WORKDIR"
"$CN1" new pip-demo --package com.acme.pipdemo > "$WORKDIR/new.log" 2>&1 || { cat "$WORKDIR/new.log"; fail "cn1 new"; }
APP="$WORKDIR/pip-demo"
for f in pyproject.toml src/main.py css/theme.css icon.png .gitignore; do
  [ -e "$APP/$f" ] || fail "new project is missing $f"
done
for f in build.gradle settings.gradle pom.xml codenameone_settings.properties common; do
  [ ! -e "$APP/$f" ] || fail "a Python project should not have $f"
done
# Pin the framework to the build under test.
sed -i.bak "s/^main = \"main\"/main = \"main\"\nversion = \"$CN1_VERSION\"/" "$APP/pyproject.toml"
rm -f "$APP/pyproject.toml.bak"

echo "== first build"
cd "$APP"
"$CN1" gradle classes cn1Css > "$WORKDIR/build-1.log" 2>&1 || { cat "$WORKDIR/build-1.log"; fail "first build"; }
if [ -z "${CN1_JAVA_HOME:-}" ]; then
  ls "$CN1_HOME"/jdk/jdk-*/ > /dev/null 2>&1 || fail "no JDK was downloaded into CN1_HOME"
fi
ls "$CN1_HOME"/gradle/gradle-*/bin/gradle > /dev/null 2>&1 || fail "no Gradle was downloaded into CN1_HOME"
[ -f "$APP/.cn1/src/main/java/com/acme/pipdemo/PipDemo.java" ] || fail "no entry point was generated"
find "$APP/.cn1/build" -name 'py_main*.class' | grep -q . || fail "main.py was not transpiled and compiled"
find "$APP/.cn1/build" -name theme.res | grep -q . || fail "css/theme.css was not compiled"

[ ! -e "$APP/.cn1/src/main/css" ] || fail "css/ was copied into .cn1; the plugin must read it in place"
if [ -z "${CN1_JAVA_HOME:-}" ]; then
  ls -d "$CN1_HOME"/jdk/jdk-25* > /dev/null 2>&1 || fail "the downloaded JDK is not 25"
fi

echo "== Java beside the Python"
# java/ is the developer's own Java, and where C extension stubs go: the
# transpiler must compile it before reading the Python that imports it.
mkdir -p "$APP/java/com/acme/pipdemo"
cat > "$APP/java/com/acme/pipdemo/Shout.java" <<'JAVA'
package com.acme.pipdemo;

public class Shout {
    public static String loud(String s) {
        return s.toUpperCase() + "!";
    }
}
JAVA
cat >> "$APP/src/main.py" <<'PY'

from java.com.acme.pipdemo import Shout
print(Shout.loud("hello"))
PY
"$CN1" gradle classes > "$WORKDIR/build-java.log" 2>&1 || { cat "$WORKDIR/build-java.log"; fail "Python importing java/"; }
find "$APP/.cn1/build" -name 'Shout.class' | grep -q . || fail "java/ was not compiled"

echo "== CSS edited in place"
echo "Label { color: #ff0000; }" >> "$APP/css/theme.css"
"$CN1" css > "$WORKDIR/css-2.log" 2>&1 || { cat "$WORKDIR/css-2.log"; fail "cn1 css after an edit"; }
grep -q "cn1Css" "$WORKDIR/css-2.log" && ! grep -q "Task :cn1Css UP-TO-DATE" "$WORKDIR/css-2.log" \
  || { cat "$WORKDIR/css-2.log"; fail "an edit to css/theme.css did not recompile the theme"; }

echo "== a PyPI dependency"
sed -i.bak 's/^dependencies = \[\]/dependencies = ["inflection==0.5.1"]/' "$APP/pyproject.toml"
rm -f "$APP/pyproject.toml.bak"
cat >> "$APP/src/main.py" <<'PY'

import inflection
print(inflection.camelize("hello_python"))
PY
"$CN1" gradle classes > "$WORKDIR/build-2.log" 2>&1 || { cat "$WORKDIR/build-2.log"; fail "build with a dependency"; }
grep -q "resolvePythonPackages" "$WORKDIR/build-2.log" || { cat "$WORKDIR/build-2.log"; fail "the changed dependencies were not resolved"; }
[ -f "$APP/python-packages/python.lock" ] || fail "no python.lock"
grep -q "inflection" "$APP/python-packages/python.lock" || fail "inflection is not pinned"
[ -f "$APP/python-packages/inflection/__init__.py" ] || fail "inflection was not installed"
"$CN1" gradle classes > "$WORKDIR/build-3.log" 2>&1 || { cat "$WORKDIR/build-3.log"; fail "third build"; }
! grep -q "resolvePythonPackages" "$WORKDIR/build-3.log" || fail "unchanged dependencies were resolved again"

echo "== staged upload"
"$CN1" build android -Pcodename1.stageOnly=true > "$WORKDIR/stage.log" 2>&1 || { cat "$WORKDIR/stage.log"; fail "staging"; }
jar=$(sed -n 's/.*codename1.stageOnly is set: staged \(.*\) ([0-9]* bytes) for .*/\1/p' "$WORKDIR/stage.log" | tail -1)
[ -n "$jar" ] && [ -f "$jar" ] || { cat "$WORKDIR/stage.log"; fail "no staged jar"; }
unzip -Z1 "$jar" | grep -q "^com/acme/pipdemo/PipDemo.class$" || fail "the entry point is not in the upload"
unzip -Z1 "$jar" | grep -q "py_main" || fail "the transpiled main module is not in the upload"

echo "== the guide's commands"
SNIPPETS="$SCRIPTPATH/../../docs/demos/common/src/main/snippets/developer-guide/python-getting-started.sh"
"$WORKDIR/venv/bin/python" - "$SNIPPETS" "$(dirname "$SNIPPETS")/python-interop.sh" <<'PY' || fail "a cn1 line in the guide does not parse"
import shlex, sys
from codenameone.cli import build_parser
bad = 0
for path in sys.argv[1:]:
  for n, line in enumerate(open(path), 1):
    words = shlex.split(line, comments=True)
    if words[:1] != ["cn1"]:
        continue
    try:
        # As cli.main parses: what follows -- is passed on.
        args, extra = build_parser().parse_known_args(words[1:])
        if extra and extra[0] != "--" and args.command != "gradle":
            raise SystemExit(2)
    except SystemExit:
        print("%s:%d: %s" % (path, n, line.strip())); bad += 1
sys.exit(1 if bad else 0)
PY
# A port the OS picks: a fixed one may be held by another process, which would
# answer the probe meant for the server, or by this test in another checkout.
free_port() {
  python3 -c 'import socket; s = socket.socket(); s.bind(("", 0)); print(s.getsockname()[1]); s.close()'
}
# The same commands as the server and cli blocks of the snippet file.
cd "$WORKDIR"
"$CN1" new hello-server --kind server > "$WORKDIR/new-server.log" 2>&1 || { cat "$WORKDIR/new-server.log"; fail "cn1 new --kind server"; }
cd hello-server
# PORT is what the template's server listens on, as a hosting platform sets it.
port=$(free_port)
PORT=$port "$CN1" run > "$WORKDIR/run-server.log" 2>&1 &
pid=$!
for i in $(seq 1 150); do out=$(curl -s --max-time 10 "127.0.0.1:$port/fib/10" || true); [ -n "$out" ] && break; sleep 2; done
# The server is the Gradle daemon's child, not cn1's: it goes by its class path,
# this run's own, so a run of this test in another checkout keeps its server.
pkill -P $pid 2>/dev/null || true; kill $pid 2>/dev/null || true; pkill -f "$WORKDIR/hello-server/.cn1" 2>/dev/null || true
echo "$out" | grep -q '"fib":"55"' || { cat "$WORKDIR/run-server.log"; fail "the server did not answer under cn1 run: $out"; }
"$CN1" build > "$WORKDIR/build-server.log" 2>&1 || { cat "$WORKDIR/build-server.log"; fail "cn1 build (server)"; }
port=$(free_port)
PORT=$port ./dist/hello-server > "$WORKDIR/native-server.log" 2>&1 &
pid=$!
for i in $(seq 1 30); do out=$(curl -s --max-time 10 "127.0.0.1:$port/fib/20" || true); [ -n "$out" ] && break; sleep 1; done
kill $pid 2>/dev/null || true
echo "$out" | grep -q '"fib":"6765"' || { cat "$WORKDIR/native-server.log"; fail "the native server did not answer: $out"; }

cd "$WORKDIR"
"$CN1" new greet --kind cli > "$WORKDIR/new-cli.log" 2>&1 || { cat "$WORKDIR/new-cli.log"; fail "cn1 new --kind cli"; }
cd greet
out=$("$CN1" run -q -- World --count 2 2>"$WORKDIR/run-cli.log") || { cat "$WORKDIR/run-cli.log"; fail "cn1 run (cli)"; }
[ "$(echo "$out" | grep -c '^Hello, World$')" = 2 ] || fail "cn1 run printed: $out"
# An argument with a space and a quote reaches the program whole.
out=$("$CN1" run -q -- "it's a test" --loud 2>"$WORKDIR/run-cli.log") || { cat "$WORKDIR/run-cli.log"; fail "cn1 run (quoted)"; }
[ "$out" = "HELLO, IT'S A TEST" ] || fail "a quoted argument arrived as: $out"
"$CN1" build > "$WORKDIR/build-cli.log" 2>&1 || { cat "$WORKDIR/build-cli.log"; fail "cn1 build (cli)"; }
[ "$(./dist/greet World --loud)" = "HELLO, WORLD" ] || fail "the native command printed the wrong thing"
set +e; ./dist/greet > /dev/null 2>&1; status=$?; set -e
[ "$status" = 2 ] || fail "a rejected command line exited $status, not 2"
"$WORKDIR/venv/bin/python" -m pip install -q pytest > /dev/null 2>&1 && "$WORKDIR/venv/bin/python" -m pytest -q tests > "$WORKDIR/pytest.log" 2>&1 \
  || { cat "$WORKDIR/pytest.log"; fail "the cli template's tests"; }

# A complete app with its server, written in Python: the Python edition the
# Initializr offers, made by the Initializr's own generator (the agent kit's
# cn1-create.jar and the template's jar). The kit is this tree's
# (scripts/website/build_agent_kit.py) unless CN1_AGENT_SITE names one, so the
# generator under test is the one this change ships; the published site's is
# whatever was last deployed. Each edition is two pip projects, the app and its
# server in server/, sharing the Java REST contract in shared/: both are built,
# and the server is started the way its README says, with a plain `cn1 run`.
# CN1_PIP_TEMPLATES names the editions; "all" is every one --list-templates shows.
"$CN1" new --list-templates | grep -q '^ledge ' || fail "cn1 new --list-templates does not list ledge"
if [ -z "${CN1_AGENT_SITE:-}" ]; then
  echo "== agent kit"
  # javac --release 8: a JDK 9 or newer, the one inc/gradle.sh found.
  PATH="$GRADLE_JDK/bin:$PATH" python3 "$SCRIPTPATH/../../scripts/website/build_agent_kit.py" "$WORKDIR/site/agents" \
    > "$WORKDIR/agent-kit.log" 2>&1 || { cat "$WORKDIR/agent-kit.log"; fail "build_agent_kit.py"; }
  export CN1_AGENT_SITE="file://$WORKDIR/site/agents"
fi
TEMPLATES="${CN1_PIP_TEMPLATES:-bastion ledge}"
# A template that uses API newer than the last release is refused by the
# generator until the next one (GeneratorModel's *_SINCE). `cn1` lists it all the
# same, so "all" passes over it; a template asked for by name must be there.
EVERY=
MADE=0
if [ "$TEMPLATES" = all ]; then
  EVERY=1
  TEMPLATES=$("$CN1" new --list-templates | awk '{print $1}')
fi
for t in $TEMPLATES; do
  port=$(free_port)
  echo "== $t, a pip full-stack project"
  cd "$WORKDIR"
  "$CN1" new "pip-$t" --template "$t" --package "com.acme.pip$t" > "$WORKDIR/new-$t.log" 2>&1 \
    || {
      if [ -n "$EVERY" ] && grep -q "^error: template .* is not offered at this release" "$WORKDIR/new-$t.log"; then
        echo "   SKIPPED: $t waits for the next Codename One release"
        continue
      fi
      cat "$WORKDIR/new-$t.log"; fail "cn1 new --template $t"
    }
  MADE=$((MADE + 1))
  P="$WORKDIR/pip-$t"
  for f in pyproject.toml src/main.py shared server/pyproject.toml server/src/main.py; do
    [ -e "$P/$f" ] || fail "the $t project is missing $f"
  done
  for f in pom.xml common backend python-backend run.sh; do
    [ ! -e "$P/$f" ] || fail "the $t project is a pip one, and has $f"
  done
  # Pinned to the build under test, as pip-demo is: the cn1 under test is stamped
  # with its version only at release.
  for f in "$P/pyproject.toml" "$P/server/pyproject.toml"; do
    python3 - "$f" "$CN1_VERSION" <<'PY'
import sys
path, version = sys.argv[1:]
with open(path, encoding="utf-8") as f:
    text = f.read()
if "[tool.codenameone]\n" not in text:
    sys.exit(path + " has no [tool.codenameone] table")
with open(path, "w", encoding="utf-8") as f:
    f.write(text.replace("[tool.codenameone]\n", '[tool.codenameone]\nversion = "%s"\n' % version, 1))
PY
  done
  (cd "$P" && "$CN1" gradle classes) > "$WORKDIR/build-$t.log" 2>&1 \
    || { tail -80 "$WORKDIR/build-$t.log"; fail "cn1 gradle classes ($t, the app)"; }
  # The app reaches its server through the contract's @RestClient interfaces,
  # whose implementations the annotation processor generates from shared/.
  [ -n "$(find "$P/.cn1" -name 'RestClientBootstrap*.class' | head -1)" ] \
    || fail "the $t app has no generated REST clients"
  (cd "$P/server" && "$CN1" gradle classes) > "$WORKDIR/build-$t-server.log" 2>&1 \
    || { tail -80 "$WORKDIR/build-$t-server.log"; fail "cn1 gradle classes ($t, the server)"; }
  log="$WORKDIR/run-$t-server.log"
  (cd "$P/server" && exec env -u CN1_PROFILE CN1_SERVER_PORT=$port "$CN1" run) > "$log" 2>&1 &
  pid=$!
  up=""
  for i in $(seq 1 300); do
    if grep -aq "serving on port $port" "$log"; then up=1; break; fi
    kill -0 $pid 2>/dev/null || break
    sleep 1
  done
  code=000
  if [ -n "$up" ]; then
    code=$(curl -s --max-time 30 -o /dev/null -w '%{http_code}' "http://127.0.0.1:$port/" || true)
    # What the first request ran (a template's scheduled jobs run before one) reaches the log.
    sleep 2
  fi
  # The server is the Gradle daemon's child, not cn1's: it goes by its class path.
  pkill -P $pid 2>/dev/null || true; kill $pid 2>/dev/null || true; pkill -f "$P/server/.cn1" 2>/dev/null || true
  wait $pid 2>/dev/null || true
  [ -n "$up" ] || { tail -80 "$log"; fail "the $t server did not start under cn1 run"; }
  # Not every server routes / (a 404, or a 401 for a signed-in one); a 5xx is a failure.
  [ "$code" != 000 ] || { tail -80 "$log"; fail "the $t server did not answer"; }
  case "$code" in 5*) tail -80 "$log"; fail "the $t server answered / with $code";; esac
  if grep -aq "Traceback" "$log"; then tail -80 "$log"; fail "the $t server raised"; fi
done
[ "$MADE" -gt 0 ] || fail "no full-stack template was made"

echo "python-pip-cli-test: OK"
