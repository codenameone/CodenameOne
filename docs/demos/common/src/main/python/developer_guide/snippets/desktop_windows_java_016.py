from java.com.codename1.ui import Dialog, Label
from java.com.codename1.ui.layouts import BorderLayout


def snippet(window):
    # tag::desktop-windows-java-016[]
    confirm = Dialog("Confirm")
    confirm.setLayout(BorderLayout())
    confirm.add(BorderLayout.CENTER, Label("Delete the selected document?"))
    confirm.setTopLevelHost(window)
    result = confirm.showDialog()
    # end::desktop-windows-java-016[]
