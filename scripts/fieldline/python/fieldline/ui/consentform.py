"""Asks, once on a device, whether the app may report how it is used.

It is shown after the first sign-in and before anything is counted, and it
has no way out but an answer: nothing is reported while there is none, so
leaving the question open would be a no that is asked again at every start.
Either answer can be changed in Settings, which is said here.
"""
from java.com.codename1.ui import Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout

from fieldline import telemetry
from fieldline.ui import ui


def show(then):
    """``then`` is where to go once there is an answer."""
    f = ui.form("Usage statistics", "Consent")
    p = ui.page()
    banner = ui.banner(FontImage.MATERIAL_INSIGHTS, "Help improve Fieldline",
                       "Fieldline can count which screens are opened and which features are used, "
                       "so that we can see what works and fix what does not.", "WlBannerIcon")
    # The page has its own top padding, and the banner's on top of it pushed
    # the last line of the promise below under the answers.
    banner.getAllStyles().setPaddingTop(0)
    p.add(banner)
    p.add(ui.row(FontImage.MATERIAL_VISIBILITY_OFF, "No personal details",
                 "Never your name, e-mail, phone number, places or card details", None))
    # The two answers stay in view however much there is to read.
    answers = Container(BoxLayout.y())
    answers.setUIID("WlPage")
    answers.setSafeArea(True)
    answers.add(ui.primary("Share usage statistics", "consentYes", lambda e: _answer(True, then)))
    answers.add(ui.secondary("Not now", "consentNo", lambda e: _answer(False, then)))
    answers.add(ui.text("Turn it on or off at any time in Settings", "WlMuted"))
    f.add(BorderLayout.SOUTH, answers)
    f.add(BorderLayout.CENTER, p)
    f.show()


def _answer(yes, then):
    telemetry.allow(yes)
    then()
