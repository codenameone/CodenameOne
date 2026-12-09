// Generated from docs/developer-guide source blocks. Edit the guide snippets here, not inline.

// tag::appendix-goal-dbstudio-bash-001[]
mvn compile cn1:db-check
// end::appendix-goal-dbstudio-bash-001[]

// tag::appendix-goal-dbstudio-bash-002[]
export CN1_DB_PASSWORD=secret
mvn compile cn1:dbstudio -Ddbstudio.url=jdbc:postgresql://localhost/shop -Ddbstudio.user=shop
// end::appendix-goal-dbstudio-bash-002[]

// tag::appendix-goal-dbstudio-bash-003[]
./gradlew cn1DbCheck -Pdbstudio.failOn=warning
./gradlew dbstudio -Pdbstudio.url=jdbc:sqlite:shop.db
// end::appendix-goal-dbstudio-bash-003[]
