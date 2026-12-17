"""Sound, the daily-sheet notification, the name on the boards, the server
(so a phone can reach a laptop on the same network), and signing out."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import CheckBox, TextField
from java.com.codenameone.examples.ledge.api import ProfileDto

from ledge import appconfig
from ledge.engage import notifications
from ledge.net import api, session
from ledge.play import sfx
from ledge.ui import ui


def show():
    from ledge.ui import nav
    f = ui.form("Settings", "settings")
    ui.desktopColumn(f)
    ui.back(f, nav.home)
    sound = CheckBox.createToggle("Sound")
    sound.setName("sound")
    sound.setSelected(not sfx.isMuted())
    sound.addActionListener(lambda e: sfx.setMuted(not sound.isSelected()))
    f.add(ui.panel(ui.label("Sound", "CardTitle"), sound))
    if notifications.available():
        push = CheckBox.createToggle("Tell me when today's sheet is out")
        push.setName("push")
        push.setSelected(notifications.enabled())
        push.addActionListener(lambda e: notifications.setEnabled(push.isSelected()))
        f.add(ui.panel(push))
    if session.user() is not None:
        name = TextField(session.user().displayName(), "Name on the boards", 20, TextField.ANY)
        name.setName("displayName")

        def saved(p):
            session.setUser(p)
            ui.toast("Saved")

        f.add(ui.panel(ui.label("You", "CardTitle"), name,
                       ui.primary("Save", "saveProfile", lambda e: api.account().saveProfile(
                           ProfileDto(name.getText().strip(), session.user().scarf()),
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
