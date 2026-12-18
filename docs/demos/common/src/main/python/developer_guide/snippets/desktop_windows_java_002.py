# Python twin of desktop-windows-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Window


def snippet():
    # tag::desktop-windows-java-002[]
    w = Window("Tools")   # throws on a phone
    w.show()
    # end::desktop-windows-java-002[]
