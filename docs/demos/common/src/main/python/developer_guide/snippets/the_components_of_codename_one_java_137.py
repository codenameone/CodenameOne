# Python twin of the-components-of-codename-one-java-137.
from java.com.codename1.components import FloatingHint
from java.com.codename1.ui import Button, Form, TextField
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-137[]
    hi = Form("Floating Hint", BoxLayout.y())
    first = TextField("", "First Field")
    second = TextField("", "Second Field")
    (hi.add(FloatingHint(first))
        .add(FloatingHint(second))
        .add(Button("Go")))
    hi.show()
    # end::the-components-of-codename-one-java-137[]
