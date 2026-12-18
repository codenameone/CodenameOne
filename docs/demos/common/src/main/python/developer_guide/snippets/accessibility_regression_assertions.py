# Python twin of accessibility-regression-assertions (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.accessibility import AccessibilityAction, AccessibilityAssertions, AccessibilityInspector, AccessibilityRole


def snippet(form):
    # tag::accessibility-regression-assertions[]
    tree = AccessibilityInspector.snapshot(form)
    AccessibilityAssertions.assertNoErrors(tree)
    AccessibilityAssertions.assertNoUnlabeledInteractiveNodes(tree)

    save = tree.getNodeByIdentifier("profile-save")
    assert save.getRole() == AccessibilityRole.BUTTON
    assert save.getAction(AccessibilityAction.ACTIVATE) is not None
    # end::accessibility-regression-assertions[]
