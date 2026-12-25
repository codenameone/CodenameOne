// Generated from docs/developer-guide source blocks. Edit the guide snippets here, not inline.

// tag::launchpad-tutorial-bash-001[]
mvn cn1:launchpad-prototype -Dcn1.design=designs/week -Dcn1.prototype=week
# or: gradle cn1LaunchpadPrototype -Pcn1.design=designs/week -Pcn1.prototype=week
// end::launchpad-tutorial-bash-001[]

// tag::launchpad-tutorial-bash-002[]
mvn cn1:launchpad-prototype -Dcn1.prototype=week
// end::launchpad-tutorial-bash-002[]

// tag::launchpad-tutorial-bash-003[]
mvn cn1:launchpad-prototype -Dcn1.design=designs/focus -Dcn1.prototype=focus
// end::launchpad-tutorial-bash-003[]
