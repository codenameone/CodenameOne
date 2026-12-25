#!/usr/bin/env bash
#
# Runs the Office server's whole test suite, then the end-to-end test
# (RealBackendE2eeTest) against the native server binary -- what deploys --
# on a real PostgreSQL, MySQL or MariaDB server instead of SQLite. SQLite ignores column lengths and types, so a schema that
# is wrong for a server engine passes every test until it meets one.
#
#   apps/office/scripts/test-on-database.sh postgres|mysql|mariadb [mvn args...]
#
# With no CN1_TEST_DATABASE_URL it starts the server in a container (podman, or
# docker when podman is absent; CN1_CONTAINER overrides) and removes it on exit,
# whatever happens. With CN1_TEST_DATABASE_URL set (CI service containers) it
# uses that server and starts nothing, and then also needs CN1_TEST_DATABASE_RESET
# (empties it) and CN1_TEST_DATABASE_DUMP (prints it, for the end-to-end test's
# scan for plaintext). Each test class runs on an emptied
# database (scripts/ci/sample-server-tests-on-database.sh), because the
# classes assume a fresh one, as they get from SQLite's :memory:.
#
# Extra arguments go to every mvn call, e.g. -o -Dmaven.repo.local=$PWD/.m2-repo.
set -euo pipefail

engine="${1:?usage: $0 postgres|mysql|mariadb [mvn args...]}"
shift
here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../../.." && pwd)"
office="$root/apps/office"
log() { echo "[office-db] $*" >&2; }

started=""
runtime="${CN1_CONTAINER:-}"
if [ -z "$runtime" ]; then
  if command -v podman >/dev/null 2>&1; then runtime=podman; else runtime=docker; fi
fi
cleanup() {
  if [ -n "$started" ]; then
    "$runtime" rm -f "$started" >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT INT TERM

wait_for() {
  for _ in $(seq 1 60); do
    if "$@" >/dev/null 2>&1; then return 0; fi
    sleep 2
  done
  log "the $engine container did not come up"
  "$runtime" logs --tail 40 "$started" >&2 || true
  return 1
}

if [ -z "${CN1_TEST_DATABASE_URL:-}" ]; then
  name="office-test-$engine-$$"
  case "$engine" in
    postgres)
      port="${OFFICE_DB_PORT:-55462}"
      "$runtime" run -d --rm --name "$name" -e POSTGRES_PASSWORD=secret -e POSTGRES_USER=cn1 \
        -e POSTGRES_DB=cn1 -p "$port:5432" docker.io/library/postgres:16 >/dev/null
      started="$name"
      wait_for "$runtime" exec "$name" psql -U cn1 -d cn1 -c 'SELECT 1'
      export CN1_TEST_DATABASE_URL="postgres://cn1:secret@127.0.0.1:$port/cn1?sslmode=disable"
      export CN1_TEST_DATABASE_DUMP="$runtime exec $name pg_dump -U cn1 cn1"
      export CN1_TEST_DATABASE_RESET="$runtime exec $name psql -q -U cn1 -d cn1 -v ON_ERROR_STOP=1 -c 'DROP SCHEMA IF EXISTS public CASCADE' -c 'CREATE SCHEMA public'"
      ;;
    mysql|mariadb)
      port="${OFFICE_DB_PORT:-33326}"
      image=docker.io/library/mysql:8
      client=mysql
      if [ "$engine" = mariadb ]; then image=docker.io/library/mariadb:11; client=mariadb; fi
      "$runtime" run -d --rm --name "$name" -e MYSQL_ROOT_PASSWORD=secret -e MYSQL_DATABASE=cn1 \
        -e MYSQL_USER=cn1 -e MYSQL_PASSWORD=secret -p "$port:3306" "$image" >/dev/null
      started="$name"
      # the image's first start restarts the server once; ask over TCP as the tests will
      wait_for "$runtime" exec "$name" "$client" --protocol=TCP -h 127.0.0.1 -ucn1 -psecret -e 'SELECT 1' cn1
      export CN1_TEST_DATABASE_URL="mysql://cn1:secret@127.0.0.1:$port/cn1?sslmode=disable"
      dumper=mysqldump
      if [ "$engine" = mariadb ]; then dumper=mariadb-dump; fi
      export CN1_TEST_DATABASE_DUMP="$runtime exec $name $dumper -uroot -psecret cn1"
      export CN1_TEST_DATABASE_RESET="$runtime exec $name $client -uroot -psecret -e 'DROP DATABASE IF EXISTS cn1; CREATE DATABASE cn1; GRANT ALL ON cn1.* TO \"cn1\"@\"%\"'"
      ;;
    *)
      log "unknown engine $engine: postgres, mysql or mariadb"
      exit 2
      ;;
  esac
