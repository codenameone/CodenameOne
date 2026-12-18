"""Settings: the battle name, sound, analytics consent, push, the server."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import Switch
from java.com.codename1.io import Preferences
from java.com.codename1.ui import Command, Container, Dialog, Label, TextField
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codenameone.examples.skirmish.api import ProfileDto

from skirmish import appconfig
from skirmish.engage import notifications, telemetry
from skirmish.net import api, session
from skirmish.ui import nav, ui

SOUND_KEY = "skirmish.sound"


def apply():
    """Applies what was chosen in an earlier run."""
    from skirmish.battle import sfx
    sfx.setMuted(not Preferences.get(SOUND_KEY, True))


def show():
    from skirmish.battle import sfx
    f = ui.form("Settings", "settings")
    ui.back(f, nav.home)
    name = TextField(session.user().displayName(), "Battle name", 16, TextField.ANY)
    name.setUIID("NameField")
    name.setName("displayName")

    def renamed(p):
        session.setUser(p)
        ui.toast("Renamed")

    f.add(ui.label("Battle name", "SectionTitle"))
    f.add(ui.panel(name, ui.stone("Rename", "rename", lambda e: api.account().saveProfile(
        ProfileDto(name.getText().strip()), Net.to(renamed, ui.failed)))))

    def sound(on):
        Preferences.set(SOUND_KEY, on)
        sfx.setMuted(not on)

    f.add(ui.label("Game", "SectionTitle"))
    f.add(ui.panel(
        _toggle("Sound", "sound", not sfx.isMuted(), sound),
        _toggle("Share anonymous usage", "analytics", telemetry.allowed(), telemetry.allow),
        _toggle("Notifications", "push", notifications.enabled(), notifications.setEnabled)))
    if appconfig.serverSwitchable():
        f.add(ui.stone("Server: " + appconfig.serverUrl(), "serverButton", lambda e: chooseServer()))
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
    from skirmish.ui import signinform
    url = TextField(appconfig.serverUrl(), "http://192.168.1.10:8080", 30, TextField.URL)
    url.setName("serverUrl")
    if Dialog.show("Server", url, Command("Cancel"), Command("Use")).getCommandName() == "Use":
        appconfig.setServerUrl(url.getText().strip())
        session.start(appconfig.serverUrl())
        signinform.show()
