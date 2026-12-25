#!/bin/bash
#
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation.  Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# by Oracle in the LICENSE file that accompanied this code.
#
# This code is distributed in the hope that it will be useful, but WITHOUT
# ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
# FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
# version 2 for more details (a copy is included in the LICENSE file that
# accompanied this code).
#
# You should have received a copy of the GNU General Public License version
# 2 along with this work; if not, write to the Free Software Foundation,
# Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
#
# Please contact Codename One through http://www.codenameone.com/ if you
# need additional information or have any questions.
#
# A design becomes a playable prototype for a launch page, the way a developer makes one:
# cn1:launchpad-prototype imports "week" (four linked HTML pages) into an application,
# builds it for the browser and keeps it as launchpad/prototypes/week/app.zip. The result is then
# played in Chromium inside the sealed frame the launch page puts it in: the first card opens the
# task, and "Mark as done" the last screen.
#
#   scripts/launchpad-prototype/test.sh <work-dir>
#
# Needs the reactor installed, a JDK 17 in JAVA_HOME, Chrome or Chromium (CHROME_PATH when it is
# not where one usually is) and Playwright. MAVEN_REPO_LOCAL names another local repository.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd -P)"
WORK="${1:?usage: test.sh <work-dir>}"
DESIGN="$HERE/../../maven/design-import/src/test/resources/com/codename1/designimport/orbit/week"
if [ -e "$WORK" ]; then
  echo "FAIL: $WORK is already there; name a new directory" >&2
  exit 1
fi
mkdir -p "$WORK"
cp -R "$HERE/../javascript/composited-app" "$WORK/app"
# Build hints on the application's main class, where cn1:migrate-build-hints writes them. The
# prototype has a main class of its own, and once such an application could not build one.
MAIN="$WORK/app/common/src/main/java/com/codename1/jsfixture/CompositedApp.java"
sed 's/^public class CompositedApp /@com.codename1.annotations.buildhints.Ios(teamId = "ABCDE12345")\
&/' "$MAIN" > "$WORK/annotated"
if cmp -s "$MAIN" "$WORK/annotated"; then
  echo "FAIL: found no main class to annotate in $MAIN" >&2
  exit 1
fi
cat "$WORK/annotated" > "$MAIN"
# Hardening runs on the build servers alone, and a local build that asks for it is refused.
echo "codename1.arg.harden.level=standard" >> "$WORK/app/common/codenameone_settings.properties"
MVN=(mvn -B -ntp)
if [ -n "${MAVEN_REPO_LOCAL:-}" ]; then
  MVN+=("-Dmaven.repo.local=$MAVEN_REPO_LOCAL")
fi
# The platform is named because this small application has a module for the browser alone.
(cd "$WORK/app" && "${MVN[@]}" -Dcodename1.platform=javascript cn1:launchpad-prototype "-Dcn1.design=$DESIGN" -Dcn1.prototype=week)

P="$WORK/app/common/launchpad/prototypes/week"
unzip -q "$P/app.zip" -d "$WORK/bundle"
for f in "$P/prototype.json" "$P/shots/01-home.png" "$WORK/bundle/index.html" "$WORK/bundle/worker.js" \
    "$WORK/bundle/browser_bridge.js" "$WORK/bundle/lp-poster.png"; do
  if [ ! -s "$f" ]; then
    echo "FAIL: the prototype has no $f" >&2
    exit 1
  fi
done
# 390x844, the size the pages are drawn for: the first card, then the button over the last one.
node "$HERE/../test-javascript-sandboxed-frame.mjs" "$WORK/bundle" 195,245 195,730
