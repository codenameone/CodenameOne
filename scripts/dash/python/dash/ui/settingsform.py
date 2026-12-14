"""Settings: the runner's name, sound, the on-screen buttons, analytics,
notifications, the server and signing out."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import Switch
from java.com.codename1.io import Preferences
from java.com.codename1.ui import Command, Container, Dialog, Label, TextField
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codenameone.examples.dash.api import ProfileDto

from dash import appconfig
from dash.engage import notifications, telemetry
from dash.net import api, session
from dash.ui import nav, ui

SOUND_KEY = "dash.sound"


def apply():
    """Puts the saved settings in force at start-up."""
    from dash.run import sfx
    sfx.setMuted(not Preferences.get(SOUND_KEY, True))


def show():
    from dash.run import runview, sfx
    f = ui.form("Settings", "settings")
    ui.back(f, nav.home)
    name = TextField(session.user().displayName(), "Runner name", 16, TextField.ANY)
    name.setUIID("NameField")
    name.setName("displayName")

    def renamed(p):
        session.setUser(p)
        ui.toast("Renamed")

    f.add(ui.label("Runner name", "SectionTitle"))
    f.add(ui.panel(name, ui.secondary("Rename", "rename", lambda e: api.account().saveProfile(
        ProfileDto(name.getText().strip()), Net.to(renamed, ui.failed)))))

    def sound(on):
        Preferences.set(SOUND_KEY, on)
        sfx.setMuted(not on)

    f.add(ui.label("Game", "SectionTitle"))
    f.add(ui.panel(
        _toggle("Sound", "sound", not sfx.isMuted(), sound),
        _toggle("On-screen buttons", "touchButtons", Preferences.get(runview.BUTTONS_KEY, True),
                lambda on: Preferences.set(runview.BUTTONS_KEY, on)),
        _toggle("Share anonymous usage", "analytics", telemetry.allowed(), telemetry.allow),
        _toggle("Notifications", "push", notifications.enabled(), notifications.setEnabled)))
    if appconfig.serverSwitchable():
        f.add(ui.label("Server", "SectionTitle"))
        f.add(ui.secondary("Server: " + appconfig.serverUrl(), "serverButton", lambda e: chooseServer()))
    f.add(ui.button("Sign out", "DangerButton", "signOut", lambda e: nav.signOut()))
    f.show()


def _toggle(text, name, value, flipped):
    s = Switch()
    s.setName(name)
    s.setValue(value)
    s.addActionListener(lambda e: flipped(s.isValue()))
    row = Container(BorderLayout())
    row.setUIID("SettingRow")
    row.add(BorderLayout.CENTER, Label(text, "SettingLabel")).add(BorderLayout.EAST, s)
    return row


def chooseServer():
    from dash.ui import signinform
    url = TextField(appconfig.serverUrl(), "http://192.168.1.10:8080", 30, TextField.URL)
    url.setName("serverUrl")
    if Dialog.show("Server", url, Command("Cancel"), Command("Use")).getCommandName() == "Use":
        appconfig.setServerUrl(url.getText().strip())
        session.start(appconfig.serverUrl())
        signinform.show()
