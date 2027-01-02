#!/bin/bash
# The UI diff on a generated project: every kind of change once, noise, a screen that is
# added, one that is removed and one only a flow reaches.
#
# ui-diff/before is committed as the base, ui-diff/after is copied over it, and the result
# is read back the way an agent reads it: through the ui-diff.jar the goal leaves behind,
# never through the window. The second half is an audit: a change is rejected, undone in the
# source and must come back as resolved, without anything approved being asked about again.
#
# On a Linux server cn1:ui-diff starts Xvfb by itself; elsewhere the simulator uses the display.
# Needs a JDK 17+ for the project: AGENT_JDK (default: CN1_BACKEND_PACKAGE_JDK, then JAVA17_HOME,
# then JAVA_HOME). all.sh also runs on machines with JDK 8 alone (ant.yml), where this skips;
# archetype-smoke.yml, which provides one, sets CN1_UI_DIFF_REQUIRED=1 so that there a missing one fails.
SCRIPTPATH="$( cd "$(dirname "$0")" ; pwd -P )"
set -e
source $SCRIPTPATH/inc/env.sh
if [ -z "$CN1_VERSION" ]; then
  # An empty version makes Maven generate from the newest release, not from this tree.
  echo "FAIL: could not read this tree's version" >&2
  exit 1
fi

AGENT_JDK="${AGENT_JDK:-${CN1_BACKEND_PACKAGE_JDK:-${JAVA17_HOME:-$JAVA_HOME}}}"
AGENT_JDK_MAJOR=$("$AGENT_JDK/bin/java" -version 2>&1 | sed -n 's/.*version "\([0-9]*\)[."].*/\1/p' | head -1)
if [ "${AGENT_JDK_MAJOR:-1}" -lt 17 ]; then
  if [ "${CN1_UI_DIFF_REQUIRED:-}" = "1" ]; then
    echo "FAIL: the UI diff test needs JDK 17 or newer; $AGENT_JDK is not. Set AGENT_JDK." >&2
    exit 1
  fi
  echo "$(basename "$0"): skipped, no JDK 17 or newer (set AGENT_JDK or JAVA17_HOME)"
  exit 0
fi
export JAVA_HOME="$AGENT_JDK" PATH="$AGENT_JDK/bin:$PATH"
FIXTURE=$SCRIPTPATH/ui-diff
APP=myappuidiff
MVN="mvn -B -ntp"

cd "${UI_DIFF_WORK:-$SCRIPTPATH/build}"
if [ -d $APP ]; then
  rm -rf $APP
fi
$MVN archetype:generate \
  -DarchetypeArtifactId=cn1app-archetype \
  -DarchetypeGroupId=com.codenameone \
  -DarchetypeVersion=$CN1_VERSION \
  -DartifactId=$APP \
  -DgroupId=com.example \
  -Dversion=1.0-SNAPSHOT \
  -DmainName=MyApp \
  -DjavaVersion=17 \
  -DinteractiveMode=false
cd $APP

put() {
  cp -R "$FIXTURE/$1/java/." common/src/main/java/
  cp "$FIXTURE/$1/css/theme.css" common/src/main/css/theme.css
}
commit() {
  git add -A
  git -c user.name=test -c user.email=test@example.com commit -q -m "$1"
}
diff_ui() {
  # With the space people write after a comma: a mode it hid was once left out without a word.
  $MVN cn1:ui-diff -Dcn1.uidiff.sizes="${SIZES:-phone=390x844@6:ios}" "-Dcn1.uidiff.modes=light, dark" "$@"
}
REVIEW="java -jar target/cn1-ui-diff/ui-diff.jar"

git init -q -b main
put before
# As in a project of an older archetype, or one without JUnit tests: the simulator is not on the
# class path of the application, and is found all the same.
cp common/pom.xml ../with-simulator.xml
python3 - <<'PY'
import re
pom = open("common/pom.xml", encoding="utf-8").read()
cut = re.sub(r"<dependency>\s*<groupId>com.codenameone</groupId>\s*<artifactId>codenameone-javase</artifactId>"
             r"\s*<scope>test</scope>\s*</dependency>", "", pom)
assert cut != pom, "the archetype has the simulator somewhere else now"
open("common/pom.xml", "w", encoding="utf-8").write(cut)
PY
mkdir -p common/src/test/ui-flows
cp "$FIXTURE"/flows/*.flow common/src/test/ui-flows/
# With the mark some editors on Windows begin a file with.
printf '\357\273\277' | cat - "$FIXTURE/flows/settings.flow" > common/src/test/ui-flows/settings.flow
commit base

echo "=== nothing changed: nothing may be reported, and expect=none must pass"
diff_ui -Dcn1.uidiff.expect=none
$REVIEW json > unchanged.json
python3 "$FIXTURE/check.py" unchanged unchanged.json

echo "=== the capture tool also runs on a base with an older release, so it compiles against one"
for part in core javase; do
  $MVN -N dependency:copy -Dartifact=com.codenameone:codenameone-$part:7.0.117 -DoutputDirectory=target/old-release
done
mkdir target/old-classes
javac -nowarn -cp "target/old-release/*" -d target/old-classes target/cn1-ui-diff/tools/DumpForm.java

echo "=== one change of each kind; differences alone do not fail the build"
put after
mv ../with-simulator.xml common/pom.xml
rm common/src/main/java/com/example/OldForm.java
diff_ui
$REVIEW json > changed.json
python3 "$FIXTURE/check.py" changed changed.json

echo "=== expect fails the build on a screen it does not name, and only then"
# On the captures of the run above, which is also how two captures are compared by hand.
# Nothing says here that HomeForm's clock is noise, so it has to be named as well.
captures() {
  $MVN cn1:ui-diff -Dcn1.uidiff.before="$(ls -d target/cn1-ui-diff/base/*/ | head -1)" \
    -Dcn1.uidiff.after=target/cn1-ui-diff/current "$@"
}
if captures -Dcn1.uidiff.expect=CartForm,HomeForm > expect.log 2>&1; then
  echo "FAIL: NewForm, OldForm and the order flow differ and expect did not name them" >&2
  exit 1
