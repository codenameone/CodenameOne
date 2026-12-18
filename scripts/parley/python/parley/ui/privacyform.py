"""Who sees what, and what this phone keeps to itself."""
from java.com.codename1.security import Biometrics
from java.com.codename1.ui import FontImage
from java.com.codename1.ui.layouts import BorderLayout

from parley import prefs, telemetry
from parley.ui import privacy, ui

TIMER_LABELS = ["Off", "5 min", "1 hour", "1 day", "1 week"]
TIMER_VALUES = ["0", "300", "3600", "86400", "604800"]


def show(previous):
    from parley.ui import settingsform
    form = ui.form("Privacy", "Privacy")
    ui.back(form, previous)
    page = ui.page()
    ui.section(page, "Who can see")
    see = settingsform.group()
    who = ["Everyone", "My contacts", "Nobody"]
    whoValues = [prefs.EVERYONE, prefs.CONTACTS, prefs.NOBODY]
    see.add(ui.label("Last seen and online", "PlLabel"))
    see.add(ui.choice("lastSeen", who, whoValues, prefs.lastSeen(), prefs.setLastSeen))
    see.add(ui.label("Profile photo", "PlLabel"))
    see.add(ui.choice("profilePhoto", who, whoValues, prefs.profilePhoto(), prefs.setProfilePhoto))
    page.add(see)
    ui.section(page, "Messages")
    messages = settingsform.group()
    messages.add(ui.row(FontImage.MATERIAL_DONE_ALL, "Read receipts",
                        "Off: nobody sees when you read, and you do not see when they do",
                        ui.toggle("readReceipts", prefs.readReceipts(), prefs.setReadReceipts)))
    messages.add(ui.row(FontImage.MATERIAL_KEYBOARD, "Typing indicator", "Show others when you are typing",
                        ui.toggle("typing", prefs.typingIndicators(), prefs.setTypingIndicators)))
    messages.add(ui.label("Default timer for new chats", "PlLabel"))

    def timerChosen(value):
        seconds = int(value)
        prefs.setDisappearingSeconds(seconds)
        telemetry.timerChanged(seconds)

    messages.add(ui.choice("defaultTimer", TIMER_LABELS, TIMER_VALUES, str(prefs.disappearingSeconds()),
                           timerChosen))
    messages.add(ui.text("Messages in a chat with a timer are deleted from every phone in it when the timer "
                         "runs out, and from the server if nobody fetched them.", "PlMuted"))
    page.add(messages)
    ui.section(page, "This phone")
    phone = settingsform.group()

    def secured(on):
        prefs.setScreenSecurity(on)
        privacy.shown()

    phone.add(ui.row(FontImage.MATERIAL_SCREEN_LOCK_PORTRAIT, "Screen security",
                     "Keep chats out of screenshots and the app switcher",
                     ui.toggle("screenSecurity", prefs.screenSecurity(), secured)))
    if Biometrics.getInstance().isSupported():
        phone.add(ui.row(FontImage.MATERIAL_FINGERPRINT, "App lock",
                         "Ask for your fingerprint, face or passcode to open Parley",
                         ui.toggle("appLock", prefs.appLock(), prefs.setAppLock)))
    page.add(phone)
    form.add(BorderLayout.CENTER, page)
    form.show()


def timer(seconds):
    """The words for a disappearing-message timer of ``seconds``."""
    for i, value in enumerate(TIMER_VALUES):
        if value == str(seconds):
            return TIMER_LABELS[i]
    return str(seconds) + " s"
