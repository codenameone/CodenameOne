#!/usr/bin/env bash
#
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation.  Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# in the LICENSE file that accompanied this code.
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
# The local gate to run before EVERY push. It reproduces, on this machine, the
# CI checks that kept failing pull requests for reasons any machine can see:
# inline guide snippets, comma-cut alt text, Vale/LanguageTool counts,
# copyright headers, Playground snippets from core javadoc, launcher drift,
# Initializr fixtures, build hints, PMD/SpotBugs.
#
# It does not copy CI's commands. It decides WHAT to run with CI's own selector
# (scripts/ci/select-ci-members.py over .github/ci/ci-members.json) and runs
# the workflow steps THEMSELVES through scripts/ci/run-workflow-steps.py, so a
# check changed in a workflow changes here too, and a renamed step fails here
# loudly instead of silently disappearing.
#
#   scripts/pre-push-gates.sh            # every gate this branch's diff selects
#   scripts/pre-push-gates.sh --full     # also SpotBugs/PMD/Checkstyle, the site build
#                                        # and the guide's Java snippet compile
#   scripts/pre-push-gates.sh --all      # every gate, whatever the diff
#   scripts/pre-push-gates.sh --base REV # diff against REV (default origin/master)
#   scripts/pre-push-gates.sh --validate-steps
#                                        # only check that every workflow step named
#                                        # here still exists (check-workflows.yml runs it)
#
# Gates that need Codename One built (the Playground snippets, guide snippet
# compile) install the snapshots into THIS checkout's maven/.m2-repo first
# (mvn install -Plocal-dev-javase on JDK 17) -- once, and again only when the
# diff touches the framework. Never ~/.m2: the checkouts share it.
#
# Exit status: 0 all selected gates passed, 1 a gate failed (CI will fail the
# same way), 2 bad usage. Every selected gate runs either way, so one pass
# shows everything. See "Before every push" in CLAUDE.md.
#
# A clean pass over a clean tree records HEAD in the repository's
# cn1-pre-push-gates file (git common dir, shared by worktrees). The Claude
# Code hook in .claude/settings.json (scripts/ci/claude-pre-push-hook.py)
# refuses an agent's `git push` of any commit not recorded there, and of a
# commit whose branch changes Java unless the pass was --full.

set -uo pipefail
cd "$(git rev-parse --show-toplevel)"
ROOT="$PWD"

BASE=origin/master
FULL=0
ALL=0
VALIDATE=0
while [ $# -gt 0 ]; do
  case "$1" in
    --base) BASE="$2"; shift 2 ;;
    --full) FULL=1; shift ;;
    --all) ALL=1; FULL=1; shift ;;
    --validate-steps) VALIDATE=1; ALL=1; FULL=1; shift ;;
    -h|--help) sed -n '24,60p' "$0"; exit 0 ;;
    *) echo "pre-push-gates: unknown argument $1" >&2; exit 2 ;;
  esac
done

RUN="python3 scripts/ci/run-workflow-steps.py"
WF=.github/workflows
FAILED=()
SKIPPED=()
note() { printf '\n=== %s\n' "$*"; }
gate() {  # gate <label> <command...>
  local label="$1"; shift
  if [ "$VALIDATE" = 1 ]; then
    # Only the workflow-step runs, and only their step names are checked.
    case " $* " in *run-workflow-steps.py*) ;; *) return 0 ;; esac
    if CN1_RUN_WORKFLOW_VALIDATE_ONLY=1 "$@"; then echo "steps ok: $label"; else FAILED+=("$label"); fi
    return 0
  fi
  note "$label"
  if "$@"; then echo "--- PASS: $label"; else echo "--- FAIL: $label"; FAILED+=("$label"); fi
}
skip() { SKIPPED+=("$1: $2"); }

# ---------------------------------------------------------------- the diff ---
if [ "$VALIDATE" = 1 ]; then
  CHANGED=""; SEL=""
  selected() { return 0; }
  changed() { return 0; }
