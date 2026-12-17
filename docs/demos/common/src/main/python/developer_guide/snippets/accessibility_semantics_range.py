# Python twin of accessibility-semantics-range (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.accessibility import AccessibilityRange, AccessibilityRole


def snippet(rating):
    # tag::accessibility-semantics-range[]
    (rating.getSemantics()
            .setRole(AccessibilityRole.SLIDER)
            .setLabel("Rating")
            .setRange(AccessibilityRange(0, 5, 3, 1, "3 out of 5")))
    # end::accessibility-semantics-range[]
