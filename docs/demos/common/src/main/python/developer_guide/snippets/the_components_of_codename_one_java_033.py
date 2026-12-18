# Python twin of the-components-of-codename-one-java-033.
from java.com.codename1.ui import Button, Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-033[]
    f = Form("Pixel Perfect", BoxLayout.y())
    b = Button("Raised Button", "RaisedButton")
    r = Button("Flat Button")
    f.add(b)
    f.add(r)
    f.show()
    # end::the-components-of-codename-one-java-033[]
