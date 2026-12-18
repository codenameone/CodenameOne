#!/usr/bin/env bash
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
# Runs the simulator's own verification (sim_verify: light, dark and landscape) over
# every screen and dialog of the Office screen tour, then holds the findings to
# verify-accepted.txt. UiLint and GuiLint read the classes and each screen's model;
# this reads what was laid out and painted: text that is cut off, a control with no
# label for a screen reader, a control laid out with no size, weak contrast.
#
#   apps/office/scripts/verify-screens.sh <output dir>
#
# Needs a display (run it under xvfb-run), a JDK 11 or newer as JAVA_HOME, the built
# common module (target/classes and target/test-classes) and OFFICE_CP, its test
# class path. It starts OfficeVerifyApp in the simulator, hidden, with fresh storage.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
OFFICE="$(cd "$HERE/.." && pwd)"
TOOLS="${CN1_SKILL_TOOLS:-$(cd "$OFFICE/../.." && pwd)/scripts/initializr/common/src/main/resources/skill/tools}"
OUT="${1:?usage: verify-screens.sh <output dir>}"
: "${OFFICE_CP:?set OFFICE_CP to the test class path of the common module}"
rm -rf "$OUT"
mkdir -p "$OUT"
OUT="$(cd "$OUT" && pwd)"
cd "$OFFICE/common" || exit 2
export CN1_MCP_PORT="${CN1_MCP_PORT:-8765}" CN1_AGENT_BACKGROUND=1 CN1_SIMULATOR_HIDDEN=1 \
    CN1_SIMULATOR_FRESH_STORAGE=true
# -force: without it the simulator starts the main class of the project's settings
# and ignores the one named here
"$JAVA_HOME/bin/java" -Xmx2g -cp "target/classes:target/test-classes:$OFFICE_CP" \
    com.codename1.impl.javase.Simulator com.codenameone.office.OfficeVerifyApp -force \
    > "$OUT/simulator.log" 2>&1 &
SIM=$!
trap 'kill "$SIM" 2>/dev/null' EXIT
sim() { "$JAVA_HOME/bin/java" "$TOOLS/Sim.java" "$@"; }
sim wait 180 || { echo "the simulator did not start" >&2; tail -30 "$OUT/simulator.log" >&2; exit 2; }
i=0
until sim tools 2>&1 | grep -q office_tour_next; do
    i=$((i + 1))
    [ "$i" -lt 40 ] || { echo "the tour tool never appeared" >&2; exit 2; }
    sleep 3
done
sim freeze > /dev/null
: > "$OUT/screens.txt"
n=0
done_=no
while [ "$n" -lt 400 ]; do
    n=$((n + 1))
    r="$(sim call office_tour_next '{}' 2>&1)"
    # a step first: a screen's name, or an error's text, may well contain "done"
    case "$r" in
        *step:*) ;;
        *rror*|*xception*) echo "the tour stopped at step $n: $r" >&2; exit 2 ;;
        *done*) done_=yes; break ;;
        *) echo "the tour stopped at step $n: $r" >&2; exit 2 ;;
    esac
    name="$(echo "$r" | grep -o 'step:[A-Za-z0-9_.-]*' | head -1 | cut -c6-)"
    sim settle 3000 > /dev/null 2>&1
    [ -n "$name" ] || continue
    # the judge holds every screen named here to a report: one the verifier died
    # on must not simply be missing from the count
    echo "$name" >> "$OUT/screens.txt"
    sim verify "$OUT/$name" > "$OUT/$name.out" 2>&1 || true
done
[ "$done_" = yes ] || { echo "the tour did not finish in $n steps" >&2; exit 2; }
exec python3 "$HERE/verify-screens.py" "$OUT" "$OFFICE/verify-accepted.txt"
