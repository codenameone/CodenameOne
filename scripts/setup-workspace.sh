#!/usr/bin/env bash
###
# Prepare Codename One workspace by installing Maven, provisioning JDK 8 and 17,
# building core modules, and installing Maven archetypes.
# IMPORTANT: Run this script from the project root!
###
set -euo pipefail
[ "${DEBUG:-0}" = "1" ] && set -x

log() {
  echo "[setup-workspace] $1"
}

# Normalize TMPDIR and compose paths without duplicate slashes
TMPDIR="${TMPDIR:-/tmp}"
TMPDIR="${TMPDIR%/}"

# Place downloaded tools outside the repository so it isn't filled with binaries
# Strip any trailing slash again at the join to be extra safe.
DOWNLOAD_DIR="${TMPDIR%/}/codenameone-tools"
ENV_DIR="$DOWNLOAD_DIR/tools"
mkdir -p "$DOWNLOAD_DIR"
mkdir -p "$ENV_DIR"
CN1_BINARIES_PARENT="$(cd .. && pwd -P)"
CN1_BINARIES="${CN1_BINARIES_PARENT%/}/cn1-binaries"
mkdir -p "$CN1_BINARIES_PARENT"

ENV_FILE="$ENV_DIR/env.sh"

log "The DOWNLOAD_DIR is ${DOWNLOAD_DIR}"

mkdir -p ~/.codenameone
cp maven/CodeNameOneBuildClient.jar ~/.codenameone

# Reuse previously saved environment if present (so we can skip downloads)
if [ -f "$ENV_FILE" ]; then
  log "Found existing workspace environment at $ENV_FILE"
  ls -l "$ENV_FILE" | while IFS= read -r line; do log "$line"; done
  log "Existing workspace environment file contents"
  sed 's/^/[setup-workspace] ENV: /' "$ENV_FILE"
  # shellcheck disable=SC1090
  source "$ENV_FILE"
fi

JAVA_HOME="${JAVA_HOME:-}"
JAVA17_HOME="${JAVA17_HOME:-}"
MAVEN_HOME="${MAVEN_HOME:-}"

log "Detecting host platform"
os_name=$(uname -s)
arch_name=$(uname -m)
case "$os_name" in
  Linux) os="linux" ;;
  Darwin) os="mac" ;;
  *) echo "Unsupported OS: $os_name" >&2; exit 1 ;;
esac
case "$arch_name" in
  x86_64|amd64) arch="x64" ;;
  arm64|aarch64) arch="aarch64" ;;
  *) echo "Unsupported architecture: $arch_name" >&2; exit 1 ;;
esac

# Determine platform-specific JDK download URLs
arch_jdk8="$arch"
if [ "$os" = "mac" ] && [ "$arch" = "aarch64" ]; then
  arch_jdk8="x64"
fi

# Azul Zulu builds, pinned. Adoptium, whose Temurin builds these were, no
# longer serves downloads. Azul names macOS "macosx" in its file names.
zulu_os="$os"
if [ "$os" = "mac" ]; then
  zulu_os="macosx"
fi
JDK8_URL="https://cdn.azul.com/zulu/bin/zulu8.98.0.201-ca-jdk8.0.514-${zulu_os}_${arch_jdk8}.tar.gz"
JDK17_URL="https://cdn.azul.com/zulu/bin/zulu17.70.201-ca-jdk17.0.21.1-${zulu_os}_${arch}.tar.gz"
MAVEN_URL="https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.6/apache-maven-3.9.6-bin.tar.gz"
# Tried in order before MAVEN_URL. Maven Central rate limits CI with 429s, and every job
# that provisions a workspace downloads this archive, so Central is the last resort: first
# our own R2 repository (same path as Central; absent until someone uploads it, which just
# falls through), then Apache's release archive, which is not behind Central's limits.
# Whatever source answers, the archive must match MAVEN_SHA512, Apache's published digest.
MAVEN_MIRROR_URLS="https://repo.codenameone.com/maven2/org/apache/maven/apache-maven/3.9.6/apache-maven-3.9.6-bin.tar.gz https://archive.apache.org/dist/maven/maven-3/3.9.6/binaries/apache-maven-3.9.6-bin.tar.gz"
MAVEN_SHA512="706f01b20dec0305a822ab614d51f32b07ee11d0218175e55450242e49d2156386483b506b3a4e8a03ac8611bae96395fd5eec15f50d3013d5deed6d1ee18224"

