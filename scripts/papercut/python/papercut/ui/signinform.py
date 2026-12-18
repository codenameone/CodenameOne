"""Signing in, and opening an account. Neither is needed to play: a guest
plays every mode, and signs in only to put a run on the boards."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import TextField
from java.com.codenameone.examples.papercut.api import RegisterDto

from papercut.net import api, session
from papercut.ui import ui


def show():
    from papercut.ui import nav
    f = ui.form("Sign in", "signin")
    ui.desktopColumn(f)
    ui.back(f, nav.home)
    email = field("Email", TextField.EMAILADDR, "email")
    password = field("Password", TextField.PASSWORD, "password")
    card = ui.panel(ui.label("Papercut", "CardTitle"),
                    ui.label("Sign in to put your runs on the boards.", "CardText"),
                    email, password,
                    ui.primary("Sign in", "signInButton", lambda e: session.signIn(
                        email.getText().strip(), password.getText(),
                        lambda: ui.later(nav.signedIn), ui.failed)),
                    ui.secondary("New here? Open an account", "registerButton", lambda e: register()))
    f.add(ui.centeredColumn(ui.column(card)))
    f.show()


def register():
    """A new account: the name on the boards, then the sign-in details."""
    from papercut.ui import nav
    f = ui.form("New account", "register")
    ui.desktopColumn(f)
    ui.back(f, show)
    name = field("Name on the boards", TextField.ANY, "displayName")
    email = field("Email", TextField.EMAILADDR, "email")
    password = field("Password", TextField.PASSWORD, "password")

    def create(e):
        mail = email.getText().strip()
        pas = password.getText()
        api.account().register(
            RegisterDto(mail, pas, name.getText().strip()),
            Net.to(lambda player: session.signIn(mail, pas, lambda: ui.later(nav.signedIn), ui.failed),
                   ui.failed))

    card = ui.panel(ui.label("Pick a pen name", "CardTitle"), name, email, password,
                    ui.primary("Open account", "createButton", create))
    f.add(ui.centeredColumn(ui.column(card)))
    f.show()


def field(hint, constraint, name):
    t = TextField("", hint, 20, constraint)
    t.setName(name)
    return t
