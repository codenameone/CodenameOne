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
# It decides WHAT to run with CI's own selector
# (scripts/ci/select-ci-members.py over .github/ci/ci-members.json) and runs
# the workflow steps THEMSELVES through scripts/ci/run-workflow-steps.py, so a
# check changed in a workflow changes here too, and a renamed step fails here
# loudly instead of silently disappearing. A few steps set up a runner around the
# script they call, or run much more with it; those scripts are called here, and
# stands_for names the step, which must still exist as well.
#
#   scripts/pre-push-gates.sh            # every gate this branch's diff selects
#   scripts/pre-push-gates.sh --full     # also SpotBugs/PMD/Checkstyle/Error Prone, the site build
#                                        # and the guide's Java snippet compile
#   scripts/pre-push-gates.sh --all      # every gate, whatever the diff
#   scripts/pre-push-gates.sh --base REV # diff against REV (default origin/master); a pass
#                                        # is recorded only when REV leaves no commit out
#   scripts/pre-push-gates.sh --validate-steps
#                                        # only check that every workflow step named
#                                        # here still exists (check-workflows.yml runs it)
#
# Gates that need Codename One built (the Playground snippets, guide snippet
# compile, the static analysis of --full) install the snapshots into THIS checkout's maven/.m2-repo first
# (mvn install -Plocal-dev-javase on JDK 17) -- once, and again only when the
# sources they are built from are others. Never ~/.m2: the checkouts share it.
#
# Exit status: 0 all selected gates passed and HEAD was recorded, 1 a gate failed (CI
# fails the same way, except for the review, which only runs here) or HEAD was not
# recorded, for the reason printed, 2 bad usage, or git or the selector could not tell what
# changed. With --help, and with nothing committed since the base unless --all is given, it is 0 as
# well, and nothing is recorded; with --validate-steps it is 1 when a step or setting it reads is gone, else 0. Every selected gate
# runs either way, so one pass shows everything. See "Before every push" in CLAUDE.md.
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
    --base) [ $# -ge 2 ] || { echo "pre-push-gates: --base needs a revision" >&2; exit 2; }
      BASE="$2"; shift 2 ;;
    --full) FULL=1; shift ;;
    --all) ALL=1; FULL=1; shift ;;
    --validate-steps) VALIDATE=1; ALL=1; FULL=1; shift ;;
    -h|--help) awk 'NR >= 24 { if (!/^#/) exit; print }' "$ROOT/scripts/pre-push-gates.sh"; exit ;;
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
stands_for() {  # stands_for <workflow> <job> <step>: what the gate after it calls by itself
  [ "$VALIDATE" = 0 ] || gate "$1: $3" python3 scripts/ci/run-workflow-steps.py ".github/workflows/$1" --job "$2" --step "$3" --allow-empty ""  # its name is all that is used
}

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
if ! MB="$(git merge-base "$BASE" HEAD)" || ! START_HEAD="$(git rev-parse HEAD)" \
    || ! CHANGED="$(git -c core.quotePath=off diff --name-only "$MB" HEAD)"; then
  echo "pre-push-gates: git cannot compare HEAD with $BASE" >&2
  exit 2
fi
if [ -n "$(git status --porcelain --untracked-files=no)" ]; then
  echo "WARNING: uncommitted changes. CI judges COMMITS, and so do the header gate and"
  echo "         the selector here ($(git rev-parse --short "$MB")..HEAD). Commit, then run again."
fi
if [ -z "$CHANGED" ] && [ "$ALL" = 0 ]; then
  echo "pre-push-gates: nothing committed since $BASE"; exit 0
fi
echo "Changed files since $(git rev-parse --short "$MB"): $(printf '%s\n' "$CHANGED" | grep -c .)"

# CI's own selector over .github/ci/ci-members.json decides what runs.
# (bash 3.2 -- macOS /bin/bash -- has no associative arrays: keep the lines.)
# shellcheck disable=SC2086
CHANGED_FILES=()
while IFS= read -r f; do [ -n "$f" ] && CHANGED_FILES+=("$f"); done <<< "$CHANGED"
if ! SEL="$(python3 scripts/ci/select-ci-members.py --event pull_request --files ${CHANGED_FILES[@]+"${CHANGED_FILES[@]}"})" || [ -z "$SEL" ]; then
  # Without its answer nothing would be selected, and a Java change would be recorded as one without Java.
  echo "pre-push-gates: scripts/ci/select-ci-members.py did not say which gates to run" >&2
  exit 2
