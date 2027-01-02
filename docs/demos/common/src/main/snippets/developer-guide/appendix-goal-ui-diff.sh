// Generated from docs/developer-guide source blocks. Edit the guide snippets here, not inline.

// tag::appendix-goal-ui-diff-bash-001[]
mvn cn1:ui-diff
// end::appendix-goal-ui-diff-bash-001[]

// tag::appendix-goal-ui-diff-bash-002[]
mvn cn1:ui-diff -Dcn1.uidiff.expect=Checkout,Cart
// end::appendix-goal-ui-diff-bash-002[]

// tag::appendix-goal-ui-diff-bash-003[]
uidiff() { java -jar target/cn1-ui-diff/ui-diff.jar "$@"; }
uidiff list
uidiff show CartForm
uidiff approve CartForm --reason "the new total was asked for"
uidiff reject 5301a4a4 --reason "the button lost its brand color"
// end::appendix-goal-ui-diff-bash-003[]

// tag::appendix-goal-ui-diff-bash-004[]
# src/test/ui-flows/order.flow
form com.example.CartForm
tap Add to cart
type Email = me@example.com
settle
shot Cart
tap Pay now
ignore Last updated
shot Receipt
// end::appendix-goal-ui-diff-bash-004[]

// tag::appendix-goal-ui-diff-bash-005[]
S=.agent-skills/codename-one/tools/Sim.java
java $S mark cart
# edit theme.css or the form in the GUI Builder
java $S mark cart after
// end::appendix-goal-ui-diff-bash-005[]

// tag::appendix-goal-ui-diff-bash-006[]
# src/test/ui-flows/cart.flow
form com.example.CartForm
film Added = tap Add to cart
film Checkout = tap Check out
// end::appendix-goal-ui-diff-bash-006[]
