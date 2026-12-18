# Python twin of accessibility-semantics-grouping (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.accessibility import AccessibilityGrouping, AccessibilityRole


def snippet(summaryCard):
    # tag::accessibility-semantics-grouping[]
    (summaryCard.getSemantics()
            .setRole(AccessibilityRole.GENERIC)
            .setGrouping(AccessibilityGrouping.MERGE_DESCENDANTS))
    # end::accessibility-semantics-grouping[]
