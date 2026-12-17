# Python twin of the-components-of-codename-one-java-008.
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import Dialog
from java.com.codename1.ui.layouts import BorderLayout


def snippet(hi):
    # tag::the-components-of-codename-one-java-008[]
    d = Dialog("Title")
    d.setLayout(BorderLayout())
    d.add(BorderLayout.CENTER, SpanLabel("Dialog Body", "DialogBody"))
    d.show(hi.getHeight() // 2, 0, 0, 0)
    # end::the-components-of-codename-one-java-008[]
