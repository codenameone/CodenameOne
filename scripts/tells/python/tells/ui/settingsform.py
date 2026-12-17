"""Sound, the daily-table notification, the name on the boards, the server
(so a phone can reach a laptop on the same network), and signing out."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import SpanLabel, Switch
from java.com.codename1.ui import Container, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.tells.api import ProfileDto

from tells import appconfig
from tells.engage import notifications
from tells.net import api, session
from tells.play import sfx
from tells.ui import ui


def show():
    from tells.ui import nav
    f = ui.form("Settings", "settings")
    ui.desktopColumn(f)
    ui.back(f, nav.home)
    # Real switches, label on the left, as a phone's own settings are.
    sound = Switch()
    sound.setName("sound")
    sound.setValue(not sfx.isMuted())
    sound.addChangeListener(lambda e: sfx.setMuted(not sound.isValue()))
    rows = BoxLayout.encloseY(_switchRow("Sound effects", sound))
    if notifications.available():
        push = Switch()
        push.setName("push")
        push.setValue(notifications.enabled())
        push.addChangeListener(lambda e: notifications.setEnabled(push.isValue()))
        rows.add(_switchRow("Tell me when today's table opens", push))
    f.add(ui.panel(ui.label("Table", "CardTitle"), rows))
    if session.user() is not None:
        name = TextField(session.user().displayName(), "Name on the boards", 20, TextField.ANY)
        name.setName("displayName")

        def saved(p):
            session.setUser(p)
            ui.toast("Saved")

        f.add(ui.panel(ui.label("You", "CardTitle"), name,
                       ui.primary("Save", "saveProfile", lambda e: api.account().saveProfile(
                           ProfileDto(name.getText().strip(), session.user().cardBack()),
                           Net.to(lambda p: ui.later(lambda: saved(p)), ui.failed))),
                       ui.secondary("Sign out", "signOut", lambda e: nav.signOut())))
    if appconfig.serverSwitchable():
        server = TextField(appconfig.serverUrl(), "Server", 30, TextField.URL)
        server.setName("server")

        def useServer(e):
            appconfig.setServerUrl(server.getText())
            session.start(appconfig.serverUrl())
            nav.launch()

        f.add(ui.panel(ui.label("Server", "CardTitle"), server,
                       ui.secondary("Use this server", "useServer", useServer)))
    f.show()


def _switchRow(text, control):
    row = Container(BorderLayout())
    row.add(BorderLayout.CENTER, SpanLabel(text))
    row.add(BorderLayout.EAST, BorderLayout.centerAbsolute(control))
    return row