# Downloads a toolchain archive, waiting out a rate limit rather than sprinting into it.
#
# curl's own --retry has a flat delay, and this script already knows why that is not enough:
# the note on mvn_retry below says a flat retry lands inside the same window a 429 is still
# rate limiting in. The downloads were doing exactly that -- six attempts fifteen seconds
# apart, ninety seconds in total, against repo.maven.apache.org handing out 429s to a whole
# CI matrix provisioning at once. The inner --retry still handles a dropped connection
# quickly; the outer loop is what survives a throttle.
download_archive() {
  local url="$1" out="$2" delay
  for delay in 0 30 120 300; do
    if [ "$delay" -gt 0 ]; then
      log "download failed; retrying in ${delay}s in case the mirror is rate limiting"
      sleep "$delay"
    fi
    # curl waits for the larger of --retry-delay and any Retry-After the server sends.
    if curl -fL --retry 3 --retry-delay 5 --retry-max-time 120 --retry-all-errors \
        "$url" -o "$out"; then
      return 0
    fi
  done
  log "could not download $url" >&2
  return 1
}

# True when FILE's SHA-512 is EXPECTED. shasum on macOS, sha512sum on Linux.
sha512_matches() {
  local file="$1" expected="$2" actual
  if command -v sha512sum >/dev/null 2>&1; then
    actual=$(sha512sum "$file" | cut -d' ' -f1)
  else
    actual=$(shasum -a 512 "$file" | cut -d' ' -f1)
  fi
  [ "$actual" = "$expected" ]
}

install_jdk() {
  local url="$1" dest_var="$2"
  local archive="$DOWNLOAD_DIR/$(basename "$url")"

  if [ -f "$archive" ]; then
    log "Using cached JDK archive $(basename "$archive")"
  else
    log "Downloading JDK from $url"
    # Every Android job provisions its own JDKs from the same download at the
    # same moment, so the whole matrix can trip 429 together.
    download_archive "$url" "$archive"
  fi

  local top
  top=$(tar -tzf "$archive" 2>/dev/null | head -1 | cut -d/ -f1 || true)
  if [ -z "$top" ]; then
    log "Unable to determine extracted directory from $(basename "$archive")" >&2
    exit 1
  fi

  local extracted="$DOWNLOAD_DIR/$top"
  # Same purge as Maven below: test for a java binary, not the directory.
  if [ -n "$(find "$extracted" -path '*/bin/java' -type f 2>/dev/null | head -1)" ]; then
    log "JDK already extracted at $extracted"
  else
    log "Extracting JDK to $DOWNLOAD_DIR"
    rm -rf "$extracted"
    tar -xzf "$archive" -C "$DOWNLOAD_DIR"
  fi

  local home="$extracted"
  if [ -d "$home/Contents/Home" ]; then
    home="$home/Contents/Home"
  fi

  printf -v "$dest_var" '%s' "$home"
}

CN1_VERSION=$(awk -F'[<>]' '/<version>/{print $3; exit}' maven/pom.xml)
log "Detected Codename One snapshot version ${CN1_VERSION}"

log "Ensuring JDK 8 is available"
if [ -z "${JAVA_HOME:-}" ] || [ ! -x "$JAVA_HOME/bin/java" ] || ! "$JAVA_HOME/bin/java" -version 2>&1 | grep -q '8\.0'; then
  log "Provisioning JDK 8..."
  install_jdk "$JDK8_URL" JAVA_HOME
else
  log "Using existing JDK 8 at $JAVA_HOME"
fi

log "Ensuring JDK 17 is available"
if [ -z "${JAVA17_HOME:-}" ] || [ ! -x "$JAVA17_HOME/bin/java" ] || ! "$JAVA17_HOME/bin/java" -version 2>&1 | grep -q '17\.0'; then
  log "Provisioning JDK 17..."
  install_jdk "$JDK17_URL" JAVA17_HOME
else
  log "Using existing JDK 17 at $JAVA17_HOME"
fi

