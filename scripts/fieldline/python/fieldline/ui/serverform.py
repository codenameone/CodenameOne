"""Where the server is. A released app has one answer and no use for this
screen; while you are developing, it is how a phone is pointed at the server
running on your computer -- ``http://`` and the computer's address on the
network, since ``localhost`` on a phone is the phone."""
from java.com.codename1.ui import TextArea
from java.com.codename1.ui.layouts import BorderLayout

from fieldline.net import session
from fieldline.ui import ui


def show(previous):
    from fieldline.ui import nav
    f = ui.form("Server address", "Server")
    ui.back(f, previous)
    p = ui.page()
    p.add(ui.text("The address of the Fieldline server this app talks to. "
                  "Changing it signs you out.", "WlText"))
    url = ui.field(p, "Address", "url", "http://192.168.1.20:8080", TextArea.URL)
    url.setText(session.serverUrl())
    p.add(ui.primary("Save", "submit", lambda e: nav.changeServer(url.getText())))
    f.add(BorderLayout.CENTER, p)
    f.show()
