"""Where the server is. A released app has one answer and no use for this
screen; while you are developing, it is how a phone is pointed at the server
running on your computer -- ``http://`` and the computer's address on the
network, since ``localhost`` on a phone is the phone."""
from java.com.codename1.ui import TextArea
from java.com.codename1.ui.layouts import BorderLayout

from lingo.net import session
from lingo.ui import nav, ui


def show(previous):
    f = ui.form("Server address", "Server")
    ui.back(f, previous)
    page = ui.page()
    page.add(ui.text("The address of the Lingo server this app talks to. "
                     "Changing it signs you out.", "LnText"))
    url = ui.field(page, "Address", "url", "http://192.168.1.20:8080", TextArea.URL)
    url.setText(session.serverUrl())
    page.add(ui.primary("Save", "submit", lambda e: nav.changeServer(url.getText())))
    f.add(BorderLayout.CENTER, page)
    f.show()
