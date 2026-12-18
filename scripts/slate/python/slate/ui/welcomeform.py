"""What a signed-out user sees."""
from java.com.codename1.ui import Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout

from slate import appconfig
from slate.ui import ui


def _feature(glyph, words):
    row = Container(BorderLayout(), "SvWelcomeFeature")
    icon = Label("", "SvWelcomeFeatureIcon")
    ui.icon(icon, glyph, 3.6)
    row.add(BorderLayout.WEST, icon)
    row.add(BorderLayout.CENTER, ui.text(words, "SvWelcomeFeatureText"))
    return row


def show():
    from slate.ui import registerform, serverform, signinform
    f = ui.form("", "Welcome")
    f.getContentPane().setUIID("SvWelcome")
    f.getToolbar().hideToolbar()
    hero = Container(BoxLayout.y())
    hero.setUIID("SvWelcome")
    hero.setSafeArea(True)
    mark = Container(BorderLayout(), "SvInkRow")
    icon = Label("", "SvWelcomeIcon")
    ui.icon(icon, FontImage.MATERIAL_EVENT_AVAILABLE, 7.0)
    mark.add(BorderLayout.WEST, icon)
    hero.add(mark)
    hero.add(ui.label("Slate", "SvWelcomeTitle"))
    hero.add(ui.text("Book the people you rely on.", "SvWelcomeTag"))
    hero.add(_feature(FontImage.MATERIAL_EVENT_AVAILABLE,
                      "See every free time, and only the times that are really free"))
    hero.add(_feature(FontImage.MATERIAL_SYNC, "Checked against your own calendar before you pick"))
    hero.add(_feature(FontImage.MATERIAL_NOTIFICATIONS,
                      "In your calendar, with a reminder, the moment it is booked"))
    actions = ui.page()
    actions.setScrollableY(False)
    actions.setUIID("SvWelcomeActions")
    actions.setSafeArea(True)
    actions.add(ui.primary("Sign in", "signIn", lambda e: signinform.show(f)))
    actions.add(ui.secondary("Create an account", "register", lambda e: registerform.show(f)))
    if appconfig.serverSwitchable():
        actions.add(ui.link("Server address", "server", lambda e: serverform.show(f)))
    f.add(BorderLayout.CENTER, hero)
    f.add(BorderLayout.SOUTH, actions)
    f.show()
