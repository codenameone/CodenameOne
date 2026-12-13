# Python twin of accessibility-semantics-live (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.accessibility import AccessibilityLiveRegion, AccessibilityRole


def snippet(status):
    # tag::accessibility-semantics-live[]
    (status.getSemantics()
            .setRole(AccessibilityRole.ALERT)
            .setLiveRegion(AccessibilityLiveRegion.POLITE))
    status.setText("Upload complete")
    # end::accessibility-semantics-live[]
