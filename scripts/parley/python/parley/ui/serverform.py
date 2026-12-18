"""Pointing the app at another server."""
from java.com.codename1.ui import TextArea
from java.com.codename1.ui.layouts import BorderLayout

from parley.net import session
from parley.ui import nav, ui


def show(previous):
    form = ui.form("Server address", "Server")
    ui.back(form, previous)
    page = ui.page()
    page.add(ui.text("The address of the Parley server this app talks to. Changing it signs you out.", "PlText"))
    url = ui.field(page, "Address", "url", "http://192.168.1.20:8080", TextArea.URL)
    url.setText(session.serverUrl())
    page.add(ui.primary("Save", "submit", lambda e: nav.changeServer(url.getText())))
    form.add(BorderLayout.CENTER, page)
    form.show()
