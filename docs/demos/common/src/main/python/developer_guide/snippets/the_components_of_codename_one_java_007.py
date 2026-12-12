# Python twin of the-components-of-codename-one-java-007.
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import Dialog
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::the-components-of-codename-one-java-007[]
    d = Dialog("Title")
    d.setLayout(BorderLayout())
    d.add(BorderLayout.CENTER, SpanLabel("Dialog Body", "DialogBody"))
    d.showPacked(BorderLayout.SOUTH, True)
    # end::the-components-of-codename-one-java-007[]
