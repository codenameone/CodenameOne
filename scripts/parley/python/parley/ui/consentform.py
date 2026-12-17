"""Asking, once on a device, whether usage statistics may be counted."""
from java.com.codename1.ui import Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout

from parley import telemetry
from parley.ui import ui


def show(then):
    form = ui.form("Usage statistics", "Consent")
    page = ui.page()
    banner = ui.banner(FontImage.MATERIAL_INSIGHTS, "Help improve Parley",
                       "Parley can count which screens are opened and which features are used, "
                       "so that we can see what works and fix what does not.", "PlBannerIcon")
    # The page has its own top padding, and the banner's on top of it pushed
    # the last line of the promise below under the answers.
    banner.getAllStyles().setPaddingTop(0)
    page.add(banner)
    page.add(ui.row(FontImage.MATERIAL_VISIBILITY_OFF, "No personal details",
                    "Never your name, e-mail, phone number, places or card details", None))
    # The two answers stay in view however much there is to read.
    answers = Container(BoxLayout.y())
    answers.setUIID("PlPage")
    answers.setSafeArea(True)
    answers.add(ui.primary("Share usage statistics", "consentYes", lambda e: _answer(True, then)))
    answers.add(ui.secondary("Not now", "consentNo", lambda e: _answer(False, then)))
    answers.add(ui.text("Turn it on or off at any time in Settings", "PlMuted"))
    form.add(BorderLayout.SOUTH, answers)
    form.add(BorderLayout.CENTER, page)
    form.show()


def _answer(yes, then):
    telemetry.allow(yes)
    then()
