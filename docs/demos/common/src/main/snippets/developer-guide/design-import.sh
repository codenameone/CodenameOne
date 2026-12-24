// Generated from docs/developer-guide source blocks. Edit the guide snippets here, not inline.

// tag::design-import-bash-001[]
mvn cn1:import-design            # Maven
./gradlew importDesign           # Gradle
// end::design-import-bash-001[]

// tag::design-import-bash-002[]
mvn cn1:import-design -Dcn1.design=designs/login.sketch -Dcn1.design.class=LoginForm
./gradlew importDesign -Pcn1.design=designs/login.sketch -Pcn1.design.class=LoginForm
// end::design-import-bash-002[]

// tag::design-import-bash-003[]
export FIGMA_TOKEN=figd_...
mvn cn1:import-design -Dcn1.design="https://www.figma.com/design/KEY/Shop?node-id=0-1"
// end::design-import-bash-003[]

// tag::design-import-bash-004[]
cd scripts/designimport
./design-import.sh                                # the desktop window
./design-import.sh login.sketch out LoginForm     # headless: writes the form, CSS and test
./design-import.sh --script ops.json              # headless: plays a list of operations
./design-import.sh --mcp-stdio                    # an MCP server on standard input and output
// end::design-import-bash-004[]

// tag::design-import-bash-005[]
mvn cn1:launchpad-prototype -Dcn1.design=designs/week -Dcn1.prototype=week
./gradlew cn1LaunchpadPrototype -Pcn1.design=designs/week -Pcn1.prototype=week
// end::design-import-bash-005[]
