# Python twin of accessibility-repair (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.accessibility import AccessibilityAction, AccessibilityRole


def snippet(iconOnlyButton, deleteMessage):
    # tag::accessibility-repair[]
    def perform(component, argument):
        deleteMessage()
        return True

    (iconOnlyButton.getSemantics()
            .setRole(AccessibilityRole.BUTTON)
            .setLabel("Delete message")
            .setHint("Removes this message from the conversation")
            .setIdentifier("message-delete")
            .addAction(AccessibilityAction(
                    AccessibilityAction.ACTIVATE,
                    None,
                    perform)))
    # end::accessibility-repair[]
