# Python twin of tvplatforms-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import CN, Form, Label
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::tvplatforms-java-001[]
    f = Form(BoxLayout.y())
    if CN.isTV():
        # 10-foot UI: larger fonts, generous spacing, focus-driven navigation
        f.add(Label("Hello TV"))
    else:
        # Full phone/tablet layout
        f.add(Label("Hello"))
    f.show()
    # end::tvplatforms-java-001[]
