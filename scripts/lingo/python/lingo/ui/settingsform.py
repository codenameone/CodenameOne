"""Settings: the account, and everything about the app a person may want
their own way.

Every control here reads and writes ``prefs`` and nothing else, so this
screen does not know where a setting is kept: ``prefs`` keeps it on the
device, and ``net.account`` hears of the change and keeps it with the
account. The language and the theme change what is already on screen and take
effect at once: the look and the words are applied, and the screens are built
again in them, this one included."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage, Label, TextArea
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.lingo.api import AccountClosureDto, PasswordChangeDto

from lingo import appconfig, prefs, telemetry
from lingo.net import api, session
from lingo.ui import lang, look, nav, profileform, serverform, ui


def show(previous):
    f = ui.form("Settings", "Settings")
    ui.back(f, previous)
    user = session.user()
    page = ui.page()
    page.add(ui.person(user.displayName(), user.username(), None))
    ui.section(page, "Account")
    acct = group()
    acct.add(ui.tap(ui.row(FontImage.MATERIAL_PERSON, "Profile", "Your name and mobile number", chevron()),
                    "profile", lambda e: profileform.show(f, lambda: show(previous))))
    acct.add(ui.tap(ui.row(FontImage.MATERIAL_LOCK, "Password", "Change the password you sign in with",
                           chevron()), "password", lambda e: _password(f)))
    page.add(acct)
    if user.learner():
        ui.section(page, "Learning")
        work = group()
        work.add(ui.row(FontImage.MATERIAL_WIFI, "Wait for Wi-Fi",
                        "The on-device language model is large; wait for Wi-Fi to fetch it",
                        ui.toggle("wifiOnlyModel", prefs.wifiOnlyModel(), prefs.setWifiOnlyModel)))
        work.add(ui.row(FontImage.MATERIAL_CLOUD, "Cloud tutor",
                        "When this phone cannot run the tutor, ask the server's AI instead",
                        ui.toggle("cloudTutor", prefs.cloudTutor(), prefs.setCloudTutor)))
        page.add(work)
    ui.section(page, "Notifications")
    notify = group()
    notify.add(ui.row(FontImage.MATERIAL_ALARM, "Practice reminder", "A nudge when today's goal is not done yet",
                      ui.toggle("notifyReminders", prefs.notifyReminders(), prefs.setNotifyReminders)))
    notify.add(ui.row(FontImage.MATERIAL_SENSORS, "Live classes", "A class you booked is starting",
                      ui.toggle("notifyLive", prefs.notifyLive(), prefs.setNotifyLive)))
    page.add(notify)
    ui.section(page, "Appearance")
    looks = group()
    looks.add(ui.label("Language", "LnLabel"))
    speaking = lang.current()
    for code in lang.CODES:
        tick = Label("", "LnRowIcon")
        if code == speaking:
            ui.icon(tick, FontImage.MATERIAL_CHECK, 3.4)
        row = Container(BorderLayout())
        row.setUIID("LnRow")
        # A language is called what its speakers call it, whatever language
        # the rest of the screen is in.
        row.add(BorderLayout.CENTER, ui.plain(lang.name(code), "LnRowTitle"))
        row.add(BorderLayout.EAST, tick)
        looks.add(ui.tap(row, "language-" + code, _languagePicker(code, previous)))
    looks.add(ui.label("Theme", "LnLabel"))

    def themed(value):
        if value != prefs.theme():
            prefs.setTheme(value)
            telemetry.themeChanged(value)
        _again(previous)

    looks.add(ui.choice("theme", ["System", "Light", "Dark"],
                        [prefs.THEME_SYSTEM, prefs.THEME_LIGHT, prefs.THEME_DARK], prefs.theme(), themed))
    page.add(looks)
    ui.section(page, "Privacy")
    safe = group()
    # Kept on this device and not with the account: it is this installation
    # that reports or does not.
    safe.add(ui.row(FontImage.MATERIAL_INSIGHTS, "Usage statistics",
                    "Share which screens and features are used. Never your name, voice or "
                    "what you say.",
                    ui.toggle("usageStatistics", telemetry.allowed(), telemetry.allow)))
    page.add(safe)
    ui.section(page, "About")
    about = group()
    about.add(ui.row(FontImage.MATERIAL_INFO, "Lingo", "A sample learning app built with Codename One", None))
    about.add(ui.tap(ui.row(FontImage.MATERIAL_DESCRIPTION, "Terms of service", None, chevron()), "terms",
                     lambda e: _legal(f, "Terms of service",
                                      "Lingo is a sample. Payments are simulated and certificates are "
                                      "signed with a demonstration key.", None)))
    about.add(ui.tap(ui.row(FontImage.MATERIAL_POLICY, "Privacy policy", None, chevron()), "privacy",
                     lambda e: _legal(f, "Privacy policy",
                                      "Speech recognition and the AI tutor run on this phone. What you "
                                      "say leaves it only if you turn on the cloud tutor. Your progress "
                                      "and settings are kept with your account on the server you signed "
                                      "in to.",
                                      "With usage statistics turned on, the app also counts which screens "
                                      "are opened and which features are used, and reports that to "
                                      "Codename One's analytics service under a made-up id for this "
                                      "device. Your name, e-mail, phone number, voice and conversations "
                                      "are never part of it, and turning it off in Settings stops it.")))
    if appconfig.serverSwitchable():
        about.add(ui.tap(ui.row(FontImage.MATERIAL_DNS, "Server address", None, chevron()), "server",
                         lambda e: serverform.show(f)))
    page.add(about)
    page.add(ui.secondary("Sign out", "signOut", lambda e: nav.signOut()))
    page.add(ui.link("Delete my account", "deleteAccount", lambda e: _delete(f)))
    f.add(BorderLayout.CENTER, page)
    f.show()


def _languagePicker(code, previous):
    def picked(e):
        other = code != lang.current()
        prefs.setLanguage(code)
        if other:
            telemetry.languageChanged(code)
        _again(previous)

    return picked


def _again(previous):
    """Applies the look and the language, and shows everything again in them.
    A screen already built keeps the words and colours it was built with, so
    the mode's first screen is built anew to go back to, and this one over it."""
    look.apply()
    lang.apply()
    home = nav.build()
    show(previous if home is None else home)


