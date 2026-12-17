# Python twin of the-components-of-codename-one-java-017.
from java.com.codename1.ui import Button, Form, Label
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-017[]
    hi = Form("AutoSize", BoxLayout.y())

    a = Label("Short Text")
    a.setAutoSizeMode(True)
    b = Label("Much Longer Text than the previous line...")
    b.setAutoSizeMode(True)
    c = Label("MUCH MUCH MUCH Much Longer Text than the previous line by a pretty big margin...")
    c.setAutoSizeMode(True)

    a1 = Button("Short Text")
    a1.setAutoSizeMode(True)
    b1 = Button("Much Longer Text than the previous line...")
    b1.setAutoSizeMode(True)
    c1 = Button("MUCH MUCH MUCH Much Longer Text than the previous line by a pretty big margin...")
    c1.setAutoSizeMode(True)
    hi.addAll(a, b, c, a1, b1, c1)

    hi.show()
    # end::the-components-of-codename-one-java-017[]