log "Ensuring Maven is available"
if [ -z "${MAVEN_HOME:-}" ] || ! [ -x "$MAVEN_HOME/bin/mvn" ]; then
  mvn_archive="$DOWNLOAD_DIR/$(basename "$MAVEN_URL")"
  # A cached archive is held to the same digest as a fresh one; a bad copy is re-downloaded.
  if [ -f "$mvn_archive" ] && sha512_matches "$mvn_archive" "$MAVEN_SHA512"; then
    log "Using cached Maven archive $(basename "$mvn_archive")"
  else
    rm -f "$mvn_archive"
    mvn_got=""
    for mvn_url in $MAVEN_MIRROR_URLS; do
      log "Downloading Maven from $mvn_url"
      # One quick try per mirror; the patient rate-limit backoff is kept for Central.
      if curl -fsSL --retry 2 --retry-delay 5 "$mvn_url" -o "$mvn_archive" \
          && sha512_matches "$mvn_archive" "$MAVEN_SHA512"; then
        mvn_got=1
        break
      fi
      rm -f "$mvn_archive"
    done
    if [ -z "$mvn_got" ]; then
      log "Downloading Maven from $MAVEN_URL"
      download_archive "$MAVEN_URL" "$mvn_archive"
      if ! sha512_matches "$mvn_archive" "$MAVEN_SHA512"; then
        log "Maven archive from $MAVEN_URL does not match its published SHA-512" >&2
        rm -f "$mvn_archive"
        exit 1
      fi
    fi
  fi
  mvn_top=$(tar -tzf "$mvn_archive" 2>/dev/null | head -1 | cut -d/ -f1 || true)
  if [ -z "$mvn_top" ]; then
    log "Unable to determine extracted directory from $(basename "$mvn_archive")" >&2
    exit 1
  fi
  # Test the binary, not the directory: macOS purges old files under its temp
  # directory and leaves the folders, so an extracted tree can lose bin/mvn.
  if [ -n "$mvn_top" ] && [ -x "$DOWNLOAD_DIR/$mvn_top/bin/mvn" ]; then
    log "Maven already extracted at $DOWNLOAD_DIR/$mvn_top"
  else
    log "Extracting Maven to $DOWNLOAD_DIR"
    rm -rf "${DOWNLOAD_DIR:?}/$mvn_top"
    tar -xzf "$mvn_archive" -C "$DOWNLOAD_DIR"
  fi
  MAVEN_HOME="$DOWNLOAD_DIR/$mvn_top"
else
  log "Using existing Maven at $MAVEN_HOME"
fi

ARCHETYPE_PLUGIN_COORD="org.apache.maven.plugins:maven-archetype-plugin:3.2.1"
log "Preloading Maven archetype plugin ($ARCHETYPE_PLUGIN_COORD) for offline project generation"
if "$MAVEN_HOME/bin/mvn" -B -N "$ARCHETYPE_PLUGIN_COORD:help" -Ddetail -Dgoal=generate >/dev/null 2>&1; then
  log "Maven archetype plugin cached locally"
else
  log "Failed to preload $ARCHETYPE_PLUGIN_COORD; archetype generation may download dependencies" >&2
fi

log "Writing environment to $ENV_FILE"
cat > "$ENV_FILE" <<ENV
export JAVA_HOME="$JAVA_HOME"
export JAVA17_HOME="$JAVA17_HOME"
export MAVEN_HOME="$MAVEN_HOME"
export PATH="\$JAVA_HOME/bin:\$MAVEN_HOME/bin:\$PATH"
ENV

log "Workspace environment file metadata"
if [ -f "$ENV_FILE" ]; then
  ls -l "$ENV_FILE" | while IFS= read -r line; do log "$line"; done
  log "Workspace environment file contents"
  sed 's/^/[setup-workspace] ENV: /' "$ENV_FILE"
else
  log "Environment file was not created at $ENV_FILE" >&2
fi

# shellcheck disable=SC1090
source "$ENV_FILE"

log "JDK 8 version:"; "$JAVA_HOME/bin/java" -version
log "JDK 17 version:"; "$JAVA17_HOME/bin/java" -version
log "Maven version:"; "$MAVEN_HOME/bin/mvn" -version

PATH="$JAVA_HOME/bin:$MAVEN_HOME/bin:$PATH"

# CN1_SETUP_TOOLS_ONLY=1 stops here, with the JDKs, Maven and tools/env.sh in
# place and nothing cloned or built. The Apple CI jobs take the built port from
# a bundle made on a Linux runner, whose JDKs are Linux binaries, so they
# provision their own toolchain this way (.github/actions/restore-ios-port-bundle).
if [ "${CN1_SETUP_TOOLS_ONLY:-}" = "1" ]; then
  log "CN1_SETUP_TOOLS_ONLY=1: toolchain ready; not cloning cn1-binaries or building"
  exit 0
