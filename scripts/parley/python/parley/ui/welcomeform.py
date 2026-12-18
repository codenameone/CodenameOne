"""The first screen of a signed-out app."""
from java.com.codename1.ui import Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout

from parley import appconfig
from parley.ui import ui


def show():
    from parley.ui import registerform, serverform, signinform
    form = ui.form("", "Welcome")
    form.getToolbar().hideToolbar()
    hero = Container(BoxLayout.y())
    hero.setUIID("PlHero")
    hero.setSafeArea(True)
    icon = Label("", "PlHeroIcon")
    ui.icon(icon, FontImage.MATERIAL_FORUM, 10.0)
    hero.add(icon)
    hero.add(ui.label("Parley", "PlHeroTitle"))
    hero.add(ui.text("Private messages, groups and calls, end-to-end encrypted.", "PlHeroText"))
    actions = ui.page()
    actions.setScrollableY(False)
    actions.add(ui.primary("Sign in", "signIn", lambda e: signinform.show(form)))
    actions.add(ui.secondary("Create an account", "register", lambda e: registerform.show(form)))
    if appconfig.serverSwitchable():
        actions.add(ui.link("Server address", "server", lambda e: serverform.show(form)))
    form.add(BorderLayout.CENTER, hero)
    form.add(BorderLayout.SOUTH, actions)
    form.show()
