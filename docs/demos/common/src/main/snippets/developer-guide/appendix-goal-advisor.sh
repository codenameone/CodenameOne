// Generated from docs/developer-guide source blocks. Edit the guide snippets here, not inline.

// tag::appendix-goal-advisor-bash-001[]
mvn cn1:advisor
// end::appendix-goal-advisor-bash-001[]

// tag::appendix-goal-advisor-bash-002[]
mvn cn1:advisor -Dadvisor.headless=true
mvn cn1:advisor -Dadvisor.headless=true -Dadvisor.report=md -Dadvisor.out=checklist.md
// end::appendix-goal-advisor-bash-002[]

// tag::appendix-goal-advisor-bash-003[]
./gradlew advisor
./gradlew advisor -Padvisor.headless=true -Padvisor.failOn=warning
// end::appendix-goal-advisor-bash-003[]
