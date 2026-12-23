#!/bin/bash
# Static metrics per grid arm: application lines of code, runtime dependency count, deployable artifact size.
#   WORK=<scratch dir with apps/ and src-<arm>/ from the build scripts> grid_meta.sh > grid-meta.json
# LOC = non-blank source lines of the files below, minus the /hello endpoint lines (reference only) and, for Actix, the
# count-alloc feature. Build files, properties and tests are not counted. Artifact = the deployable only (jar, binary or app
# directory with its dependencies); the language runtime (JDK, node, python) is listed separately by RUNTIME_MB.
set -e
H=$(cd "$(dirname "$0")" && pwd); G=$H/grid; WORK=${WORK:?}; CD=$H/../supply-chain/count-deps.sh
loc() { cat "$@" | grep -v '^[[:space:]]*$' | grep -vi 'hello' | wc -l | tr -d ' '; }
actixloc() { awk '/count-alloc/{skip=1} skip&&/^$/{skip=0; next} !skip' $H/actix-orders/src/main.rs | grep -v '^[[:space:]]*$' | grep -vi hello | wc -l | tr -d ' '; }
size() { if [ -d "$1" ]; then du -sk "$1" | cut -f1; else du -k "$1" | cut -f1; fi; }
deps_mvn() { podman run --rm -v $WORK:/S -v $H/..:/C:ro localhost/cn1-headless sh -c "export JAVA_HOME=/S/graal PATH=/S/graal/bin:\$PATH MAVEN_REPO_LOCAL=/S/m2; cp -r /C/supply-chain /tmp/sc; bash /tmp/sc/count-deps.sh dir maven /S/src-$1 $1" 2>&1 | tail -1 | awk '{print $NF}'; }
deps_go() { podman run --rm -v $WORK:/S localhost/cn1-headless sh -c "export PATH=\$PATH:/usr/local/go/bin GOFLAGS=-mod=mod GOCACHE=/S/go-cache GOPATH=/S/go-cache/path CGO_ENABLED=0; cd /S/src-$1; go list -deps -f '{{with .Module}}{{.Path}}{{end}}' ./... | sort -u | grep -v '^\$' | grep -vx bench | wc -l"; }
deps_npm() { podman run --rm -v $1:/w -w /w docker.io/library/node:20-bookworm-slim sh -c "npm ls --omit=dev --all --parseable 2>/dev/null | grep -c node_modules" ; }
echo "{"
row() { echo "\"$1\": {\"loc\": $2, \"deps\": $3, \"artifact_kb\": $4},"; }
row actix $(actixloc) $(( $(grep -c "^name = " $H/actix-orders/Cargo.lock) - 1 )) $(size $WORK/apps/actix/app)   
row go-std $(loc $G/go-std/main.go) $(deps_go go-std) $(size $WORK/apps/go-std/app)
row gin $(loc $G/gin/main.go) $(deps_go gin) $(size $WORK/apps/gin/app)
row express $(loc $G/express/app.js) $(deps_npm $WORK/apps/express) $(size $WORK/apps/express)
row nest $(loc $G/nest/src/*.ts) $(deps_npm $WORK/src-nest) $(size $WORK/apps/nest)
row fastapi $(loc $G/fastapi/app.py) $(( $(ls -d $WORK/apps/fastapi/site/*.dist-info | wc -l) - 1 )) $(size $WORK/apps/fastapi)
row dotnet $(loc $G/dotnet/Program.cs) 0 $(size $WORK/apps/dotnet/app)
row spring-jvm $(loc $G/spring/src/main/java/bench/*.java) $(deps_mvn spring-jvm) $(size $WORK/apps/spring-jvm/app.jar)
row spring-native $(loc $G/spring/src/main/java/bench/*.java) $(deps_mvn spring-native) $(size $WORK/apps/spring-native/app)
row quarkus-jvm $(loc $G/quarkus/src/main/java/bench/*.java) $(deps_mvn quarkus-jvm) $(size $WORK/apps/quarkus-jvm)
row quarkus-native $(loc $G/quarkus/src/main/java/bench/*.java) $(deps_mvn quarkus-native) $(size $WORK/apps/quarkus-native/app)
row micronaut-jvm $(loc $G/micronaut/src/main/java/bench/*.java) $(deps_mvn micronaut-jvm) $(size $WORK/apps/micronaut-jvm/app.jar)
row micronaut-native $(loc $G/micronaut/src/main/java/bench/*.java) $(deps_mvn micronaut-native) $(size $WORK/apps/micronaut-native/app)
row helidon-jvm $(loc $G/helidon/src/main/java/bench/*.java) $(deps_mvn helidon-jvm) $(size $WORK/apps/helidon-jvm)
row helidon-native $(loc $G/helidon/src/main/java/bench/*.java) $(deps_mvn helidon-native) $(size $WORK/apps/helidon-native/app)
row javalin-jvm $(loc $G/javalin/src/main/java/bench/*.java) $(deps_mvn javalin-jvm) $(size $WORK/apps/javalin-jvm/app.jar)
row vertx-jvm $(loc $G/vertx/src/main/java/bench/*.java) $(deps_mvn vertx-jvm) $(size $WORK/apps/vertx-jvm/app.jar)
row dropwizard-jvm $(loc $G/dropwizard/src/main/java/bench/*.java) $(deps_mvn dropwizard-jvm) $(size $WORK/apps/dropwizard-jvm/app.jar)
row ktor-jvm $(loc $G/ktor/src/main/kotlin/bench/*.kt) $(deps_mvn ktor-jvm) $(size $WORK/apps/ktor-jvm/app.jar)
row jakarta-jvm $(loc $G/jakarta/src/main/java/bench/*.java) $(deps_mvn jakarta-jvm) $(size $WORK/apps/jakarta-jvm/app.jar)
RT=$(podman run --rm localhost/cn1-headless sh -c 'echo $(du -sm /opt/jdk | cut -f1) $(du -Lm $(readlink -f $(which node)) | cut -f1) $(du -sm /usr/lib/python3.11 | cut -f1)'); set -- $RT
echo "\"_runtime_mb\": {\"jdk21\": $1, \"node\": $2, \"python3_stdlib\": $3}"
echo "}"
