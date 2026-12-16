// Snippets of the Plaza chapters of the developer guide. Edit them here, not inline.

// tag::plaza-sh-server[]
CN1_PROFILE=dev backend/server.sh run
// end::plaza-sh-server[]

// tag::plaza-sh-simulator[]
mvn verify -Psimulator -DskipTests -Dcodename1.platform=javase
// end::plaza-sh-simulator[]

// tag::plaza-sh-cdn[]
plaza.cdn.cloudflare.zone=<zone id>
plaza.cdn.cloudflare.token=<API token with cache purge permission>
plaza.media.dir=/var/lib/plaza/media
// end::plaza-sh-cdn[]

// tag::plaza-sh-tests[]
mvn -pl shared,backend -Dcodename1.platform=backend test
mvn -pl shared,backend -Dcodename1.platform=backend test -Dcn1.backend.compiledTests=true
./run-e2e.sh
// end::plaza-sh-tests[]
