"""A new player: a battle name, an e-mail address and a password."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Label, TextField
from java.com.codenameone.examples.skirmish.api import RegisterDto

from skirmish.engage import telemetry
from skirmish.net import api, session
from skirmish.ui import nav, signinform, ui


def show():
    f = ui.form("New player", "register")
    ui.back(f, signinform.show)
    name = TextField("", "Your battle name", 16, TextField.ANY)
    name.setUIID("NameField")
    name.setName("displayName")
    name.setMaxSize(16)
    preview = Label("???", "NamePreview")

    def previewName(type_, index):
        n = name.getText().strip()
        preview.setText("???" if len(n) == 0 else n)
        preview.getParent().revalidate()

    name.addDataChangedListener(previewName)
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
    col.add(ui.label("Choose your battle name", "SectionTitle"))
    col.add(ui.panel(name, ui.centered(preview)))
    col.add(ui.panel(email, password, ui.wood("Enter the arena", "createButton", create)))
    f.add(ui.centeredColumn(col))
    f.show()