fi
selected() { [ "$ALL" = 1 ] || grep -qx "$1=true" <<< "$SEL"; }
# No pipe into grep -q: it leaves at the first match, and with pipefail a list over 64 KB then counts as no match.
changed() { [ "$ALL" = 1 ] || grep -qE "$1" <<< "$CHANGED"; }
fi

# ------------------------------------------------------- tool version pins ---
pin_check() {  # pin_check <tool> <pinned> <actual>
  case "$2" in ''|latest) return ;; esac
  [ "$2" = "$3" ] || echo "WARNING: local $1 is $3, CI pins $2; a clean local run can still fail CI. Install $2."
}
VALE_PIN="$(grep -oE 'VALE_VERSION="[0-9.]+"' $WF/developer-guide-docs.yml | head -1 | cut -d'"' -f2)"
HUGO_PIN="$(grep -oE "hugo-version: '[^']+'" $WF/website-docs.yml | head -1 | cut -d"'" -f2)"
[ -n "$VALE_PIN" ] || FAILED+=("VALE_VERSION in developer-guide-docs.yml")
[ -n "$HUGO_PIN" ] || FAILED+=("hugo-version in website-docs.yml")
command -v vale >/dev/null && pin_check vale "$VALE_PIN" \
  "$(vale --version | awk '{print $3}')"
command -v hugo >/dev/null && pin_check hugo "$HUGO_PIN" \
  "$(hugo version | sed -E 's/^hugo v([0-9.]+).*/\1/')"

# JDKs: tools/env.sh gives JDK 8 for Maven; the jobs that run on 17 get 17.
# shellcheck disable=SC1091
[ -f tools/env.sh ] && source tools/env.sh >/dev/null 2>&1
# java_home answers with another JDK when it has none of the version, so what a JDK says it is counts.
find_jdk() {  # find_jdk <major> <java_home's name for it> <home>...
  local major="$1" named="$2" home; shift 2
  for home in "$@" "$( [ -x /usr/libexec/java_home ] && /usr/libexec/java_home -v "$named" 2>/dev/null)"; do
    if [ -n "$home" ] && grep -qE "^JAVA_VERSION=\"(1\\.)?$major[\".+-]" "$home/release" 2>/dev/null; then echo "$home"; return; fi
  done
}
JDK8="$(find_jdk 8 1.8 "${JAVA8_HOME:-}" "${JAVA_HOME:-}")"
JDK17="$(find_jdk 17 17 "${JAVA17_HOME:-}")"
REPO="$ROOT/maven/.m2-repo"
export MAVEN_OPTS="${MAVEN_OPTS:-} -Dmaven.repo.local=$REPO"
export CN1_MAVEN_REPO_LOCAL="$REPO"
on8() { if [ "$VALIDATE" = 1 ]; then "$@"; return; fi
        if [ -z "$JDK8" ]; then echo "no JDK 8: set JAVA8_HOME to one" >&2; return 1; fi
        JAVA_HOME="$JDK8" PATH="$JDK8/bin:$PATH" "$@"; }
on17() { if [ "$VALIDATE" = 1 ]; then "$@"; return; fi
         if [ -z "$JDK17" ]; then echo "no JDK 17: set JAVA17_HOME to one" >&2; return 1; fi
         JAVA_HOME="$JDK17" PATH="$JDK17/bin:$PATH" "$@"; }

# The builds read cn1-binaries in maven/target, where CI puts it; without it Maven downloads all
# of it. setup-workspace.sh puts it beside this checkout.
BINARIES="${CN1_BINARIES:-$ROOT/../cn1-binaries}"
if [ "$VALIDATE" = 0 ] && [ ! -e maven/target/cn1-binaries ] && [ -f "$BINARIES/jfxrt.jar" ]; then
  mkdir -p maven/target && ln -sfn "$(cd "$BINARIES" && pwd)" maven/target/cn1-binaries
fi

