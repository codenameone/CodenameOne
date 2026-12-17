"""What a signed-out user sees."""
from java.com.codename1.ui import Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout

from fieldline import appconfig
from fieldline.ui import ui


def _feature(glyph, words):
    row = Container(BorderLayout(), "WlHeroFeature")
    icon = Label("", "WlHeroFeatureIcon")
    ui.icon(icon, glyph, 3.6)
    row.add(BorderLayout.WEST, icon)
    row.add(BorderLayout.CENTER, ui.text(words, "WlHeroText"))
    return row


def show():
    from fieldline.ui import registerform, serverform, signinform
    f = ui.form("", "Welcome")
    f.getToolbar().hideToolbar()

    hero = Container(BoxLayout.y())
    hero.setUIID("WlHero")
    hero.setSafeArea(True)
    icon = Label("", "WlHeroIcon")
    ui.icon(icon, FontImage.MATERIAL_HANDYMAN, 10.0)
    hero.add(icon)
    hero.add(ui.label("Fieldline", "WlHeroTitle"))
    hero.add(ui.text("The day planned around your crew, the job done right on site.", "WlHeroText"))
    # What the app does, said in three lines under the name.
    hero.add(_feature(FontImage.MATERIAL_ROUTE, "Your route, planned around skills, hours and travel"))
    hero.add(_feature(FontImage.MATERIAL_FACT_CHECK, "Checklists and photos the assistant can diagnose"))
    hero.add(_feature(FontImage.MATERIAL_VERIFIED, "Customer sign-off sealed so the report can be verified"))

    actions = ui.page()
    actions.setScrollableY(False)
    actions.add(ui.primary("Sign in", "signIn", lambda e: signinform.show(f)))
    actions.add(ui.secondary("Create an account", "register", lambda e: registerform.show(f)))
    if appconfig.serverSwitchable():
        actions.add(ui.link("Server address", "server", lambda e: serverform.show(f)))

    f.add(BorderLayout.CENTER, hero)
    f.add(BorderLayout.SOUTH, actions)
    f.show()
