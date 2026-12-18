"""The first screen for someone not signed in: the city at dusk behind three
runners, the sign-in panel, and a level anyone can try without an account."""
from java.com.codename1.ui import CN, Component, Container, Label, TextField
from java.com.codename1.ui.layouts import BoxLayout, FlowLayout, LayeredLayout
from java.com.codenameone.examples.dash.rules import Content

from dash.net import session
from dash.ui import kit, nav, portraits, ui


def show():
    from dash.run import levels
    from dash.ui import registerform, runform
    f = ui.form("", "signin")
    f.setLayout(LayeredLayout())
    f.setScrollable(False)
    f.add(kit.backdrop())
    f.getToolbar().hideToolbar()
    col = ui.column()
    col.add(heroes())
    col.add(ui.label("DASH", "Logo"))
    col.add(FlowLayout.encloseCenter(ui.label("Run. Race. Build.", "Tagline")))
    email = field("Email", TextField.EMAILADDR, "email")
    password = field("Password", TextField.PASSWORD, "password")
    guest = ui.button("Try a level without an account", "LinkButton", "practiceButton",
                      lambda e: runform.solo(levels.official(Content.CAUSEWAY), 1, "guest", None, show))

    def signIn(e):
        session.signIn(email.getText().strip(), password.getText(), lambda: ui.later(nav.signedIn), ui.failed)

    col.add(ui.panel(email, password,
                     ui.primary("Sign in", "signInButton", signIn),
                     ui.secondary("Create an account", "registerButton", lambda e: registerform.show()),
                     guest))
    safe = ui.centeredColumn(col)
    safe.setSafeArea(True)
    front = Container(BoxLayout.yCenter())
    front.setScrollableY(True)
    front.add(safe)
    f.add(front)
    f.show()


def heroes():
    h = CN.convertToPixels(26)
    c = Container(FlowLayout(Component.CENTER, Component.BOTTOM))
    c.add(Label(portraits.figure("runner-nova", h * 4 // 5), "SignInHero"))
    c.add(Label(portraits.figure("runner-dash", h), "SignInHero"))
    c.add(Label(portraits.figure("runner-kite", h * 4 // 5), "SignInHero"))
    c.setName("heroes")
    return c


def field(hint, constraint, name):
    t = TextField("", hint, 20, constraint)
    t.setUIID("GameField")
    t.setName(name)
    return t
