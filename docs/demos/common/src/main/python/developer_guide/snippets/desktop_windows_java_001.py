# Python twin of desktop-windows-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Desktop, Label, Window
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::desktop-windows-java-001[]
    if Desktop.isSupported():
        inspector = Window("Inspector", BorderLayout())
        inspector.add(BorderLayout.CENTER, Label("Hello from a second window"))
        inspector.setWindowSize(420, 320)
        inspector.centerOnDesktop()
        inspector.show()
    # end::desktop-windows-java-001[]
