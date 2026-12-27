#!/bin/bash
# The desktop tools start the same way from both build tools. Launches
# Codename One Settings bound to an archetype app (mvn cn1:settings) and to its
# Gradle conversion (./gradlew settings), in the tool's screenshot mode, which
# renders the project, writes a PNG and exits.
#
# The Gradle half is what regressed: the tools' poms carry the JavaSE port in
# test scope only, which Maven's legacy resolver picks up anyway and Gradle
# rightly does not, so the tool died with NoClassDefFoundError: JavaSEPort and
# the task still reported success. A screenshot is proof the tool really ran.
#
# Needs com.codenameone:codenameone-settings in the local repository -- build it
# with `cd scripts/settings && mvn install -Pexecutable-jar -Dcodename1.platform=javase`
# -- and a display (xvfb on Linux). Skips without the tool unless
# CN1_TOOLS_REQUIRED=1.
SCRIPTPATH="$( cd "$(dirname "$0")" ; pwd -P )"
set -e
source "$SCRIPTPATH/inc/env.sh"
source "$SCRIPTPATH/inc/gradle.sh"

if [ ! -d "$CN1_REPO/com/codenameone/codenameone-settings/$CN1_VERSION" ]; then
  if [ "${CN1_TOOLS_REQUIRED:-}" = "1" ]; then
    fail "codenameone-settings $CN1_VERSION is not in $CN1_REPO, and CN1_TOOLS_REQUIRED=1 forbids skipping"
  fi
  echo "gradle-tools-test: skipped, codenameone-settings $CN1_VERSION is not installed"
  exit 0
fi

WORKDIR="$SCRIPTPATH/build/gradle-tools"
rm -rf "$WORKDIR"
mkdir -p "$WORKDIR"
cd "$WORKDIR"
generate_gradle_app toolsapp com.acme.toolsapp

check_screenshot() {
  local png="$1" log="$2" label="$3"
  # Detached launches return before the window exists, so both run attached;
  # the tool's own log is the one to read if it died.
  [ -s "$png" ] || { cat "$log"; tail -40 "$HOME/.codenameoneSettings/settings.log" 2>/dev/null; \
    fail "$label: Settings wrote no screenshot"; }
  [ "$(wc -c < "$png")" -gt 10000 ] || fail "$label: the screenshot is too small to be the rendered tool"
  echo "   $label: Settings rendered ($(wc -c < "$png" | tr -d ' ') bytes)"
}

echo "== Maven: cn1:settings"
(cd toolsapp && JAVA_HOME="$GRADLE_JDK" mvn_local cn1:settings -Dsettings.spawn=false \
    -Dsettings.screenshot="$WORKDIR/maven.png" < /dev/null) > "$WORKDIR/maven.log" 2>&1 \
  || { tail -40 "$WORKDIR/maven.log"; fail "mvn cn1:settings"; }
check_screenshot "$WORKDIR/maven.png" "$WORKDIR/maven.log" Maven

echo "== Gradle: settings"
run_gradle "$WORKDIR/toolsapp-gradle" settings -Pspawn=false -Dsettings.screenshot="$WORKDIR/gradle.png" \
  > "$WORKDIR/gradle.log" 2>&1 || { cat "$WORKDIR/gradle.log"; fail "./gradlew settings"; }
check_screenshot "$WORKDIR/gradle.png" "$WORKDIR/gradle.log" Gradle

# The App Advisor on the command line, which opens no window. Both tools must give the same
# report on the same application. Half of it is Kotlin, whose classes Gradle keeps in a
# directory of their own, and one hint comes from the build script or the command line.
echo "== Maven and Gradle: advisor"
AUDIT="$SCRIPTPATH/../../scripts/initializr/common/src/main/resources/skill/tools/StoreAudit.java"
for src in toolsapp/common/src/main toolsapp-gradle/src/main; do
  mkdir -p "$src/kotlin/com/acme/toolsapp"
  cat > "$src/kotlin/com/acme/toolsapp/Friends.kt" <<'EOF'
package com.acme.toolsapp

import com.codename1.contacts.ContactsManager

class Friends {
    fun all(): Array<String> = ContactsManager.getAllContacts()
    fun walk(): Boolean = com.codename1.surfaces.LiveActivity.isSupported()
}
EOF
  # The builders read it from the resources, which Gradle keeps apart from the classes too.
  mkdir -p "$src/resources"
  echo '{"liveActivities": true, "kinds": []}' > "$src/resources/surfaces.json"
done
{ echo 'plugins { kotlin("jvm") version "2.2.10" }'; cat toolsapp-gradle/build.gradle.kts; } > with-kotlin.kts
mv with-kotlin.kts toolsapp-gradle/build.gradle.kts
printf '\ncodenameone { buildHints.put("android.disableR8", "true") }\n' >> toolsapp-gradle/build.gradle.kts
# Nothing was compiled before this: the goal and the task do it.
rm -rf toolsapp/common/target toolsapp-gradle/build
(cd toolsapp && JAVA_HOME="$GRADLE_JDK" mvn_local cn1:advisor -Dadvisor.headless=true -Dadvisor.failOn=never \
    -Dcodename1.arg.android.disableR8=true \
    -Dadvisor.report=json -Dadvisor.out="$WORKDIR/advisor-maven.json") > "$WORKDIR/advisor-maven.log" 2>&1 \
  || { tail -40 "$WORKDIR/advisor-maven.log"; fail "mvn cn1:advisor"; }
