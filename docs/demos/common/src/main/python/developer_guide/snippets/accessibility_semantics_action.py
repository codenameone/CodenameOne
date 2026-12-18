# Python twin of accessibility-semantics-action (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.accessibility import AccessibilityAction


def snippet(card, archiveMessage):
    # tag::accessibility-semantics-action[]
    def perform(component, argument):
        archiveMessage()
        return True

    card.getSemantics().addAction(AccessibilityAction(
            "archive",
            "Archive message",
            perform))
    # end::accessibility-semantics-action[]
