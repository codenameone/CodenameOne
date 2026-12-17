"""What a signed-out user sees."""
from java.com.codename1.ui import Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout

from lingo import appconfig
from lingo.ui import ui


def _feature(glyph, text):
    row = Container(BorderLayout(), "LnHeroFeature")
    icon = Label("", "LnHeroFeatureIcon")
    ui.icon(icon, glyph, 3.6)
    row.add(BorderLayout.WEST, icon)
    row.add(BorderLayout.CENTER, ui.text(text, "LnHeroText"))
    return row


def show():
    from lingo.ui import registerform, serverform, signinform
    f = ui.form("", "Welcome")
    f.getToolbar().hideToolbar()
    hero = Container(BoxLayout.y())
    hero.setUIID("LnHero")
    hero.setSafeArea(True)
    icon = Label("", "LnHeroIcon")
    ui.icon(icon, FontImage.MATERIAL_TRANSLATE, 10.0)
    hero.add(icon)
    hero.add(ui.label("Lingo", "LnHeroTitle"))
    hero.add(ui.text("Speak a new language with an AI tutor that listens.", "LnHeroText"))
    # What the app does, in three lines, rather than a logo over an empty
    # field of colour.
    hero.add(_feature(FontImage.MATERIAL_RECORD_VOICE_OVER,
                      "Pronunciation scored word by word, on your phone"))
    hero.add(_feature(FontImage.MATERIAL_GROUPS, "Courses and live classes from real teachers"))
    hero.add(_feature(FontImage.MATERIAL_WORKSPACE_PREMIUM, "Signed certificates anyone can verify"))
    actions = ui.page()
    actions.setScrollableY(False)
    actions.add(ui.primary("Sign in", "signIn", lambda e: signinform.show(f)))
    actions.add(ui.secondary("Create an account", "register", lambda e: registerform.show(f)))
    if appconfig.serverSwitchable():
        actions.add(ui.link("Server address", "server", lambda e: serverform.show(f)))
    f.add(BorderLayout.CENTER, hero)
    f.add(BorderLayout.SOUTH, actions)
    f.show()
