# shellcheck shell=bash
#
# Select the Xcode the iOS and macOS scripts build with.
#
# This used to be a twelve-line prologue copy-pasted into eight scripts and
# inlined again in three workflows, every copy hardcoding "Xcode_26*". Moving to
# the next Xcode meant eleven identical edits, and the copies had already drifted
# apart in their exit codes and their log prefixes.
#
# Resolution order:
#
#   1. $XCODE_APP                -- an explicit choice always wins, and is never
#                                   second-guessed on version. This is how you
#                                   try a newer Xcode before CI can.
#   2. $CN1_XCODE_MAJOR          -- the pinned major (default below), chosen from
#                                   every Xcode under /Applications by the version
#                                   its own xcodebuild reports. That covers
#                                   Xcode_26.1.app (the GitHub runner images),
#                                   Xcode27.app (a hand-installed beta) and plain
#                                   Xcode.app (an ordinary install) without
#                                   caring which of those a machine happens to
#                                   use. Newest matching version wins.
#   3. nothing                   -- fail, loudly, naming what was found instead.
#
# There is deliberately no fall-back to the ambient Xcode. Silently building
# with whatever xcode-select happens to point at is the opposite of a pin, and
# it is how a screenshot baseline gets reseeded from a different toolchain.
#
# Versions are read from `xcodebuild -version`, never inferred from the bundle
# name. A directory name is a claim; the binary is the answer, and they disagree
# often enough to matter -- a renamed bundle, a symlink, a beta installed over a
# release. Selecting on the reported version is also what makes it safe to
# consider plain /Applications/Xcode.app: it is accepted when it IS the pinned
# major and ignored when it is not, so the pin still means something. Globbing
# for "Xcode_26*" instead, as this used to, missed an ordinary install outright
# and would have trusted the name if it found one.

# The Xcode major the tree is validated against. Raising this is the one edit a
# toolchain move needs; every script and workflow reads it from here.
: "${CN1_XCODE_MAJOR:=27}"
# Optional exact release within that major (e.g. 27.1). Unset, the newest
# install of the major wins. Set it where an image carries several releases of
# one major and the leg's baselines were measured on a particular one: the
# xcode-27 image holds 27.0, 27.1 and 27.2, and "newest" would take 27.2.
: "${CN1_XCODE_VERSION_PIN:=}"

# Prints the version `xcodebuild -version` reports for the xcodebuild at $1,
# and succeeds only when that xcodebuild also exited 0. Tries three times.
#
# A good xcodebuild can abort (exit 134) on one call and answer on the next:
# on a macos-15 runner the step that selects Xcode 26 died that way once in
# fourteen jobs, after the same binary had already answered twice in the
# search. That last call had no `|| true`, so under `set -eo pipefail` the
# abort ended the step with no output at all. Retrying keeps a passing hiccup
# from failing a job; an xcodebuild that aborts three times running is still
# refused, and what it printed goes to stderr (a variable would not survive
# the command substitution callers run this in).
cn1_xcodebuild_version() {
    local xcodebuild="$1" attempt out="" status=0
    for attempt in 1 2 3; do
        status=0
        out="$("$xcodebuild" -version 2>&1)" || status=$?
        if [ "$status" -eq 0 ]; then
            printf '%s\n' "$out" | awk '/^Xcode /{print $2; exit}'
            return 0
        fi
        [ "$attempt" -lt 3 ] && sleep 2
    done
    echo "$xcodebuild -version exited $status three times; it printed:" >&2
    printf '%s\n' "$out" | tail -n 5 >&2
    return 1
}

