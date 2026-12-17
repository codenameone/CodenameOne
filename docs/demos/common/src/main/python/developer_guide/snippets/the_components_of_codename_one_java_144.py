# Python twin of the-components-of-codename-one-java-144.
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import Button, Dialog, Form
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-144[]
    hi = Form("Popup Dialog", BoxLayout(BoxLayout.Y_AXIS))
    showDialog = Button("Show")

    def onShow(e):
        d = Dialog("Title")
        d.setLayout(BorderLayout())
        d.add(BorderLayout.CENTER, SpanLabel("Dialog Body", "DialogBody"))
        # the popup points at the button, which must be on screen to have a position
        d.showPopupDialog(showDialog)

    showDialog.addActionListener(onShow)
    hi.add(showDialog)
    hi.show()
    # end::the-components-of-codename-one-java-144[]
