# Python twin of desktop-windows-java-008 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Label, Window
from java.com.codename1.ui.layouts import BorderLayout


def snippet(mainWindow):
    # tag::desktop-windows-java-008[]
    dialog = Window("Confirm", BorderLayout())
    dialog.add(BorderLayout.CENTER, Label("Really delete everything?"))
    dialog.setOwnerWindow(mainWindow)
    dialog.setModalityType(Window.MODALITY_WINDOW)
    dialog.showModal()          # blocks here until the window is disposed
    # end::desktop-windows-java-008[]