fi

log "Preparing cn1-binaries checkout"
if [ -d "$CN1_BINARIES/.git" ]; then
  log "Found existing cn1-binaries repository at $CN1_BINARIES"
  if git -C "$CN1_BINARIES" remote get-url origin >/dev/null 2>&1; then
    if git -C "$CN1_BINARIES" fetch --depth=1 origin; then
      remote_head=$(git -C "$CN1_BINARIES" symbolic-ref --quiet --short refs/remotes/origin/HEAD 2>/dev/null || true)
      if [ -z "$remote_head" ]; then
        current_branch=$(git -C "$CN1_BINARIES" rev-parse --abbrev-ref HEAD 2>/dev/null || true)
        if [ -n "$current_branch" ] && [ "$current_branch" != "HEAD" ]; then
          remote_head="origin/$current_branch"
        else
          remote_head="origin/master"
        fi
      fi
      if ! git -C "$CN1_BINARIES" rev-parse --verify "$remote_head" >/dev/null 2>&1; then
        if git -C "$CN1_BINARIES" rev-parse --verify origin/main >/dev/null 2>&1; then
          remote_head="origin/main"
        elif git -C "$CN1_BINARIES" rev-parse --verify origin/master >/dev/null 2>&1; then
          remote_head="origin/master"
        else
          log "Unable to determine remote head for cached cn1-binaries; removing checkout"
          rm -rf "$CN1_BINARIES"
        fi
      fi
      if [ -d "$CN1_BINARIES/.git" ]; then
        log "Updating cn1-binaries to $remote_head"
        git -C "$CN1_BINARIES" reset --hard "$remote_head"
      fi
    else
      log "Failed to fetch updates for cached cn1-binaries; removing checkout"
      rm -rf "$CN1_BINARIES"
    fi
  else
    log "Cached cn1-binaries checkout missing origin remote; removing"
    rm -rf "$CN1_BINARIES"
  fi
fi

# Retried like download_archive above. This clone was the one network step here that
# tried once: a runner that could not reach github.com for eight seconds -- "Failed to
# connect to github.com port 443" -- failed the whole job before anything was built.
# A failed clone can leave a partial directory behind, and git refuses to clone into
# a non-empty one, so each attempt starts from nothing.
clone_cn1_binaries() {
  local delay
  for delay in 0 15 60 180; do
    if [ "$delay" -gt 0 ]; then
      log "cn1-binaries clone failed; retrying in ${delay}s"
      sleep "$delay"
    fi
    rm -rf "$CN1_BINARIES"
    if git clone --depth=1 --filter=blob:none https://github.com/codenameone/cn1-binaries "$CN1_BINARIES"; then
      return 0
    fi
  done
  log "could not clone cn1-binaries" >&2
  return 1
}

if [ ! -d "$CN1_BINARIES/.git" ]; then
  log "Cloning cn1-binaries"
  clone_cn1_binaries
fi

# The reactor below runs with -T 1C, so several modules install into the local
# repository at once and contend for its lock. Maven's default wait is 30 seconds,
# and on a cold cache under a loaded runner that is not always enough -- the build
# then dies with "Could not acquire lock(s)" having compiled nothing wrong. Waiting
# longer costs nothing when there is no contention.
MVN_LOCK_ARGS="-Daether.syncContext.named.time=300 -Daether.syncContext.named.timeUnit=SECONDS"

