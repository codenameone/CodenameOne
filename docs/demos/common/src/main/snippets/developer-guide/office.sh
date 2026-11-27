// Snippets of the Codename One Office chapters of the developer guide. Edit them here, not inline.

// tag::office-sh-users-1[]
cd apps/office
CN1_PROFILE=dev backend/server.sh run
// end::office-sh-users-1[]

// tag::office-sh-users-2[]
cd apps/office
mvn verify -Psimulator -DskipTests -Dcodename1.platform=javase
// end::office-sh-users-2[]

// tag::office-sh-impl-1[]
cd apps/office
# The server's tests on the JVM, then compiled to a native binary
mvn -Dcodename1.platform=backend -pl shared,backend test -Dcn1.backend.compiledTests=true
# The suite's own tests, which run headless as part of the build
mvn -Djava.awt.headless=true verify
// end::office-sh-impl-1[]

// tag::office-sh-impl-2[]
cd apps/office
backend/server.sh build --jvm --web
docker build -t cn1-office backend
// end::office-sh-impl-2[]
