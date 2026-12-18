# Python twin of wearables-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import CN, Form, Label
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::wearables-java-001[]
    f = Form(BoxLayout.y())
    if CN.isWatch():
        # Compact, single-column layout suited to a small round/square screen
        f.add(Label("Hi Watch"))
        f.getToolbar().setVisible(False)
    else:
        # Full phone/tablet layout
        f.add(SpanLabel("Welcome to the full size application"))
    f.show()
    # end::wearables-java-001[]
