// Generated from docs/developer-guide source blocks. Edit the guide snippets here, not inline.

// tag::appendix-goal-visualize-bash-001[]
mvn cn1:visualize -Dcodevisualizer.base=master
// end::appendix-goal-visualize-bash-001[]

// tag::appendix-goal-visualize-bash-002[]
mvn cn1:visualize -Dcodevisualizer.base=master &
java .agent-skills/codename-one/tools/Sim.java --visualizer call visualizer_model '{"request":"summary"}'
// end::appendix-goal-visualize-bash-002[]
