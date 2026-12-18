# Python twin of the-components-of-codename-one-java-136.
from java.com.codename1.components import Accordion, SpanLabel
from java.com.codename1.ui import Button, CheckBox, Form, Label, TextField
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-136[]
    f = Form("Accordion", BoxLayout(BoxLayout.Y_AXIS))
    f.setScrollableY(True)
    accr = Accordion()
    accr.addContent("Item1", SpanLabel("The quick brown fox jumps over the lazy dog\n"
                                       + "The quick brown fox jumps over the lazy dog"))
    accr.addContent("Item2", SpanLabel("The quick brown fox jumps over the lazy dog\n"
                                       + "The quick brown fox jumps over the lazy dog\n "
                                       + "The quick brown fox jumps over the lazy dog\n "
                                       + "The quick brown fox jumps over the lazy dog\n "
                                       + ""))

    accr.addContent("Item3", BoxLayout.encloseY(Label("Label"), TextField(), Button("Button"), CheckBox("CheckBox")))

    f.add(accr)
    f.show()
    # end::the-components-of-codename-one-java-136[]