else
if ! git rev-parse --verify -q "$BASE" >/dev/null; then
  echo "pre-push-gates: $BASE does not exist; git fetch origin master first" >&2
  exit 2
fi
MB="$(git merge-base "$BASE" HEAD)"
START_HEAD="$(git rev-parse HEAD)"
if [ -n "$(git status --porcelain --untracked-files=no)" ]; then
  echo "WARNING: uncommitted changes. CI judges COMMITS, and so do the header gate and"
  echo "         the selector here ($(git rev-parse --short "$MB")..HEAD). Commit, then run again."
fi
CHANGED="$(git diff --name-only "$MB" HEAD)"
if [ -z "$CHANGED" ] && [ "$ALL" = 0 ]; then
  echo "pre-push-gates: nothing committed since $BASE"; exit 0
fi
echo "Changed files since $(git rev-parse --short "$MB"): $(printf '%s\n' "$CHANGED" | grep -c .)"

# CI's own selector over .github/ci/ci-members.json decides what runs.
# (bash 3.2 -- macOS /bin/bash -- has no associative arrays: keep the lines.)
# shellcheck disable=SC2086
CHANGED_FILES=()
while IFS= read -r f; do [ -n "$f" ] && CHANGED_FILES+=("$f"); done <<< "$CHANGED"
SEL="$(python3 scripts/ci/select-ci-members.py --event pull_request --files "${CHANGED_FILES[@]}")"
selected() { [ "$ALL" = 1 ] || printf '%s\n' "$SEL" | grep -qx "$1=true"; }
changed() { [ "$ALL" = 1 ] || printf '%s\n' "$CHANGED" | grep -qE "$1"; }
fi

# ------------------------------------------------------- tool version pins ---
pin_check() {  # pin_check <tool> <pinned> <actual>
  case "$2" in ''|latest) return ;; esac
  [ "$2" = "$3" ] || echo "WARNING: local $1 is $3, CI pins $2; a clean local run can still fail CI. Install $2."
}
command -v vale >/dev/null && pin_check vale \
  "$(grep -oE 'VALE_VERSION="[0-9.]+"' $WF/developer-guide-docs.yml | head -1 | cut -d'"' -f2)" \
  "$(vale --version | awk '{print $3}')"
command -v hugo >/dev/null && pin_check hugo \
  "$(grep -oE "hugo-version: '[^']+'" $WF/website-docs.yml | head -1 | cut -d"'" -f2)" \
  "$(hugo version | sed -E 's/^hugo v([0-9.]+).*/\1/')"

# JDKs: tools/env.sh gives JDK 8 for Maven; the jobs that run on 17 get 17.
# shellcheck disable=SC1091
[ -f tools/env.sh ] && source tools/env.sh >/dev/null 2>&1
JDK17="${JAVA17_HOME:-}"
if [ -z "$JDK17" ] && [ -x /usr/libexec/java_home ]; then JDK17="$(/usr/libexec/java_home -v 17 2>/dev/null || true)"; fi
REPO="$ROOT/maven/.m2-repo"
export MAVEN_OPTS="${MAVEN_OPTS:-} -Dmaven.repo.local=$REPO"
export CN1_MAVEN_REPO_LOCAL="$REPO"
on17() { if [ "$VALIDATE" = 1 ]; then "$@"; return; fi
         if [ -z "$JDK17" ]; then echo "no JDK 17: set JAVA17_HOME" >&2; return 1; fi
         JAVA_HOME="$JDK17" PATH="$JDK17/bin:$PATH" "$@"; }
# website-docs.yml runs scripts/website/build.sh on JDK 25: the skin designer
# it builds targets release 17, so tools/env.sh's JDK 8 cannot compile it.
JDK25="${JAVA25_HOME:-}"
if [ -z "$JDK25" ] && [ -x /usr/libexec/java_home ]; then JDK25="$(/usr/libexec/java_home -v 25 2>/dev/null || true)"; fi
on25() { if [ "$VALIDATE" = 1 ]; then "$@"; return; fi
         if [ -z "$JDK25" ]; then echo "no JDK 25: set JAVA25_HOME" >&2; return 1; fi
         JAVA_HOME="$JDK25" PATH="$JDK25/bin:$PATH" "$@"; }

