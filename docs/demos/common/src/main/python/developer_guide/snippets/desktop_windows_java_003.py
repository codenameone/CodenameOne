# Python twin of desktop-windows-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Label


def snippet(component):
    # tag::desktop-windows-java-003[]
    top = component.getTopLevelContainer()
    top.getContentPane().add(Label("works in either"))
    top.registerAnimated(component)
    focused = top.getFocused()
    # end::desktop-windows-java-003[]
