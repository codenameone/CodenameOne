# Python twin of haptics (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Button, Haptics


def snippet():
    # tag::haptics[]
    save = Button("Save")

    def on_save(e):
        Haptics.impact(Haptics.MEDIUM)
        # ... save the document ...
        Haptics.notification(Haptics.SUCCESS)
    save.addActionListener(on_save)
    # end::haptics[]