fi

# More than one connection: the races the tests stage on a second thread (a fold
# landing inside a save, FoldRaceStorageTest) need a transaction each, which a
# server allows and SQLite's BEGIN IMMEDIATE does not.
export CN1_DATASOURCE_POOL_SIZE="${CN1_DATASOURCE_POOL_SIZE:-4}"
log "server tests on $engine"
status=0
MVN="${MVN:-mvn}" "$root/scripts/ci/sample-server-tests-on-database.sh" "$office" "$@" || status=1

if [ -n "${CN1_TEST_DATABASE_RESET:-}" ]; then
  bash -c "$CN1_TEST_DATABASE_RESET" >/dev/null
fi
# The backend job runs every test compiled as well, but on SQLite, where the tests
# that need a database server skip. They run compiled here, against the server,
# strictly: the native binary is what meets the database in a deployment.
log "database-server tests on $engine, compiled"
(cd "$office" && CN1_DATASOURCE_URL="$CN1_TEST_DATABASE_URL" "${MVN:-mvn}" -B -q \
    -Dcodename1.platform=backend -Dcn1.datasource.url="$CN1_TEST_DATABASE_URL" -pl shared,backend test \
    -Dtest='FoldRaceStorageTest' -Dsurefire.failIfNoSpecifiedTests=false \
    -Dcn1.backend.compiledTests=true -Dcn1.backend.compiledTests.strict=true "$@") || status=1
ls "$office"/backend/target/surefire-reports/TEST-*.FoldRaceStorageTest-compiled.xml >/dev/null 2>&1 \
  || { log "the compiled database-server tests did not run"; status=1; }
if [ -n "${CN1_TEST_DATABASE_RESET:-}" ]; then
  bash -c "$CN1_TEST_DATABASE_RESET" >/dev/null
fi
log "building the native server"
# what ships: the server compiled to one binary (needs clang and the libraries the
# backend job installs). The end-to-end test forks it with the database settings in
# its environment, as a deployment sets them.
"${MVN:-mvn}" -B -q -f "$office/pom.xml" -Dcodename1.platform=backend -pl shared,backend \
    -Dmaven.test.skip=true package cn1:backend-package \
    -Dcn1.backend.output="$office/backend/target/office-server" "$@" || status=1
log "end-to-end test on $engine, native server"
(cd "$office" && OFFICE_E2E_DATABASE_URL="$CN1_TEST_DATABASE_URL" \
    OFFICE_E2E_DATABASE_DUMP="${CN1_TEST_DATABASE_DUMP:?set CN1_TEST_DATABASE_DUMP to a command printing the database}" "${MVN:-mvn}" -B -q -Doffice.e2e \
    -Dcodename1.platform=backend -pl shared,common,backend,e2e-tests -am verify \
    -DskipTests=false -Dtest='RealBackendE2eeTest' -Dsurefire.failIfNoSpecifiedTests=false \
    -Doffice.backend.native="$office/backend/target/office-server" \
    -Dspotbugs.skip=true -Dpmd.skip=true -Dcheckstyle.skip=true "$@") || status=1
# failIfNoSpecifiedTests is off for the modules built on the way, so a suite that
# did not run would pass: its report has to be there.
ls "$office"/e2e-tests/target/surefire-reports/TEST-*.RealBackendE2eeTest.xml >/dev/null 2>&1 \
  || { log "the end-to-end test did not run"; status=1; }

if [ "$status" -ne 0 ]; then
  log "FAILED on $engine"
fi
exit "$status"
