// Snippets of the Tells chapter of the developer guide. Edit them here, not inline.

// tag::tells-sh-server[]
CN1_PROFILE=dev backend/server.sh run
// end::tells-sh-server[]

// tag::tells-sh-simulator[]
mvn verify -Psimulator -DskipTests -Dcodename1.platform=javase
// end::tells-sh-simulator[]

// tag::tells-sh-ios[]
mvn package -DskipTests -Dcodename1.platform=ios -Dcodename1.buildTarget=ios-source -Dopen=false
// end::tells-sh-ios[]

// tag::tells-sh-art[]
python3 tools/make-icon.py
python3 tools/make-sfx.py
// end::tells-sh-art[]

// tag::tells-sh-tests[]
mvn -pl shared,backend -Dcodename1.platform=backend test
./run-e2e.sh
// end::tells-sh-tests[]

// tag::tells-sh-desktop[]
JAVA_TOOL_OPTIONS="-Dtells.e2e.desktop=true -Dtells.prefs.seed=desktopSkin=true -Djava.util.prefs.PreferencesFactory=com.codenameone.examples.tells.MemoryPreferences -Dtells.e2e.only=DesktopShotsTest" ./run-e2e.sh
// end::tells-sh-desktop[]