run_gradle "$WORKDIR/toolsapp-gradle" advisor --configuration-cache -Padvisor.headless=true -Padvisor.failOn=never \
    -Padvisor.report=json -Padvisor.out="$WORKDIR/advisor-gradle.json" > "$WORKDIR/advisor-gradle.log" 2>&1 \
  || { tail -40 "$WORKDIR/advisor-gradle.log"; fail "./gradlew advisor"; }
python3 - "$WORKDIR/advisor-maven.json" "$WORKDIR/advisor-gradle.json" <<'EOF' || fail "the two advisor reports differ"
import json, re, sys
def place(s):
    # Gradle has no common module, and the conversion rewrites the settings file.
    return re.sub(r"(settings\.properties):\d+", r"\1", re.sub(r"\bcommon/", "", s))
def rows(d):
    r = json.load(open(d))
    return {
        "check": sorted((c["id"], c["outcome"], place(c["where"])) for c in r["checks"]),
        "permission": sorted((p["target"], p["name"], p["level"], place(str(p["reasons"]))) for p in r["permissions"]),
        "hint": sorted((h["name"], h["value"], h["outcome"], place(h["where"])) for h in r["hints"]),
    }
a, b = rows(sys.argv[1]), rows(sys.argv[2])
for kind in a:
    if a[kind] != b[kind]:
        print("Maven only: ", [r for r in a[kind] if r not in b[kind]])
        print("Gradle only:", [r for r in b[kind] if r not in a[kind]])
        sys.exit(1)
if len(a["check"]) < 40:
    sys.exit("only %d checks in the report" % len(a["check"]))
if not any("Friends.kt" in p[3] for p in a["permission"]):
    sys.exit("the Kotlin class asks for the contacts, and no permission names it")
if not any(p[1].endswith("POST_NOTIFICATIONS") for p in a["permission"]):
    sys.exit("surfaces.json turns live activities on, and no permission says so")
if ("android.disableR8", "true") not in [h[:2] for h in a["hint"]]:
    sys.exit("the hint of the command line and the build script is not in the report")
print("   %d checks, %d permissions and %d hints, the same from both"
      % (len(a["check"]), len(a["permission"]), len(a["hint"])))
EOF

# A new application has findings, such as the icon every project starts with, so a build that
# asks fails; and what is not a finding must not look like one, or like none.
expect_failure() {
  local what="$1" text="$2" log="$WORKDIR/advisor-fail.log"
  shift 2
  if "$@" > "$log" 2>&1; then
    tail -40 "$log"; fail "$what: the build passed"
  fi
  grep -q "$text" "$log" || { tail -40 "$log"; fail "$what: the log does not say '$text'"; }
}
maven_advisor() { (cd toolsapp && JAVA_HOME="$GRADLE_JDK" mvn_local cn1:advisor "$@"); }
gradle_advisor() { run_gradle "$WORKDIR/toolsapp-gradle" advisor "$@"; }
expect_failure "mvn cn1:advisor" "has open findings" maven_advisor -Dadvisor.headless=true
expect_failure "mvn -q cn1:advisor" "DEFAULT-ICON" maven_advisor -q -Dadvisor.failOn=blocker
expect_failure "mvn cn1:advisor with a bad report" "refused its arguments" maven_advisor -Dadvisor.report=pdf
expect_failure "mvn cn1:advisor on no application" "nothing to review" maven_advisor -Dadvisor.headless=true -N
expect_failure "gradlew advisor" "has open findings" gradle_advisor -Padvisor.headless
expect_failure "gradlew advisor with a bad report" "refused its arguments" gradle_advisor -Padvisor.report=pdf
echo "   both fail on a finding and on a mistake"

# The skill's launcher, on both.
audit() {
  local want="$1" status=0
  shift
  (cd "$WORKDIR" && JAVA_HOME="$GRADLE_JDK" "$GRADLE_JDK/bin/java" "$AUDIT" "$@") > "$WORKDIR/audit.log" 2>&1 || status=$?
  [ "$status" = "$want" ] || { tail -40 "$WORKDIR/audit.log"; fail "StoreAudit $*: exit $status, not $want"; }
}
if [ -n "${MAVEN_REPO_LOCAL:-}" ]; then
  export MAVEN_OPTS="${MAVEN_OPTS:-} -Dmaven.repo.local=$MAVEN_REPO_LOCAL"
fi
python3 - "$WORKDIR/advisor-maven.json" > "$WORKDIR/accepted.txt" <<'EOF'
import json, sys
for i in sorted({c["id"] for c in json.load(open(sys.argv[1]))["checks"] if c["outcome"] == "BLOCKER"}):
    print(i, "-- a test")
EOF
audit 0 --help
audit 2 --nonsense
audit 2 "$WORKDIR/toolsapp" --policy gone.md
mkdir -p "$WORKDIR/empty"
audit 2 "$WORKDIR/empty"
for app in toolsapp toolsapp-gradle; do
  audit 1 "$WORKDIR/$app" --checklist "$WORKDIR/$app.md"
  grep -q "DEFAULT-ICON" "$WORKDIR/$app.md" || fail "StoreAudit wrote no checklist for $app"
  audit 0 "$WORKDIR/$app" --accepted "$WORKDIR/accepted.txt"
done
echo "   StoreAudit answers 0, 1 and 2 on both"

echo "gradle-tools-test: OK"