# Snapshots in this checkout's repository, for the gates that compile against
# Codename One. Installed once, and reinstalled when
# the branch touches what it installs.
SNAPSHOTS_READY=0
need_snapshots() {
  [ "$SNAPSHOTS_READY" = 1 ] && return 0
  [ "$VALIDATE" = 1 ] && return 0
  # Keyed on the sources themselves, not on this branch's diff: merging master
  # brings new core without the branch touching it, and the old key then kept
  # snapshots that lacked master's new API (the site build failed compiling
  # the JavaScript port against them).
  local tree
  tree="$( (git ls-tree -r HEAD -- CodenameOne Ports/JavaSE Ports/Android Ports/CLDC11 Ports/JavaScriptPort maven vm/JavaAPI vm/backend; git diff HEAD -- CodenameOne Ports maven vm) | git hash-object --stdin)"
  if [ -f "$REPO/com/codenameone/codenameone-maven-plugin/8.0-SNAPSHOT/codenameone-maven-plugin-8.0-SNAPSHOT.jar" ] && [ -f "$REPO/com/codenameone/codenameone-javac/8.0-SNAPSHOT/codenameone-javac-8.0-SNAPSHOT.jar" ] &&
     [ "$(cat "$REPO/.cn1-snapshot-tree" 2>/dev/null)" = "$tree" ]; then
    SNAPSHOTS_READY=1; return 0
  fi
  note "installing Codename One snapshots into maven/.m2-repo"
  # Every module, as the snippet workflow's setup-workspace bootstrap does (the
  # Playground needs codenameone-javac, which the docs workflow's subset lacks),
  # but without setup-workspace's writes to ../cn1-binaries and ~/.codenameone.
  # JDK 17, as CI: it is what activates the flutter-modules profile.
  if (cd maven && on17 mvn -B -q -ntp install -Plocal-dev-javase -DskipTests -Dmaven.javadoc.skip=true \
        -Dmaven.source.skip=true -Dspotbugs.skip=true -Dpmd.skip=true -Dcheckstyle.skip=true); then
    echo "$tree" > "$REPO/.cn1-snapshot-tree"
    SNAPSHOTS_READY=1
  else
    FAILED+=("installing snapshots (mvn install -Plocal-dev-javase)"); return 1
  fi
}

# ------------------------------------------------- tier 1: always, seconds ---
# source-gates.yml in full: control characters, @author/@since, package-info,
# Play isolation, 16 KB alignment, and the copyright header check against the
# merge base (a bare check-copyright-headers.sh only sees the working tree,
# which is how committed files slipped through).
gate "source-gates.yml (all steps)" $RUN $WF/source-gates.yml --job source-gates \
  --all-run-steps --keep-going --base "$BASE"

# pr.yml's first step is a source check that needs no build: classic /**
# javadoc in the core or CLDC11 fails build-test before Java is even set up.
# Missing here, it let a PR through every local gate and failed CI in a minute.
if selected pr; then
  gate "pr.yml markdown docs" $RUN $WF/pr.yml --job build-test --keep-going --base "$BASE" \
    --step "Validate Java 25 markdown docs style (CodenameOne + CLDC11)"
fi

# Not only workflow changes: its tests check the CURRENT tree's
# screenshot tests against docs/website/data/port_status.json, so a new
# hellocodenameone test or a manifest edit can fail it with no file under
# .github/ touched -- a test without a screenshot_mappings entry reached CI that
# way, and failed detect and check-workflows together.
if changed '^\.github/|^scripts/ci/|^scripts/hellocodenameone/|^docs/website/data/port_status'; then
  gate "check-workflows.yml (all steps)" $RUN $WF/check-workflows.yml --job check-workflows \
    --all-run-steps --keep-going --base "$BASE"
fi

