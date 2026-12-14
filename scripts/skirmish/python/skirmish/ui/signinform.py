"""Signing in, and the way to the practice arena without an account."""
from java.com.codename1.ui import CN, Component, Container, Label, TextField
from java.com.codename1.ui.layouts import BoxLayout, FlowLayout

from skirmish import appconfig
from skirmish.net import session
from skirmish.ui import cardart, nav, ui


def show():
    from skirmish.ui import battleform, registerform, settingsform
    f = ui.form("", "signin")
    f.setLayout(BoxLayout.yCenter())
    f.getToolbar().hideToolbar()
    col = ui.column()
    col.add(heroes())
    col.add(ui.label("SKIRMISH", "Logo"))
    col.add(ui.label("Deploy. Defend. Destroy.", "Tagline"))
    email = field("Email", TextField.EMAILADDR, "email")
    password = field("Password", TextField.PASSWORD, "password")

    def signIn(e):
        session.signIn(email.getText().strip(), password.getText(), lambda: ui.later(nav.signedIn), ui.failed)

    # Fields and both buttons share one panel, so they share one width.
    col.add(ui.panel(email, password,
                     ui.wood("Sign in", "signInButton", signIn),
                     ui.stone("Create an account", "registerButton", lambda e: registerform.show())))
    col.add(ui.button("Practice without an account", "LinkButton", "practiceButton",
                      lambda e: battleform.practice()))
    if appconfig.serverSwitchable():
        col.add(ui.button("Server: " + appconfig.serverUrl(), "LinkButton", "serverButton",
                          lambda e: settingsform.chooseServer()))
    safe = ui.centeredColumn(col)
    safe.setSafeArea(True)
    f.add(safe)
    f.show()


def heroes():
    """Three of the game's heroes, the middle one in front: the first thing a
    new player sees is who they will fight with."""
    h = CN.convertToPixels(26)
    left = Label(cardart.hero("barbarian", h * 4 // 5), "SignInHero")
    mid = Label(cardart.hero("knight", h), "SignInHero")
    right = Label(cardart.hero("mage", h * 4 // 5), "SignInHero")
    c = Container(FlowLayout(Component.CENTER, Component.BOTTOM))
    c.add(left).add(mid).add(right)
    c.setName("heroes")
    return c


def field(hint, constraint, name):
    t = TextField("", hint, 20, constraint)
    t.setUIID("GameField")
    t.setName(name)
    return t
