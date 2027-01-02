#!/bin/bash
# ./gradlew cn1UiDiff, the twin of cn1:ui-diff, on the project ui-diff-test.sh uses,
# converted to Gradle. The task compiles the current side itself and hands its class path to
# the engine, which runs a second Gradle for the base revision only: that hand-over, the
# options and the exit status are what this checks. What the comparison finds is the same
# engine's work and is held to the same check.py.
#
# On a Linux server cn1UiDiff starts Xvfb by itself; elsewhere the simulator uses the display.
SCRIPTPATH="$( cd "$(dirname "$0")" ; pwd -P )"
set -e
source "$SCRIPTPATH/inc/env.sh"
source "$SCRIPTPATH/inc/gradle.sh"

FIXTURE="$SCRIPTPATH/ui-diff"
WORKDIR="${UI_DIFF_WORK:-$SCRIPTPATH/build}/gradle-ui-diff"
rm -rf "$WORKDIR"
mkdir -p "$WORKDIR"
cd "$WORKDIR"
generate_gradle_app uidiffapp com.example > generate.log 2>&1 || { tail -40 generate.log; fail "generating the project"; }
cd uidiffapp-gradle

put() {
  cp -R "$FIXTURE/$1/java/." src/main/java/
  cp "$FIXTURE/$1/css/theme.css" src/main/css/theme.css
}
diff_ui() {
  run_gradle . cn1UiDiff -Pcn1.uidiff.sizes=phone=390x844@6:ios "$@"
}

# The fixture's screens; the converted project's own main class starts the application.
put before
mkdir -p src/test/ui-flows
cp "$FIXTURE"/flows/*.flow src/test/ui-flows/
# Kotlin's classes are in a directory of their own, which the forms are looked for in as well.
cp build.gradle.kts java-only.gradle.kts
{ echo 'plugins { kotlin("jvm") version "2.2.10" }'; cat java-only.gradle.kts; } > build.gradle.kts
rm java-only.gradle.kts
mkdir -p src/main/kotlin/com/example
cat > src/main/kotlin/com/example/KotlinForm.kt <<'EOF_KOTLIN'
package com.example

import com.codename1.ui.Form
import com.codename1.ui.Label

class KotlinForm : Form("Kotlin") {
    init {
        add(Label("From Kotlin"))
    }
}
EOF_KOTLIN
git init -q -b main
git add -A
git -c user.name=test -c user.email=test@example.com commit -q -m base

echo "=== one change of each kind; differences alone do not fail the build"
put after
rm src/main/java/com/example/OldForm.java
diff_ui
java -jar build/cn1-ui-diff/ui-diff.jar json > changed.json
python3 "$FIXTURE/check.py" changed changed.json
java -jar build/cn1-ui-diff/ui-diff.jar show KotlinForm | grep -q '^UNCHANGED KotlinForm' \
  || { java -jar build/cn1-ui-diff/ui-diff.jar list; fail "the Kotlin form was not captured on both sides"; }

echo "=== expect fails the build on a screen it does not name"
if diff_ui -Pcn1.uidiff.expect=CartForm,OldForm,OrderForm > expect.log 2>&1; then
  fail "NewForm was added and expect did not name it"
fi
grep -q 'not expected: NewForm is added' expect.log || { tail -40 expect.log; fail "the wrong failure"; }
if grep -q 'not expected: CartForm' expect.log; then
  fail "CartForm was named and is reported all the same"
fi

grep -q 'a broken animation on motion.Late' expect.log || fail "a broken animation is not reported"

echo "=== two captures are compared as they are, also while the sources do not compile"
echo 'class Broken {' > src/main/java/com/example/Broken.java
diff_ui -Pcn1.uidiff.before="$(ls -d build/cn1-ui-diff/base/*/ | head -1)" \
  -Pcn1.uidiff.after=build/cn1-ui-diff/current > captures.log 2>&1 \
  || { tail -40 captures.log; fail "comparing captures needed the application"; }
java -jar build/cn1-ui-diff/diff/ui-diff.jar list | grep -q '^ADDED NewForm' \
  || { tail -40 captures.log; fail "the result is not beside the captures"; }
rm src/main/java/com/example/Broken.java

echo "=== with transitions, a form shown by itself is filmed as it comes up"
diff_ui -Pcn1.uidiff.transitions=true -Pcn1.uidiff.base=HEAD -Pcn1.uidiff.forms=com.example.CartForm
java -jar build/cn1-ui-diff/ui-diff.jar show CartForm | grep -q '  film phone-light' \
  || fail "CartForm was not filmed"
echo "Gradle UI diff test passed"