# Usage: cn1_select_xcode [log_function]
# Exports DEVELOPER_DIR, XCODEBUILD, PATH and CN1_XCODE_VERSION on success.
# Returns non-zero on failure so the caller keeps its own exit code.
cn1_select_xcode() {
    local log="${1:-echo}"
    local explicit="no"
    local candidate=""

    if [ -n "${XCODE_APP:-}" ]; then
        explicit="yes"
        candidate="$XCODE_APP"
        if [ ! -x "$candidate/Contents/Developer/usr/bin/xcodebuild" ]; then
            "$log" "XCODE_APP=$XCODE_APP does not contain Contents/Developer/usr/bin/xcodebuild." >&2
            return 1
        fi
    else
        local app version major best_version="" seen=""
        for app in /Applications/Xcode*.app; do
            [ -x "$app/Contents/Developer/usr/bin/xcodebuild" ] || continue
            # Run it, then judge it on BOTH its output and its exit status, and
            # let neither kill the caller.
            #
            # Measured on the GitHub xcode-27 image, where /Applications holds the
            # real Xcode plus three symlinks to it:
            #
            #   Xcode_27_Release_Candidate.app -> prints "Xcode 27.0", exit 134
            #   Xcode_27.0.0.app / Xcode_27.0.app / Xcode.app -> 27.0, exit 0
            #
            # Two separate traps there. The crashing app is FIRST in glob order,
            # and a failing status out of a bare assignment lets `set -e` --
            # which every CI step here runs with -- kill selection on candidate
            # one, before any working Xcode is tried, with no output at all. So
            # the call sits in an `if`. And it prints a perfectly good version
            # BEFORE aborting, so checking the string alone accepts an Xcode
            # whose xcodebuild dies; here that was survivable only because all
            # four report 27.0 and the tie-break happens to keep the last, which
            # is luck rather than logic.
            #
            # An xcodebuild that cannot exit cleanly is not one to build with.
            if ! version="$(cn1_xcodebuild_version "$app/Contents/Developer/usr/bin/xcodebuild")"; then
                seen="$seen ?($app, unusable)"
                continue
            fi
            [ -n "$version" ] || continue
            seen="$seen $version($app)"
            major="${version%%.*}"
            [ "$major" = "$CN1_XCODE_MAJOR" ] || continue
            if [ -n "$CN1_XCODE_VERSION_PIN" ]; then
                # 27.1 also names 27.1.0; nothing else.
                case "$version" in
                    "$CN1_XCODE_VERSION_PIN"|"$CN1_XCODE_VERSION_PIN".0) ;;
                    *) continue ;;
                esac
            fi
            # sort -V so 26.10 beats 26.9, which a string compare gets backwards.
            if [ -z "$best_version" ] || \
               [ "$(printf '%s\n%s\n' "$best_version" "$version" | sort -V | tail -n 1)" = "$version" ]; then
                best_version="$version"
                candidate="$app"
            fi
        done
        if [ -z "$candidate" ]; then
            "$log" "No Xcode ${CN1_XCODE_VERSION_PIN:-$CN1_XCODE_MAJOR} under /Applications. Found:${seen:- none}." >&2
            "$log" "Set XCODE_APP to an installed Xcode, or CN1_XCODE_MAJOR to a version you have." >&2
            return 1
        fi
    fi

    export DEVELOPER_DIR="$candidate/Contents/Developer"
    export XCODEBUILD="$DEVELOPER_DIR/usr/bin/xcodebuild"
    export PATH="$DEVELOPER_DIR/usr/bin:$PATH"

    if ! CN1_XCODE_VERSION="$(cn1_xcodebuild_version "$XCODEBUILD")"; then
        "$log" "$XCODEBUILD stopped answering -version after it was selected." >&2
        return 1
    fi
    export CN1_XCODE_VERSION
    if [ -z "$CN1_XCODE_VERSION" ]; then
        "$log" "$XCODEBUILD did not report a version; the install looks incomplete." >&2
        return 1
    fi

    local actual_major="${CN1_XCODE_VERSION%%.*}"
    if [ "$explicit" = "yes" ]; then
        # An explicit override is the escape hatch, so a mismatch is reported and
        # allowed rather than refused -- but it is reported, because a build that
        # quietly used a different toolchain than the pin is worth seeing in a log.
        if [ "$actual_major" != "$CN1_XCODE_MAJOR" ]; then
            "$log" "XCODE_APP selects Xcode $CN1_XCODE_VERSION, not the pinned major $CN1_XCODE_MAJOR."
        fi
    elif [ "$actual_major" != "$CN1_XCODE_MAJOR" ]; then
        # Unreachable: the search above already selected on the reported version.
        # Kept so a future change to the search cannot quietly hand back the
        # wrong major.
        "$log" "$candidate reports Xcode $CN1_XCODE_VERSION, not the pinned major $CN1_XCODE_MAJOR." >&2
        return 1
    fi

    "$log" "Using Xcode $CN1_XCODE_VERSION"
    "$log" "Using DEVELOPER_DIR=$DEVELOPER_DIR"
    "$log" "Using XCODEBUILD=$XCODEBUILD"
    cn1_ensure_metal_toolchain "$log"
    return 0
}

