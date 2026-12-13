# Python twin of accessibility-semantics-button (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Button


def snippet():
    # tag::accessibility-semantics-button[]
    save = Button("Save")
    (save.getSemantics()
            .setHint("Saves the edited profile")
            .setIdentifier("profile-save"))
    # end::accessibility-semantics-button[]