# Maven Central resets the connection or throttles a runner often enough to matter,
# and Maven treats that as a PERMANENT resolution failure -- observed killing this
# script while fetching a build plugin, before any project code compiled. The delay
# grows because a flat retry lands inside the same window a 429 is still rate
# limiting in. A real build failure fails identically every attempt, so this costs
# one extra run of a broken build and rescues a green one.
#
# The retry has to FORCE re-resolution, and until it did it could not rescue anything.
# Maven records a failed download in the local repository and then refuses to try again
# until the update interval elapses -- it says so itself: "was not found ... during a
# previous attempt. This failure was cached in the local repository and resolution is not
# reattempted until the update interval of central has elapsed or updates are forced".
# So every retry re-read the cached miss and failed identically, for exactly the transient
# outage the retry was written to absorb. Observed on a javascript-screenshots run that
# spent seven minutes failing three times on one plugin. -U from the second attempt is
# what "or updates are forced" means; it is not on the first, where there is nothing
# cached to invalidate and it would only cost update checks on every snapshot.
mvn_retry() {
  local delay
  local attempt=0
  for delay in 30 120 300 0; do
    attempt=$((attempt + 1))
    if [ "$attempt" -eq 1 ]; then
      if "$MAVEN_HOME/bin/mvn" "$@"; then
        return 0
      fi
    else
      # A retry also drops -T. "Could not acquire lock(s)" under -T 1C is the
      # reactor's own threads contending for the in-JVM named locks, not another
      # process: car-android failed all four parallel attempts that way, 300s lock
      # wait included, on a run whose code had nothing to do with it. Serially there
      # is nobody to contend with; it is slower, and only paid after a failure.
      local args=() skip=0 a
      for a in "$@"; do
        if [ "$skip" = 1 ]; then skip=0; continue; fi
        if [ "$a" = "-T" ]; then skip=1; continue; fi
        args+=("$a")
      done
      if "$MAVEN_HOME/bin/mvn" -U "${args[@]}"; then
        return 0
      fi
    fi
    if [ "$delay" = "0" ]; then
      log "maven failed after all retries"
      return 1
    fi
    log "maven failed; retrying in ${delay}s with -U in case Maven Central was flaky"
    sleep "$delay"
  done
}

# No static analysis here. This build exists to install the snapshots; SpotBugs,
# PMD and Checkstyle are judged by pr.yml's Java 8 leg, from its own build, and
# no workflow that runs this script reads a report. Bound to verify, they ran
# anyway in every one of them, and on a macOS runner (JDK 8 is x64 there, under
# Rosetta) SpotBugs at Max effort over codenameone-backend passed its ten minute
# limit ("Timeout: killed the sub-process"): the retry then ran the whole reactor
# again and the step hit its hour. The flags come before "$@", so a caller that
# wants the analysis passes -Dspotbugs.skip=false.
log "Building Codename One core modules and Maven plugin"
mvn_retry -f maven/pom.xml $MVN_LOCK_ARGS -T 1C -Dmaven.javadoc.skip=true -Dmaven.source.skip=true -Dspotbugs.skip=true -Dpmd.skip=true -Dcheckstyle.skip=true -DskipTests -Djava.awt.headless=true -Dcn1.binaries="$CN1_BINARIES" -Dcodename1.platform=javase -P local-dev-javase,compile-android,!download-cn1-binaries install "$@"

# codenameone-maven-plugin is already an unconditional module of this reactor.
# A second -pl codenameone-maven-plugin -am install rebuilt and re-analysed its
# dependencies, exhausting the macOS setup deadline after the first build passed.

BUILD_CLIENT="$HOME/.codenameone/CodeNameOneBuildClient.jar"
log "Ensuring CodeNameOneBuildClient.jar is installed"
if [ ! -f "$BUILD_CLIENT" ]; then
  if ! "$MAVEN_HOME/bin/mvn" -f maven/pom.xml -Dcn1.binaries="$CN1_BINARIES" -P !download-cn1-binaries cn1:install-codenameone "$@"; then
    log "Falling back to copying CodeNameOneBuildClient.jar"
    mkdir -p "$(dirname "$BUILD_CLIENT")"
    cp maven/CodeNameOneBuildClient.jar "$BUILD_CLIENT" || true
  fi
fi

# The cn1{app,lib}-archetype modules are inlined into the maven/ reactor
# (see maven/cn1app-archetype/ and maven/cn1lib-archetype/), so they're
# already installed into the local repo by the main `mvn install` above.
# Refresh the local archetype catalog so `mvn archetype:generate` can
# resolve them without a network round-trip.
log "Refreshing local archetype catalog"
# Best effort, so it is capped: on a CI runner it once sat 24 silent minutes
# resolving the plugin and pushed an Android job past its timeout. Not -q, so a
# slow resolution shows in the log.
catalog_timeout=""
if command -v timeout >/dev/null 2>&1; then
  catalog_timeout="timeout 300"
fi
( cd maven && $catalog_timeout "$MAVEN_HOME/bin/mvn" -B -ntp archetype:update-local-catalog ) || \
  log "archetype:update-local-catalog failed or timed out; archetype:generate may need -DarchetypeCatalog=local manually."