# cn1_ensure_metal_toolchain [log_function]
#
# On a CI runner, downloads the Metal Toolchain for the selected Xcode when it
# has none. Since Xcode 26 the `metal` compiler is a separate component, and it
# is installed per Xcode build: a runner image that gains a newer Xcode gains it
# without one. The selection above takes the newest Xcode of the pinned major,
# so the day the xcode-27 image added Xcode_27.3_Release_Candidate.app every
# build that compiles CN1MetalShaders.metal moved to it and failed with
# "cannot execute tool 'metal' due to missing Metal Toolchain" -- in whichever
# workflow had not installed the component by hand, which was all but one.
# It belongs with the selection so that selecting an Xcode is enough to build
# with it. A step that runs a bare `xcodebuild` on the runner's default Xcode
# does not come through here and is not covered.
#
# The probe is the tool itself: `metal --version` exits non-zero with that same
# message when the component is absent. A developer's machine is left alone
# (the download is ~700 MB and theirs to choose); so is a failed download, which
# is reported and left for the build to fail on if it really needs the compiler.
# It is tried once per Xcode and job: a job selects an Xcode in many steps, and
# repeating a download that just failed spends each step's time limit on it.
cn1_ensure_metal_toolchain() {
    local log="${1:-echo}"
    [ "${GITHUB_ACTIONS:-}" = "true" ] || return 0
    if xcrun metal --version >/dev/null 2>&1; then
        return 0
    fi
    local tried="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/cn1-metal-toolchain-tried-$CN1_XCODE_VERSION"
    if [ -e "$tried" ]; then
        "$log" "Xcode $CN1_XCODE_VERSION has no Metal Toolchain and its download already failed in this job." >&2
        return 0
    fi
    : > "$tried" 2>/dev/null || true
    "$log" "Xcode $CN1_XCODE_VERSION has no Metal Toolchain; downloading it (about 700 MB, counted against this step's time limit)."
    if ! "$XCODEBUILD" -downloadComponent MetalToolchain >&2; then
        "$log" "Could not download the Metal Toolchain for Xcode $CN1_XCODE_VERSION." >&2
    fi
    if xcrun metal --version >/dev/null 2>&1; then
        return 0
    fi
    # Seen on the Xcode 27.3 runner image: -downloadComponent reports "Done
    # downloading" yet the toolchain is not registered with this Xcode, and
    # `xcrun metal` still fails. Exporting the component to a directory and
    # importing it from there registers it explicitly.
    local export_dir="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/cn1-metal-toolchain-$CN1_XCODE_VERSION"
    rm -rf "$export_dir"
    mkdir -p "$export_dir"
    "$log" "Metal Toolchain still missing after download; exporting and importing it for Xcode $CN1_XCODE_VERSION." >&2
    if "$XCODEBUILD" -downloadComponent MetalToolchain -exportPath "$export_dir" >&2; then
        local bundle
        bundle=$(find "$export_dir" -maxdepth 1 -name '*.exportedBundle' | head -1)
        if [ -n "$bundle" ]; then
            "$XCODEBUILD" -importComponent metalToolchain -importPath "$bundle" >&2 \
                || "$log" "Importing the Metal Toolchain for Xcode $CN1_XCODE_VERSION failed." >&2
        else
            "$log" "The Metal Toolchain export produced no bundle in $export_dir." >&2
        fi
    fi
    return 0
}

# cn1_xcodebuild_quiet LOG CMD...
#
# Runs an xcodebuild command with its stdout in LOG (stderr stays in the job log) and only what a reader
# needs in the job log: errors, the final BUILD/TEST verdict, a heartbeat every
# two minutes, and the last 60 lines on failure.
#
# Teeing xcodebuild into the job log made one Apple suites job emit 157 MB, almost
# all of it ScanDependencies/CompileC command lines. GitHub's log viewer stops
# rendering long before that, so the real failure was invisible and later steps
# looked like they ran after it. Streaming that much also loads the runner for
# nothing. The full log is still in LOG (every caller writes it under its
# artifacts directory, which the workflow uploads), and the warning census reads
# the file, not stdout.
#
# Returns the command's own exit status. Bash 3.2 compatible (the macOS /bin/bash).
cn1_xcodebuild_quiet() {
  local log="$1"
  shift
  : > "$log"
  # stdout only, exactly what the old `| tee "$log"` stored: the warning census
  # parses this file, and xcodebuild's own stderr notices must not reach it.
  "$@" > "$log" &
  local pid=$! start elapsed rc
  start=$(date +%s)
  while kill -0 "$pid" 2>/dev/null; do
    local i=0
    while [ $i -lt 120 ] && kill -0 "$pid" 2>/dev/null; do
      sleep 1
      i=$((i + 1))
    done
    if kill -0 "$pid" 2>/dev/null; then
      elapsed=$(( $(date +%s) - start ))
      echo "[xcodebuild] still running after ${elapsed}s ($(wc -l < "$log" | tr -d ' ') log lines) -> $log"
    fi
  done
  rc=0
  wait "$pid" || rc=$?
  elapsed=$(( $(date +%s) - start ))
  grep -E '(^|[[:space:]])(fatal )?error: |^\*\* .* (SUCCEEDED|FAILED|INTERRUPTED) \*\*|^Testing failed|^Test Case .* failed|^Failing tests:|^The following build commands failed:' "$log" \
    | awk '!seen[$0]++' | head -200 || true
  if [ "$rc" -ne 0 ]; then
    echo "[xcodebuild] FAILED with exit $rc after ${elapsed}s; last 60 lines of $log:"
    tail -60 "$log"
  else
    echo "[xcodebuild] finished in ${elapsed}s; full log: $log"
  fi
  return "$rc"
}
