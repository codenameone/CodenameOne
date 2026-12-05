// Snippets of the Ledge chapter of the developer guide. Edit them here, not inline.

// tag::ledge-sh-server[]
CN1_PROFILE=dev backend/server.sh run
// end::ledge-sh-server[]

// tag::ledge-sh-simulator[]
mvn verify -Psimulator -DskipTests -Dcodename1.platform=javase
// end::ledge-sh-simulator[]

// tag::ledge-sh-ios[]
mvn package -DskipTests -Dcodename1.platform=ios -Dcodename1.buildTarget=ios-source -Dopen=false
// end::ledge-sh-ios[]

// tag::ledge-sh-level[]
python3 tools/sketch.py levels/src/2-4.sketch > levels/2-4.json
mvn -pl shared,backend -Dcodename1.platform=backend test -Dtest=LevelsTest -Dledge.record=2-4
python3 tools/pack-levels.py
// end::ledge-sh-level[]

// tag::ledge-sh-art[]
python3 tools/make-art.py
python3 tools/make-art.py actors
// end::ledge-sh-art[]

// tag::ledge-sh-ai[]
ledge.ai.provider=anthropic
ledge.ai.key=...
// end::ledge-sh-ai[]

// tag::ledge-sh-tests[]
mvn -pl shared,backend -Dcodename1.platform=backend test
./run-e2e.sh
// end::ledge-sh-tests[]
