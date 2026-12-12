# Python twin of the-components-of-codename-one-java-011.
from java.com.codename1.ui import Button, Dialog, Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-011[]
    hi = Form("Blur Dialog", BoxLayout(BoxLayout.Y_AXIS))
    Dialog.setDefaultBlurBackgroundRadius(8)
    showDialog = Button("Blur")
    showDialog.addActionListener(lambda e: Dialog.show("Blur", "Is On/* omitted */", "OK", None))
    hi.add(showDialog)
    hi.show()
    # end::the-components-of-codename-one-java-011[]