# Starter launchers (its own path-filtered workflow, not a ci.yml member):
# archetype launchers vs the Initializr's embedded copies, and real Initializr
# downloads for every template -- a new sample trips its naming rules.
if changed '^scripts/initializr/|^maven/cn1app-archetype/|^scripts/(sync-initializr-launchers|test-starter-launchers)\.py|^scripts/tests/generate-initializr-fixtures\.py|^scripts/[a-z0-9-]+/common/src/main/resources/'; then
  gate "Initializr launcher parity" python3 scripts/sync-initializr-launchers.py
  gate "Initializr downloads" on17 python3 scripts/tests/generate-initializr-fixtures.py "$(mktemp -d)/initializr-fixtures"
fi

# The Initializr's templates are copies of the samples, their tests included, and
# samples.yml compares each with its sample. A change to one test, with the
# template left behind, passed every gate here and failed there.
if changed '^scripts/[a-z0-9-]+/|^scripts/(sync-initializr-template|python-template)\.py|^\.github/workflows/samples\.yml'; then
  gate "samples.yml Initializr templates" $RUN $WF/samples.yml --job template-sync \
    --all-run-steps --keep-going --base "$BASE"
fi

# ---------------------------------------------- tier 2: docs, minutes ---
if selected developer-guide-docs; then
  DOC_STEPS=(--step "Render the build hint table"
             --step "Verify developer guide images are referenced"
             --step "Validate developer guide snippets"
             --step "Check the guide's snippet twins in every language"
             --step "Determine publication metadata"
             --step "Run Asciidoctor lint"
             --step "Check developer guide structure, cross-references, code blocks and links"
             --step "Build Developer Guide HTML and PDF"
             --step "Sync Vale styles"
             --step "Run Vale style linter"
             --step "Run paragraph capitalization check"
             --step "Run LanguageTool grammar check"
             --step "Check for unused developer guide images"
             --step "Fail build on developer guide quality issues")
  if [ "$FULL" = 1 ] && need_snapshots; then
    DOC_STEPS=(--step "Build Codename One demos" "${DOC_STEPS[@]}")
    gate "developer-guide-docs.yml" on17 $RUN $WF/developer-guide-docs.yml --job build --keep-going --base "$BASE" "${DOC_STEPS[@]}"
  else
    # Without the demos built the guide's Java snippets cannot be compiled; the
    # inline-block and include checks -- what pull requests actually trip -- still run.
    CN1_GUIDE_SNIPPETS_NO_COMPILE=1 gate "developer-guide-docs.yml" on17 $RUN $WF/developer-guide-docs.yml --job build --keep-going --base "$BASE" "${DOC_STEPS[@]}"
    skip "guide Java snippet compile" "needs the demos built; --full does it"
  fi
  skip "guide figures are current" "needs the demo screenshot build; CI only"
fi

if selected check-doc-snippets; then
  # Javadoc in CodenameOne/src is a Playground snippet too: a core-only change fails here.
  if need_snapshots; then
    gate "Playground snippets (check-doc-snippets.py)" on17 \
      env SNIPPET_MVN_ARGS="-Dmaven.repo.local=$REPO" scripts/check-doc-snippets.py
  fi
fi

if selected blog-prose; then
  gate "blog-prose.yml" $RUN $WF/blog-prose.yml --job gate --keep-going --base "$BASE" \
    --step "Detect changed prose and diagram rendering inputs" --step "Test blog prose gate" \
    --step "Every SVG in a post has a PNG for syndication" --step "Validate LinkedIn queue inputs" \
    --step "Run net-new prose gate" --step "Fail on net-new findings"
  if [ "$FULL" = 1 ]; then
    # The workflow's "Install Playwright browsers" is npm ci plus apt-level OS
    # deps for Linux; locally only the npm half applies (scripts/node_modules
    # is gitignored).
    if [ "$VALIDATE" = 0 ] && [ ! -d scripts/node_modules/playwright ]; then
      note "installing Playwright into scripts/node_modules"
      (cd scripts && npm ci && npx playwright install chromium firefox) || FAILED+=("installing Playwright")
    fi
    gate "blog-prose.yml Mermaid diagrams" $RUN $WF/blog-prose.yml --job gate --keep-going --base "$BASE" \
      --step "Test Mermaid render gate" --step "Build minified blog pages including upcoming posts" \
      --step "Validate blog Mermaid diagrams"
  else
    skip "blog Mermaid diagrams" "--full renders and validates them"
  fi
