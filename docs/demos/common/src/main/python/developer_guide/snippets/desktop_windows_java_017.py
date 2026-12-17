from java.com.codename1.ui import Dialog, Label
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::desktop-windows-java-017[]
    confirm = Dialog("Confirm")
    confirm.setLayout(BorderLayout())
    confirm.add(BorderLayout.CENTER, Label("Delete the selected document?"))

    # opens as a real operating system window on the desktop, and as an ordinary
    # dialog everywhere else
    confirm.setNativeWindowMode(True)
    result = confirm.showDialog()
    # end::desktop-windows-java-017[]
