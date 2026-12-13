# Python twin of accessibility-semantics-inspection (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.accessibility import AccessibilityAssertions, AccessibilityInspector


def snippet(myForm, screenX, screenY):
    # tag::accessibility-semantics-inspection[]
    tree = AccessibilityInspector.snapshot(myForm)

    AccessibilityAssertions.assertNoErrors(tree)
    AccessibilityAssertions.assertNoUnlabeledInteractiveNodes(tree)

    diagnosticJson = tree.toJson()
    hit = tree.getNodeAt(screenX, screenY)
    # end::accessibility-semantics-inspection[]