fi

if selected website-docs; then
  gate "website-docs.yml unit checks" $RUN $WF/website-docs.yml --job build --keep-going --base "$BASE" \
    --step "Check redirect rule ordering" --step "Test website search index" \
    --step "Test developer guide chapter generation" \
    --step "Check developer guide links against the routes this site serves"
  if [ "$FULL" = 1 ]; then
    # As website-docs.yml runs it: against this checkout's snapshots, which is
    # what switches the site apps (Skin Designer, Initializr) to JDK 17; without
    # it they compile with JDK 8 and fail on "invalid target release". The build
    # rewrites a tracked fetch timestamp and an unignored bundle; both are put
    # back so a clean pass can be recorded.
    gate "Hugo site build (scripts/website/build.sh)" env WEBSITE_BOOTSTRAP_CN1_SNAPSHOTS=true \
      JAVA17_HOME="$JDK17" scripts/website/build.sh
    git checkout -q -- docs/website/data/cn1libs.json 2>/dev/null || true
    rm -rf docs/website/static/skindesigner-app
  else
    skip "Hugo site build" "--full runs scripts/website/build.sh (local Hugo must match the CI pin)"
  fi
  skip "website-docs built-site checks (links, redirects, RSS, API reference, Playground/Initializr pages)" "CI only"
fi

# ----------------------------------- tier 3: Maven static analysis (--full) ---
if selected pr; then
  if [ "$FULL" = 1 ]; then
    rm -f maven/*/target/spotbugsXml.xml maven/*/target/pmd.xml vm/ByteCodeTranslator/target/spotbugsXml.xml
    # pr.yml passes -Dcn1.binaries: the javase profile that puts jfxrt/jcef on
    # the class path activates only on that property, not on the default path.
    CN1BIN="${CN1_BINARIES:-$ROOT/maven/target/cn1-binaries}"
    [ -f "$CN1BIN/jfxrt.jar" ] || CN1BIN="$ROOT/../cn1-binaries"
    export CN1BIN
    gate "Maven verify (SpotBugs/PMD/Checkstyle reports)" bash -c '
      cd maven && mvn -B -q -DskipTests=true -Dcn1.binaries="$CN1BIN" -Pcompile-android -pl android,ios,project-model,android-res-compiler,android-compat,build-engine,codenameone-maven-plugin,codenameone-gradle-plugin,javac,code-model,db-model,ui-model -am verify &&
      mvn -B -q -DunitTests -DskipTests=true -pl core-unittests verify &&
      mvn -B -q -DskipTests=true -f ../vm/ByteCodeTranslator/pom.xml verify'
    # The report script reads only the directories in QUALITY_REPORT_TARGET_DIRS
    # and falls back to <root>/target, where nothing is written: run bare, it
    # found no report, judged nothing and passed while core-unittests' pmd.xml
    # held live findings. Read pr.yml's own list so the two cannot drift, and
    # require a report from every project built above -- the stale ones were
    # deleted first, so a project that stopped producing one fails here.
    QUALITY_REPORT_TARGET_DIRS="$(sed -n 's/^ *QUALITY_REPORT_TARGET_DIRS: *//p' .github/workflows/pr.yml | head -1)"
    [ -n "$QUALITY_REPORT_TARGET_DIRS" ] || { echo "pr.yml names no QUALITY_REPORT_TARGET_DIRS" >&2; exit 1; }
    export QUALITY_REPORT_TARGET_DIRS
    export QUALITY_REPORT_REQUIRED_SPOTBUGS=core-unittests:android:ios:ByteCodeTranslator:codenameone-maven-plugin:build-engine:project-model:codenameone-gradle-plugin:javac:code-model:db-model:ui-model:android-res-compiler:android-compat
    export QUALITY_REPORT_REQUIRED_PMD=core-unittests
    gate "quality report (zero SpotBugs/PMD findings)" python3 .github/scripts/generate-quality-report.py
    gate "build hint catalog" scripts/check-build-hint-catalog.sh
    gate "cast semantics" scripts/check-cast-semantics.sh
  else
    skip "SpotBugs/PMD/Checkstyle, build hint catalog" "Java changed: run --full before pushing (PMD is judged only by the report script, never by mvn verify)"
  fi
