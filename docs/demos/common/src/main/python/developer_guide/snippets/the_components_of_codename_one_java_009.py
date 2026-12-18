# Python twin of the-components-of-codename-one-java-009.
from java.com.codename1.ui import Button, Dialog, Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-009[]
    hi = Form("Tint Dialog", BoxLayout(BoxLayout.Y_AXIS))
    showDialog = Button("Tint")
    showDialog.addActionListener(lambda e: Dialog.show("Tint", "Is On/* omitted */", "OK", None))
    hi.add(showDialog)
    hi.show()
    # end::the-components-of-codename-one-java-009[]
