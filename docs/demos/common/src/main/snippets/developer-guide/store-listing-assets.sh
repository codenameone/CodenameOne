// Generated from docs/developer-guide source blocks. Edit the guide snippets here, not inline.

// tag::store-listing-assets-bash-001[]
java .agent-skills/codename-one/tools/ListingCopy.java
# == apple/en-US (primary)
#   App name              19/30   [#############.......]
#   Subtitle              27/30   [##################..]
#   Keywords              81/100  bytes [################....]
#   Promotional text      61/170  [#######.............]
# ...
# 0 error(s), 0 warning(s)
// end::store-listing-assets-bash-001[]

// tag::store-listing-assets-bash-002[]
scripts/store-assets-demo.sh wayline
scripts/store-assets-demo.sh bazaar
// end::store-listing-assets-bash-002[]

// tag::store-listing-assets-bash-003[]
mvn cn1:aso-track -Dterms="habit tracker,streaks" -Dstore=apple -Dcountry=us
mvn cn1:aso-track -Dcompetitors=1234567890 -Dstore=apple
# ... a week or two later
mvn cn1:aso-report -Ddays=30
java .agent-skills/codename-one/tools/AsoAdvisor.java --write
java .agent-skills/codename-one/tools/ListingCopy.java
mvn cn1:metadata-push
// end::store-listing-assets-bash-003[]
