# Python twin of desktop-windows-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Label, Window
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::desktop-windows-java-004[]
    window = Window("Inspector", BorderLayout())
    l = Label("hi")
    window.add(BorderLayout.CENTER, l)

    l.getTopLevelContainer()   # the Window
    l.getComponentForm()       # null -- a Window is not a Form
    # end::desktop-windows-java-004[]