# Snapshots in this checkout's repository, for the gates that compile against
# Codename One. Installed once, and reinstalled when
# the sources they are built from are others.
SNAPSHOTS_READY=0
# Keyed on the sources themselves, not on this branch's diff: merging master
# brings new core without the branch touching it, and the old key then kept
# snapshots that lacked master's new API (the site build failed compiling
# the JavaScript port against them). These are the directories the poms under
# maven/ read: the committed files, what was changed since, and files git does not know yet.
SNAPSHOT_SOURCES=(CodenameOne CodenameOneDesigner Factory Ports Themes maven vm tests/conformance tools/foldable-skins
                  scripts/initializr/common scripts/kmp-bench scripts/cn1lib-api-check ':(exclude)maven/.m2-repo')
snapshot_tree() {
  (git ls-tree -r HEAD -- "${SNAPSHOT_SOURCES[@]:0:${#SNAPSHOT_SOURCES[@]}-1}"
   git diff --binary HEAD -- "${SNAPSHOT_SOURCES[@]}"
   git ls-files -z --others --exclude-standard -- "${SNAPSHOT_SOURCES[@]}" | xargs -0 shasum /dev/null) | git hash-object --stdin
}
# Before anything else that installs this tree's modules there: what the key says is then no longer
# all from the tree it names. If that is this very tree, it stays true.
snapshots_mixed() {
  [ "$VALIDATE" = 1 ] && return 0
  [ "$(cat "$REPO/.cn1-snapshot-tree" 2>/dev/null)" = "$(snapshot_tree)" ] || rm -f "$REPO/.cn1-snapshot-tree"
}
need_snapshots() {
  [ "$SNAPSHOTS_READY" = 1 ] && return 0
  [ "$VALIDATE" = 1 ] && return 0
  local tree
  tree="$(snapshot_tree)"
  if [ -f "$REPO/com/codenameone/codenameone-maven-plugin/8.0-SNAPSHOT/codenameone-maven-plugin-8.0-SNAPSHOT.jar" ] && [ -f "$REPO/com/codenameone/codenameone-javac/8.0-SNAPSHOT/codenameone-javac-8.0-SNAPSHOT.jar" ] &&
     [ "$(cat "$REPO/.cn1-snapshot-tree" 2>/dev/null)" = "$tree" ]; then
    SNAPSHOTS_READY=1; return 0
  fi
  note "installing Codename One snapshots into maven/.m2-repo"
  rm -f "$REPO/.cn1-snapshot-tree"  # an install that stops half way leaves modules of two trees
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

# ---------------------------------------------------------- tier 1: always ---
# Seconds each, but for source-gates.yml, whose self-tests of the review and dependency gates
# and whose look-up of new dependencies take minutes together.
# Every changed file read in full by a review agent, and everything it found fixed. Read from their transcripts, which only this machine has; CI never runs this.
if [ "$VALIDATE" = 0 ]; then
  gate "review: every changed file read, no finding left (review-gate.py)" python3 scripts/review-gate.py check
fi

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
if changed '^\.github/|^scripts/ci/|^scripts/pre-push-gates\.sh$|^scripts/hellocodenameone/|^docs/website/data/port_status'; then
  gate "check-workflows.yml (all steps)" $RUN $WF/check-workflows.yml --job check-workflows \
    --all-run-steps --keep-going --base "$BASE"
fi

# Starter launchers (its own path-filtered workflow, not a ci.yml member):
# archetype launchers vs the Initializr's embedded copies, and real Initializr
# downloads for every template -- a new sample trips its naming rules.
if changed '^scripts/initializr/|^maven/cn1app-archetype/|^scripts/(sync-initializr-launchers|test-starter-launchers)\.py|^scripts/tests/generate-initializr-fixtures\.py|^scripts/[a-z0-9-]+/common/src/main/resources/'; then
  stands_for starter-launchers.yml launchers "Check embedded Initializr launcher parity"
  stands_for starter-launchers.yml launchers "Generate, extract and execute real Initializr downloads"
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
  stands_for check-doc-snippets.yml doc-snippets "Check documentation snippets"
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
    stands_for blog-prose.yml gate "Install Playwright browsers"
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
    --step "Check developer guide links against the routes this site serves" \
    --allow-empty secrets.  # the job's keys for Cloudflare, which none of these uses
  if [ "$FULL" = 1 ]; then
    # As website-docs.yml runs it: against this checkout's snapshots, which is
    # what switches the site apps (Skin Designer, Initializr) to JDK 17; without
    # it they compile with JDK 8 and fail on "invalid target release". The build
    # rewrites a tracked fetch timestamp, which is put back so a clean pass can
    # be recorded, and leaves a bundle that git ignores, which is removed so no
    # later build finds an old one. Neither when it was already here: then it is
    # somebody's work.
    LIBS=docs/website/data/cn1libs.json BUNDLE=docs/website/static/skindesigner-app
    LIBS_CLEAN=0 BUNDLE_NEW=0
    # Also when the run is stopped half way: the next one would take them for that work.
    restore_site() {
      [ "$LIBS_CLEAN" = 0 ] || git checkout -q -- "$LIBS"
      [ "$BUNDLE_NEW" = 0 ] || rm -rf "$BUNDLE"
      LIBS_CLEAN=0 BUNDLE_NEW=0
    }
    if [ "$VALIDATE" = 0 ]; then
      git diff --quiet HEAD -- "$LIBS" && LIBS_CLEAN=1
      [ -e "$BUNDLE" ] || BUNDLE_NEW=1
    fi
    trap restore_site EXIT
    trap 'exit 130' HUP INT TERM
    snapshots_mixed
    stands_for website-docs.yml build "Build website"
    gate "Hugo site build (scripts/website/build.sh)" env WEBSITE_BOOTSTRAP_CN1_SNAPSHOTS=true HUGO_BUILD_FUTURE=true \
      JAVA17_HOME="$JDK17" scripts/website/build.sh
    restore_site
    trap - EXIT HUP INT TERM
  else
    skip "Hugo site build" "--full runs scripts/website/build.sh (local Hugo must match the CI pin)"
  fi
  skip "website-docs API references, Initializr and Playground in the site, and built-site checks (links, redirects, RSS, pages)" "CI only"
fi

# ----------------------------------- tier 3: Maven static analysis (--full) ---
if selected pr; then
  if [ "$FULL" = 1 ]; then
    # pr.yml's own steps for its Java 8 leg, so a module added there is judged here as well. The old
    # reports go first: a project that stopped producing one then fails instead of being read again.
    [ "$VALIDATE" = 1 ] || rm -f maven/*/target/{spotbugsXml,pmd,checkstyle-result}.xml vm/ByteCodeTranslator/target/spotbugsXml.xml
    export JAVA_HOME_17="$JDK17"
    # The Python runtime builds against installed modules, as it does there.
    READY=0; need_snapshots && READY=1
    # JDK 17 has just compiled those, or did in an earlier run, and Maven calls that up to date on
    # JDK 8 too: a call to an API that JDK 8 lacks would pass here and not compile in CI.
    [ "$VALIDATE" = 1 ] || rm -rf {maven,maven/cn1-app-kit,vm}/*/target/{classes,test-classes,maven-status}
    # Its step runs the whole core test suite with it.
    stands_for pr.yml build-test "Run Unit Tests"
    gate "core-unittests verify, without its tests" on8 bash -c '
      cd maven && mvn -B -q -DskipTests=true -Plocal-dev-javase -DunitTests=true -Dmaven.javadoc.skip=true -pl core-unittests -am verify'
    if [ "$READY" = 1 ]; then
      gate "pr.yml static analysis" on8 $RUN $WF/pr.yml --job build-test --matrix java-version=8 --keep-going --base "$BASE" \
        --step "Run SpotBugs for ports, Maven plugin and backend runtime" \
        --step "Run SpotBugs for the Python runtime" --step "Run SpotBugs for ByteCodeTranslator" \
        --step "Check build hint catalog" --step "Check cast semantics" \
        --step "Generate quality report summary" \
        --allow-empty steps.publish-quality-previews. --allow-empty steps.upload-quality-artifacts.  # links in its summary
    else
      skip "pr.yml static analysis" "the snapshots did not build"
    fi
    skip "every other step of pr.yml (test suites, cn1lib builds, checks of natives, shaders, SQLite and the build hint file, Ant build, JavaDocs)" "CI only"
    # The verify above has just compiled these, and Maven then calls them up to date whatever
    # the compiler arguments are: Error Prone would read nothing and pass.
    [ "$VALIDATE" = 1 ] || rm -rf maven/{core,backend,backend-parparvm}/target/{classes,maven-status}
    snapshots_mixed
    gate "errorprone.yml" on17 $RUN $WF/errorprone.yml --job errorprone --keep-going --base "$BASE" \
      --step "Install errorprone-checks" --step "Run Error Prone over the core module" \
      --step "Run Error Prone over the backend runtime"
  else
    skip "SpotBugs/PMD/Checkstyle, Error Prone, build hint catalog" "Java changed: run --full before pushing (PMD is judged only by the report script, never by mvn verify)"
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
    for f in "${FAILED[@]}"; do echo "STALE NAME  $f"; done
    echo "A workflow step or setting this script uses was renamed or removed, or has no value here; update scripts/pre-push-gates.sh."
    exit 1
  fi
  echo "Every workflow step and setting scripts/pre-push-gates.sh names exists."; exit 0
fi
note "Summary"
for s in "${SKIPPED[@]:-}"; do [ -n "$s" ] && echo "NOT RUN  $s"; done
if [ ${#FAILED[@]} -gt 0 ]; then
  for f in "${FAILED[@]}"; do echo "FAILED   $f"; done
  echo "Do not push: CI fails on the same checks, and the review is checked nowhere else."
  exit 1
fi
echo "All selected local gates passed. Left to CI: device and screenshot suites, perf gates, Xcode/Android builds."

# The push stamp read by scripts/ci/claude-pre-push-hook.py. Only for a clean
# tree: the checks read the working tree, so a dirty pass says nothing about HEAD.
# Format: <sha> <quick|full> <java 0|1>; java=1 means the pr member was selected
# and the hook then demands a full pass.
# Untracked files under the trees the gates read count too: a new .java or
# chapter the checks saw but HEAD lacks.
# An answer git could not give is not a clean tree.
if ! TRACKED="$(git status --porcelain --untracked-files=no)" \
    || ! UNTRACKED="$(git status --porcelain --untracked-files=all)"; then
  echo "Not recorded for push: git status failed."
  exit 1
fi
DIRTY="$( { [ -z "$TRACKED" ] || printf '%s\n' "$TRACKED"
  printf '%s\n' "$UNTRACKED" \
    | grep '^?? ' | grep -vE '^\?\? "?maven/\.m2-repo/' \
    | grep -vE '\.(log|db|sqlite|tmp|bak|orig|rej|sw[op]|pid)"?$'
} )"
# (an untracked scratch .db or log is nothing a gate reads; any other file can be one that HEAD lacks)
if [ -n "$DIRTY" ]; then
  echo "Not recorded for push: uncommitted or untracked files the gates may have read:"
  printf '%s\n' "$DIRTY" | head -10
  echo "Commit (or remove) them and run again."
  exit 1
fi
if ! FORK="$(git merge-base origin/master HEAD)"; then
  echo "Not recorded for push: git cannot compare HEAD with origin/master; git fetch origin master first."
  exit 1
fi
if ! git merge-base --is-ancestor "$MB" "$FORK"; then
  echo "Not recorded for push: --base $BASE leaves out commits that are not on origin/master."
  exit 1
fi
# Again: an agent that was still reading when this started may have found something since.
if ! python3 scripts/review-gate.py check; then
  echo "Not recorded for push: the review is no longer complete."
  exit 1
fi
if [ "$(git rev-parse HEAD)" != "$START_HEAD" ]; then
  echo "Not recorded for push: HEAD moved during the run. Run again."
  exit 1
fi
JAVA=0; selected pr && JAVA=1
MODE=quick; [ "$FULL" = 1 ] && MODE=full
STAMP="$(git rev-parse --path-format=absolute --git-common-dir)/cn1-pre-push-gates"
# Only ever appended to: every worktree writes this file, and one that rewrote it could drop another's line.
if ! echo "$START_HEAD $MODE $JAVA" >> "$STAMP"; then
  echo "Not recorded for push: $STAMP cannot be written."
  exit 1
fi
echo "Recorded ${START_HEAD:0:10} ($MODE) as cleared to push."
