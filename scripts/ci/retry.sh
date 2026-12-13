#!/usr/bin/env bash
set -uo pipefail

# Run a command, retrying on failure, for CI steps whose only realistic failure
# mode is a transient artifact-repository hiccup. Maven Central intermittently
# serves 403 or 429 ("Too Many Requests") from the runner CDN edge, and Maven
# treats either as a permanent resolution failure -- the build dies at
# dependency/plugin download, before anything is compiled. A real build or test
# failure fails identically on every attempt, so retrying costs only time.
#
# Usage: bash scripts/ci/retry.sh mvn -B -f vm/JavaAPI/pom.xml package
#
# RETRY_ATTEMPTS (default 4), RETRY_DELAY_SECONDS (default 30) and
# RETRY_MAX_DELAY_SECONDS (default 300) override the bounds; the command is
# always attempted at least once and the last attempt's exit status is what this
# script returns.
#
# The delay GROWS after each failure (30s, 2m, 5m). A 403 from Central is
# a rate-limit response, not a blip: it keeps rejecting the runner's IP for as long
# as the throttle holds, so a flat delay just spends every attempt inside the same
# outage window. The errorprone job burned all three 30s-apart attempts that way.
# Backing off costs nothing when the command succeeds, and only lengthens the tail
# of a run that was going to fail anyway.
#
# RETRY_ONLY_MATCHING is an extended regex that narrows retrying to failures
# whose output matches it -- for steps that RUN TESTS, where a blanket retry
# would quietly convert a flaky test into a pass and hide exactly the kind of
# race this repo requires to be root-caused. With it set, a failure that does not
# match is returned on the first attempt, so only the transient-resolution case
# gets a second chance. Leave it unset for steps that merely download and build.
#
# The value `transient` selects the canonical set below instead of a hand-written
# regex. Every workflow that spelled this out meant the same thing, and they drifted
# into three different versions: a linux-build-run (ParparVM tests) run failed for good on
# "or one of its dependencies could not be resolved" -- a plain Central hiccup that
# two other workflows already knew to retry and that one had never been taught. One
# definition, so the next failure mode is added once.
# UnknownHostException and the curl/glibc spellings of the same thing: a DNS
# failure on the runner is as transient as a Central 5xx. A windows cross-build
# died on "UnknownHostException: raw.githubusercontent.com" from an Ant <get>,
# whose own retries all land inside the same second.
TRANSIENT_RESOLUTION_FAILURE='status: (403|429|50[0-9])|Could not transfer artifact|Could not resolve dependencies|Failed to read artifact descriptor|Unresolveable build extension|Non-resolvable import POM|or one of its dependencies could not be resolved|authorization failed for https://repo\.maven\.apache\.org|Connection reset|Premature end of Content-Length|UnknownHostException|Could not resolve host|Temporary failure in name resolution'

# Four, not three. With the growing wait below that is 30s, 2m and 5m of
# coverage -- the same 30/120/300 the Windows cross-compile workflow settled on.
# Three attempts spanned four minutes and still lost to a 429 window.
attempts="${RETRY_ATTEMPTS:-4}"
delay="${RETRY_DELAY_SECONDS:-30}"
# The wait GROWS. A flat retry spends all its attempts inside the same window
# Central is still refusing in -- observed as three 403s in sixty seconds, which
# failed the branch for a reason that had nothing to do with it. Quadrupling
# from the first delay gives 30s, 2m, 5m, which is the same shape the Windows
# cross-compile workflow settled on for the same reason.
max_delay="${RETRY_MAX_DELAY_SECONDS:-300}"
only_matching="${RETRY_ONLY_MATCHING:-}"
if [ "$only_matching" = "transient" ]; then
  only_matching="$TRANSIENT_RESOLUTION_FAILURE"
fi

# Maven records a download that failed as a `*.lastUpdated` marker beside the
# artifact, and then answers later resolutions from that marker instead of the
# network: "was not found ... during a previous attempt. This failure was
# cached in the local repository". A retry that leaves the marker in place is
# therefore guaranteed to fail the same way -- which is how a single Central
# hiccup took four attempts and the job with it, and, because `cache: maven`
# stores the local repository between runs, went on failing runs that Central
# would have answered fine.
#
# Clearing them before each retry is safe: the marker records only a FAILURE,
# never a downloaded artifact, so the worst case is that Maven asks Central a
# question it already knows the answer to.
purge_maven_negative_cache() {
  # EVERY place the local repository can be, not just $HOME/.m2. In a GitHub
  # container job $HOME is /github/home, but Maven takes its repository from
  # Java's user.home, which JDK 8 reads from the passwd entry: /root. Measured
  # with eclipse-temurin:8 as root and HOME=/github/home -- user.home = /root.
  # Looking only under $HOME found nothing, said nothing, and a purchase-e2e run
  # replayed one cached miss through all five attempts.
  repos=""
  for arg in "$@" ${MAVEN_OPTS:-}; do
    case "$arg" in
      -Dmaven.repo.local=*) repos="$repos ${arg#-Dmaven.repo.local=}" ;;
    esac
  done
  [ -n "${MAVEN_REPO_LOCAL:-}" ] && repos="$repos ${MAVEN_REPO_LOCAL}"
  repos="$repos ${HOME:-}/.m2/repository"
  java_cmd="java"
  [ -n "${JAVA_HOME:-}" ] && [ -x "${JAVA_HOME}/bin/java" ] && java_cmd="${JAVA_HOME}/bin/java"
  user_home="$("$java_cmd" -XshowSettings:properties -version 2>&1 \
    | sed -n 's/^ *user\.home = //p' | head -n 1)"
  [ -n "$user_home" ] && repos="$repos ${user_home}/.m2/repository"
  total=0
  for repo in $repos; do
    [ -d "$repo" ] || continue
    n="$(find "$repo" -name '*.lastUpdated' -type f 2>/dev/null | wc -l | tr -d ' ')"
    if [ "${n:-0}" -gt 0 ]; then
      find "$repo" -name '*.lastUpdated' -type f -delete 2>/dev/null || :
      echo "retry.sh: cleared ${n} cached resolution failure(s) from ${repo}" >&2
      total=$((total + n))
    fi
  done
  # Said out loud either way: a purge that silently looked in the wrong place is
  # how the case above went unnoticed.
  if [ "$total" -eq 0 ]; then
    echo "retry.sh: no cached resolution failures found under:${repos}" >&2
  fi
}

