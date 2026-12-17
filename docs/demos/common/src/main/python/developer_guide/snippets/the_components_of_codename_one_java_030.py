# Python twin of the-components-of-codename-one-java-030.
from java.com.codename1.io import Log
from java.com.codename1.ui import Button, Form


def snippet():
    # tag::the-components-of-codename-one-java-030[]
    hi = Form("Button")
    b = Button("My Button")
    hi.add(b)
    b.addActionListener(lambda e: Log.p("Clicked"))
    # end::the-components-of-codename-one-java-030[]
