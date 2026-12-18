"""A new player: a runner name, an e-mail address and a password."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import TextField
from java.com.codenameone.examples.dash.api import RegisterDto

from dash.engage import telemetry
from dash.net import api, session
from dash.ui import nav, signinform, ui


def show():
    f = ui.form("New player", "register")
    ui.back(f, signinform.show)
    name = TextField("", "Your runner name", 16, TextField.ANY)
    name.setUIID("NameField")
    name.setName("displayName")
    name.setMaxSize(16)
    email = signinform.field("Email", TextField.EMAILADDR, "email")
    password = signinform.field("Password (8+ characters)", TextField.PASSWORD, "password")

    def create(e):
        mail = email.getText().strip()
        pw = password.getText()

        def registered(player):
            telemetry.registered()
            session.signIn(mail, pw, lambda: ui.later(nav.signedIn), ui.failed)

        api.account().register(RegisterDto(mail, pw, name.getText().strip()), Net.to(registered, ui.failed))

    col = ui.column()
    col.add(signinform.heroes())
    col.add(ui.label("Choose your runner name", "SectionTitle"))
    col.add(ui.panel(name))
    col.add(ui.panel(email, password, ui.primary("Start running", "createButton", create)))
    f.add(ui.centeredColumn(col))
    f.show()
