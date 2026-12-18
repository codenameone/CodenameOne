# Python twin of the-components-of-codename-one-java-031.
from java.com.codename1.io import Log
from java.com.codename1.ui import Button, Form
from java.com.codename1.ui.plaf import Border, Style


def snippet():
    # tag::the-components-of-codename-one-java-031[]
    hi = Form("Button")
    b = Button("Link Button")
    b.getAllStyles().setBorder(Border.createEmpty())
    b.getAllStyles().setTextDecoration(Style.TEXT_DECORATION_UNDERLINE)
    hi.add(b)
    b.addActionListener(lambda e: Log.p("Clicked"))
    # end::the-components-of-codename-one-java-031[]
