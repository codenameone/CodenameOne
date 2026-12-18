# Python twin of dynamic-colors (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Label
from java.com.codename1.ui.plaf import DynamicColors


def snippet():
    # tag::dynamic-colors[]
    accent = DynamicColors.getColor(DynamicColors.ACCENT, 0x3f51b5)
    title = Label("Welcome")
    title.getAllStyles().setFgColor(accent)
    # end::dynamic-colors[]
