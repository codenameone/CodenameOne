#!/usr/bin/env bash
#
# Builds and runs the Quantum Office server.
#
#   server.sh build [--jvm|--native] [--web]
#   server.sh run   [--jvm|--native] [--web] [--prebuilt] [--port N]
#   server.sh web
#
# --jvm (the default) runs the server on this JDK, which is how you work on it.
# --native compiles it to a native binary, which is how it ships.
#
# The profile comes from CN1_PROFILE. `test` and `dev` need nothing else: an
# in-memory database. The two demo accounts (alice@ and bob@office.example,
# password office-demo, alice an admin) exist only with OFFICE_DEMO_ACCOUNTS=true,
# which `test` sets for its own tests and `dev` does not; never set it on a
# server others can reach. Anything else is a
# deployment and reads its settings from the environment -- see
# application.properties.
#
# `web` builds the app for the browser and stages it in target/webapp, which
# takes about a minute; `--web` does that as part of a build or a run. A server
# that finds the app there serves it at /app/, so http://localhost:8080/app/ is
# Quantum Office with nothing installed. It stays staged until the next `mvn clean`:
# build it once, and again when the app changed.
#
# Every build and run also stages the website (../site, with the in-app guide's
# screenshots under shots/) in target/site, which the server serves at /.
#
# The server prints "listening on http port N" when it accepts connections.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
# The project's own Maven wrapper where it has one.
if [ -z "${MVN:-}" ]; then
  if [ -x "$APP/mvnw" ]; then MVN="$APP/mvnw"; else MVN="mvn"; fi
fi

log() { echo "[office-server] $*" >&2; }

build_jvm() {
  log "building the server for the JVM"
  "$MVN" -B -q -f "$APP/pom.xml" -Dcodename1.platform=backend -pl shared,backend \
      -Dmaven.test.skip=true package dependency:copy-dependencies \
      -DincludeScope=runtime -DoutputDirectory="$APP/backend/target/server-lib" >&2
}

build_native() {
  log "translating the server to a native binary"
  "$MVN" -B -q -f "$APP/pom.xml" -Dcodename1.platform=backend -pl shared,backend \
      -Dmaven.test.skip=true package cn1:backend-package \
      -Dcn1.backend.output="$APP/backend/target/office-server" >&2
}

build_web() {
  log "building the app for the browser"
  "$MVN" -B -q -f "$APP/pom.xml" -Dcodename1.platform=backend -pl backend \
      cn1:backend-webapp >&2
}

# The website is static files, copied rather than built. Its product shots are
# its own (site/shots/site-*.png, the app holding real documents); the in-app
# guide's shots are copied in beside them for the pictures they share. Copying over the previous stage leaves a file deleted from the
# site behind until the next `mvn clean`; it is never linked, so it is harmless.
stage_site() {
  mkdir -p "$APP/backend/target/site/shots"
  cp -R "$APP/site/." "$APP/backend/target/site/"
  cp "$APP/common/src/main/resources/usage/shots/"*.png "$APP/backend/target/site/shots/"
}

# The server looks for the app in `webapp` and the website in `site` beside its
# settings; here both are build output, so they are under target and the server is
# told. An address set by the caller is left alone.
serve_web() {
  stage_site
  if [ -z "${CN1_STATIC_ROOT:-}" ]; then
    export CN1_STATIC_ROOT="target/site"
  fi
  if [ -z "${CN1_WEBAPP_ROOT:-}" ] && [ -f "$APP/backend/target/webapp/index.html" ]; then
    export CN1_WEBAPP_ROOT="target/webapp"
    log "serving the web app in backend/target/webapp"
  fi
}

command="${1:-run}"
shift || true
mode="jvm"
port="${PORT:-8080}"
prebuilt=0
web=0
while [ $# -gt 0 ]; do
  case "$1" in
    --jvm) mode="jvm" ;;
    --native) mode="native" ;;
    --prebuilt) prebuilt=1 ;;
    --web) web=1 ;;
    --port) port="$2"; shift ;;
    *) log "unknown argument $1"; exit 2 ;;
  esac
  shift
done

case "$command" in
  build)
    if [ "$mode" = "native" ]; then build_native; else build_jvm; fi
    [ "$web" = 0 ] || build_web
    stage_site
    ;;
  web)
    build_web
    ;;
  run)
    # application.properties is read from the working directory.
    cd "$APP/backend"
    if [ "$mode" = "native" ]; then
      [ "$prebuilt" = 1 ] || build_native
      [ "$web" = 0 ] || [ "$prebuilt" = 1 ] || build_web
      serve_web
      PORT="$port" exec "$APP/backend/target/office-server"
    fi
    [ "$prebuilt" = 1 ] || build_jvm
    [ "$web" = 0 ] || [ "$prebuilt" = 1 ] || build_web
    serve_web
    main="$(tr -d '\r\n' < "$APP/backend/target/classes/META-INF/cn1-backend-main")"
    log "running $main on port $port"
    PORT="$port" exec java -cp "$APP/backend/target/classes:$APP/backend/target/server-lib/*" "$main"
    ;;
  *)
    log "unknown command $command (build, run, web)"
    exit 2
    ;;
esac