fi
grep -q 'not expected: NewForm is added' expect.log
# A broken animation is never expected: it fails on a screen that is named too, unless somebody approved it.
NAMED=CartForm,NewForm,OldForm,OrderForm,HomeForm,ProfileForm,CrashForm
NAMED=$NAMED,motion.Layout,motion.Early,motion.Late,motion.Jump,motion.Wait,motion.Two,motion.Sequence,motion.Replace,motion.Next
if captures -Dcn1.uidiff.expect=$NAMED > expect.log 2>&1; then
  echo "FAIL: six animations are broken and the build passed" >&2
  exit 1
fi
# Two has one for each of its animations.
test "$(grep -c 'a broken animation on motion' expect.log)" = 7
java -jar target/cn1-ui-diff/diff/ui-diff.jar approve motion.Early motion.Late motion.Jump motion.Wait motion.Two motion.Sequence --by auditor --reason "a test"
captures -Dcn1.uidiff.expect=$NAMED

echo "=== an audit: approve, reject, fix, and the rejection is resolved"
$REVIEW approve NewForm OldForm --by auditor --reason "asked for"
ID=$(python3 "$FIXTURE/check.py" id changed.json CartForm reworded)
$REVIEW reject "$ID" --by auditor --reason "the total lost its old wording"
if $REVIEW reject CartForm; then
  echo "FAIL: a rejection without a reason was accepted" >&2
  exit 1
fi
$REVIEW list | grep "$ID \[rejected\]"
sed -i.bak 's/Total: \$12.00/Total 12.00/' common/src/main/java/com/example/CartForm.java
rm common/src/main/java/com/example/CartForm.java.bak
diff_ui
$REVIEW json > audited.json
python3 "$FIXTURE/check.py" audited audited.json "$ID"

echo "=== two pictures with one name are refused, and the last result stays"
cp target/cn1-ui-diff/report/report.json before.json
printf 'shot First\nshot first\n' > common/src/test/ui-flows/twice.flow
if diff_ui > twice.log 2>&1; then
  echo "FAIL: only one of the two pictures would have been there to look at" >&2
  exit 1
fi
grep -q 'twice.flow:1 and twice.flow:2 would both be the screen' twice.log
cmp before.json target/cn1-ui-diff/report/report.json
test -f target/cn1-ui-diff/current/phone-light/CartForm.png

echo "=== an application that waits for the user is captured up to there, and a flow goes on from it"
# Once and by itself: the tool gives each of the two waits 20 seconds.
WAITS=target/waits
mkdir -p $WAITS/classes
javac -nowarn -cp "$(cat target/cn1-ui-diff/current.classpath)" -d $WAITS/classes \
  "$FIXTURE"/waits/java/com/example/*.java
SCREEN=""
if [ "$(uname)" = "Linux" ] && [ -z "$DISPLAY" ]; then
  SCREEN="xvfb-run -a"
fi
$SCREEN java target/cn1-ui-diff/tools/UiShots.java com.example.WaitingApp \
  --cp "$WAITS/classes:$(cat target/cn1-ui-diff/current.classpath)" --classes $WAITS/classes \
  --tools target/cn1-ui-diff/tools --flows "$FIXTURE/waits/flows" --out $WAITS/out \
  --sizes phone=390x844@6:ios --modes light --stable --no-lint
python3 "$FIXTURE/check.py" waits $WAITS/out/phone-light

echo "=== a tour keeps out of the flow's pictures, and what it captured before it broke off is listed"
if $SCREEN java target/cn1-ui-diff/tools/UiShots.java com.example.WaitingApp \
  --cp "$WAITS/classes:$(cat target/cn1-ui-diff/current.classpath)" --classes $WAITS/classes \
  --tools target/cn1-ui-diff/tools --flows "$FIXTURE/waits/flows" --tour com.example.WaitingTour \
  --out $WAITS/toured --sizes phone=390x844@6:ios --modes light --stable --no-lint; then
  echo "FAIL: the tour broke off and the run passed" >&2
  exit 1
fi
python3 "$FIXTURE/check.py" waits $WAITS/toured/phone-light
python3 "$FIXTURE/check.py" toured $WAITS/toured
echo "UI diff test passed"