# A retry of a Maven command reads Maven Central through Google's mirror of it.
# Central's 429 window from the runner edge was observed to outlast all four
# attempts -- 30s, 2m and 5m of backoff and still "status: 429" on the root
# POM's junit-bom import, failing every leg of PR CI on master -- so asking the
# same host again is not enough. The mirror serves Central's exact content and
# does not rate limit the runners. It goes in as GLOBAL settings (-gs): user
# settings still apply on top, so a job's own servers and mirrors are kept, and
# the first attempt always talks to Central as before.
mirror_settings=""
run_attempt() {
  if [ "$attempt" -gt 1 ]; then
    case "$(basename "$1")" in
      mvn|mvnw|mvn.cmd|mvnw.cmd)
        if [ -z "$mirror_settings" ]; then
          mirror_settings="$(mktemp)"
          cat > "$mirror_settings" <<'XML'
<settings>
  <mirrors>
    <mirror>
      <id>google-maven-central</id>
      <mirrorOf>central</mirrorOf>
      <url>https://maven-central.storage-download.googleapis.com/maven2/</url>
    </mirror>
  </mirrors>
</settings>
XML
        fi
        echo "retry.sh: attempt ${attempt} reads Maven Central through Google's mirror" >&2
        cmd="$1"
        shift
        "$cmd" -gs "$mirror_settings" "$@"
        return $?
        ;;
    esac
  fi
  "$@"
}

if [ "$#" -eq 0 ]; then
  echo "retry.sh: no command given" >&2
  exit 2
fi

# A malformed override must not silently degrade into "never ran the command,
# reported success" -- these are set in workflow YAML, so a typo should be loud.
# RETRY_ATTEMPTS must be >= 1: the command always runs at least once.
case "$attempts" in
  ''|*[!0-9]*|0) echo "retry.sh: RETRY_ATTEMPTS must be a positive integer, got '${attempts}'" >&2; exit 2 ;;
esac
case "$delay" in
  ''|*[!0-9]*) echo "retry.sh: RETRY_DELAY_SECONDS must be a non-negative integer, got '${delay}'" >&2; exit 2 ;;
esac
case "$max_delay" in
  ''|*[!0-9]*) echo "retry.sh: RETRY_MAX_DELAY_SECONDS must be a non-negative integer, got '${max_delay}'" >&2; exit 2 ;;
esac
if [ "$max_delay" -lt "$delay" ]; then
  max_delay="$delay"
fi
wait_seconds="$delay"

# Counted with arithmetic rather than `seq`: BSD and GNU seq disagree on
# degenerate ranges, and this loop body must run exactly `attempts` times.
status=0
attempt=1
log=""
trap 'rm -f ${log:+"$log"} ${mirror_settings:+"$mirror_settings"}' EXIT
if [ -n "$only_matching" ]; then
  log="$(mktemp)"
fi
while [ "$attempt" -le "$attempts" ]; do
  if [ -n "$only_matching" ]; then
    # Streamed as well as captured, so the step's log reads exactly as it would
    # without the wrapper.
    run_attempt "$@" 2>&1 | tee "$log"
    status=$?
  else
    run_attempt "$@" && exit 0
    status=$?
  fi
  if [ "$status" -eq 0 ]; then
    exit 0
  fi
  # A test that ran and failed is never transient, whatever its message says. The
  # transient set is matched against the whole output, and a test's own assertion
  # ("expected <UnknownHostException> but was <none>") matched it: the 7.0.289
  # release ran the ParparVM suite three times over four real failures until the
  # job's time limit cancelled it. Surefire and Failsafe print these lines only
  # once tests have actually run, so a resolution failure never carries them.
  if [ -n "$only_matching" ] && grep -Eq '<<< (FAILURE|ERROR)!|There are test failures' "$log"; then
    echo "retry.sh: attempt ${attempt}/${attempts} failed with status ${status} after" \
      "tests ran and failed -- a real failure, not retrying" >&2
    exit "$status"
  fi
  if [ -n "$only_matching" ] && ! grep -Eq "$only_matching" "$log"; then
    echo "retry.sh: attempt ${attempt}/${attempts} failed with status ${status} and the" \
      "output does not match RETRY_ONLY_MATCHING, so this is a real failure, not a" \
      "transient one -- not retrying" >&2
    exit "$status"
  fi
  if [ "$attempt" -lt "$attempts" ]; then
    echo "retry.sh: attempt ${attempt}/${attempts} failed with status ${status};" \
      "retrying in ${wait_seconds}s (possible transient Maven Central 403/429/5xx)" >&2
    purge_maven_negative_cache "$@"
    sleep "$wait_seconds"
    wait_seconds=$((wait_seconds * 4))
    if [ "$wait_seconds" -gt "$max_delay" ]; then
      wait_seconds="$max_delay"
    fi
  fi
  attempt=$((attempt + 1))
done

echo "retry.sh: command failed after ${attempts} attempts" >&2
exit "$status"
