# Python twin of large-title.
from java.com.codename1.ui import Form, Label
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::large-title[]
    form = Form("Inbox", BoxLayout.y())
    form.getToolbar().setLargeTitle(True)
    for i in range(40):
        form.add(Label("Message " + str(i)))
    form.show()
    # end::large-title[]
