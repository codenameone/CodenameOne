# Python twin of deep-links-routing-java-005 (Deep-Links-Routing.asciidoc).
from java.com.codename1.ui import Dialog


def snippet(editForm, isDirty):
    # tag::deep-links-routing-java-005[]
    def canPop(form, reason):
        if not isDirty():
            return True
        # Discard is the ok command, so it returns true and the pop
        # proceeds. The back key fires the cancel command, which means
        # dismissing this dialog keeps the user on the form.
        return Dialog.show("Discard changes?", "You have unsaved edits.",
                "Discard", "Stay")

    editForm.setPopGuard(canPop)
    # end::deep-links-routing-java-005[]