def group():
    g = Container(BoxLayout.y())
    g.setUIID("LnGroup")
    return g


def chevron():
    """The mark at the end of a row that leads somewhere."""
    c = Label("", "LnRowIcon")
    ui.icon(c, FontImage.MATERIAL_CHEVRON_RIGHT, 3.4)
    return c


def _password(previous):
    # Changing the password. The server wants the current one as well as the
    # new: being signed in is what a borrowed phone is, too.
    f = ui.form("Password", "Password")
    ui.back(f, previous)
    page = ui.page()
    current = ui.field(page, "Current password", "current", "", TextArea.PASSWORD)
    replacement = ui.field(page, "New password", "replacement", "At least 8 characters", TextArea.PASSWORD)
    again = ui.field(page, "New password, again", "again", "", TextArea.PASSWORD)
    error = ui.text("", "LnError")
    error.setName("error")
    save = ui.primary("Change password", "submit", None)

    def changed(user):
        ui.say("Your password was changed")
        previous.showBack()

    def failed(status, message):
        save.setEnabled(True)
        error.setText(message)
        ui.refresh(f)

    def submit(e):
        if replacement.getText() != again.getText():
            error.setText(lang.tr("The two new passwords are not the same."))
            ui.refresh(f)
            return
        change = PasswordChangeDto(current.getText(), replacement.getText())
        save.setEnabled(False)
        error.setText("")
        api.account().changePassword(change, Net.to(changed, failed))

    save.addActionListener(submit)
    page.add(error).add(save)
    f.add(BorderLayout.CENTER, page)
    f.show()


def _delete(previous):
    # Closing the account, which cannot be taken back, so it is its own
    # screen that says what goes and has one red button.
    f = ui.form("Delete account", "DeleteAccount")
    ui.back(f, previous)
    page = ui.page()
    page.add(ui.banner(FontImage.MATERIAL_DELETE_FOREVER, "Delete your account?",
                       "Your sign-in, profile, progress and settings are removed for good. "
                       "Certificates already issued can still be verified.", "LnBannerIconBad"))
    # Asked for again, as changing the password asks.
    password = ui.field(page, "Current password", "password", "", TextArea.PASSWORD)
    error = ui.text("", "LnError")
    error.setName("error")
    page.add(error)
    go = ui.danger("Delete my account", "confirmDelete", None)

    def failed(status, message):
        go.setEnabled(True)
        error.setText(message)
        ui.refresh(f)

    def submit(e):
        go.setEnabled(False)
        closure = AccountClosureDto(password.getText())
        api.account().deleteAccount(closure, Net.to(lambda gone: nav.deleted(), failed))

    go.addActionListener(submit)
    page.add(go)
    page.add(ui.link("Keep my account", "keep", lambda e: previous.showBack()))
    f.add(BorderLayout.CENTER, page)
    f.show()


def _legal(previous, title, text, more):
    f = ui.form(title, "Legal")
    ui.back(f, previous)
    page = ui.page()
    page.add(ui.text(text, "LnText"))
    if more is not None:
        page.add(ui.text(more, "LnText"))
    f.add(BorderLayout.CENTER, page)
    f.show()
