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
# The default downloads Temurin, which is what is under test; set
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

echo "python-pip-cli-test: OK"