fi

# Every member CI's selector picked that this script has no gate for is named,
# so a silent gap cannot read as a pass.
if [ "$VALIDATE" = 0 ]; then
  for m in $(printf '%s\n' "$SEL" | sed -n 's/=true$//p'); do
    case "$m" in
      any|pr|developer-guide-docs|check-doc-snippets|blog-prose|website-docs) ;;
      javadocs) skip "javadocs (build_javadocs.sh, doclint -Werror)" "needs a JDK 25 javadoc; CI only" ;;
      *) skip "$m" "CI only (device, native or language suite)" ;;
    esac
  done
fi

# --------------------------------------------------------------- summary ---
if [ "$VALIDATE" = 1 ]; then
  if [ ${#FAILED[@]} -gt 0 ]; then
    for f in "${FAILED[@]}"; do echo "STALE STEP NAMES  $f"; done
    echo "A workflow step this script runs was renamed or removed; update scripts/pre-push-gates.sh."
    exit 1
  fi
  echo "Every workflow step scripts/pre-push-gates.sh names exists."; exit 0
fi
note "Summary"
for s in "${SKIPPED[@]:-}"; do [ -n "$s" ] && echo "NOT RUN  $s"; done
if [ ${#FAILED[@]} -gt 0 ]; then
  for f in "${FAILED[@]}"; do echo "FAILED   $f"; done
  echo "Do not push: CI fails on the same checks."
  exit 1
fi
echo "All selected local gates passed. Left to CI: device and screenshot suites, perf gates, Xcode/Android builds."

# The push stamp read by scripts/ci/claude-pre-push-hook.py. Only for a clean
# tree: the checks read the working tree, so a dirty pass says nothing about HEAD.
# Format: <sha> <quick|full> <java 0|1>; java=1 means the pr member was selected
# and the hook then demands a full pass.
# Untracked files under the trees the gates read count too: a new .java or
# chapter the checks saw but HEAD lacks.
DIRTY="$( { git status --porcelain --untracked-files=no
  git status --porcelain --untracked-files=all -- CodenameOne Ports maven vm docs scripts .github \
    | grep '^?? ' | grep -v '^?? maven/\.m2-repo/' \
    | grep -E '\.(java|kt|py|sh|js|ts|css|html|adoc|asciidoc|md|ya?ml|json|xml|properties|png|svg|jpe?g|gif)$'
} )"
# (an untracked scratch .db or log is nothing a gate reads; a source or doc file is)
if [ -n "$DIRTY" ]; then
  echo "Not recorded for push: uncommitted or untracked files the gates may have read:"
  printf '%s\n' "$DIRTY" | head -10
  echo "Commit (or remove) them and run again."
  exit 1
fi
if [ "$(git rev-parse HEAD)" != "$START_HEAD" ]; then
  echo "Not recorded for push: HEAD moved during the run. Run again."
  exit 1
fi
JAVA=0; selected pr && JAVA=1
MODE=quick; [ "$FULL" = 1 ] && MODE=full
STAMP="$(git rev-parse --path-format=absolute --git-common-dir)/cn1-pre-push-gates"
echo "$(git rev-parse HEAD) $MODE $JAVA" >> "$STAMP"
TMP_STAMP="$(mktemp "$STAMP.XXXXXX")" && tail -n 200 "$STAMP" > "$TMP_STAMP" && mv "$TMP_STAMP" "$STAMP"
echo "Recorded $(git rev-parse --short HEAD) ($MODE) as cleared to push."
