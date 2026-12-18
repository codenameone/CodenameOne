"""What a signed-out user sees."""
from java.com.codename1.ui import Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout

from plaza import appconfig
from plaza.ui import ui


def show():
    from plaza.ui import registerform, serverform, signinform
    f = ui.form("", "Welcome")
    f.getToolbar().hideToolbar()
    hero = Container(BoxLayout.y())
    hero.setUIID("PzHero")
    hero.setSafeArea(True)
    icon = Label("", "PzHeroIcon")
    ui.icon(icon, FontImage.MATERIAL_FORUM, 10.0)
    hero.add(icon)
    hero.add(ui.label("Plaza", "PzHeroTitle"))
    hero.add(ui.text("What your people are up to, in one place.", "PzHeroText"))
    actions = ui.page()
    actions.setScrollableY(False)
    actions.add(ui.primary("Sign in", "signIn", lambda e: signinform.show(f)))
    actions.add(ui.secondary("Create an account", "register", lambda e: registerform.show(f)))
    if appconfig.serverSwitchable():
        actions.add(ui.link("Server address", "server", lambda e: serverform.show(f)))
    f.add(BorderLayout.CENTER, hero)
    f.add(BorderLayout.SOUTH, actions)
    f.show()
