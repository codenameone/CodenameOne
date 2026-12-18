# Python twin of desktop-windows-java-005 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Label, Window
from java.com.codename1.ui.layouts import BorderLayout


def snippet(hasUnsavedWork):
    # tag::desktop-windows-java-005[]
    unsavedChanges = hasUnsavedWork()
    w = Window("Preferences", BorderLayout())
    w.add(BorderLayout.CENTER, Label("Preferences"))
    w.setWindowSize(500, 400)
    w.setCloseOperation(Window.DISPOSE_ON_CLOSE)

    def on_close(evt):
        if unsavedChanges:
            evt.consume()          # veto the close, then prompt the user to save

    w.addCloseListener(on_close)

    w.show()
    # end::desktop-windows-java-005[]
