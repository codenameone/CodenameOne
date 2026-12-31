"""Settings: the account, and everything about the app a person may want
their own way.

Every control here reads and writes prefs and nothing else, so this screen
does not know where a setting is kept: prefs keeps it on the device, and
net.account hears of the change and keeps it with the account. The ones under
Appearance change what is already on screen -- the language, light or dark --
and take effect at once: the look and the words are applied, and the screens
are built again in them, this one included.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage, Label, TextArea
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.fieldline.api import AccountClosureDto, PasswordChangeDto

from fieldline import appconfig, prefs, telemetry
from fieldline.net import api, session
from fieldline.ui import lang, look, ui


def show(previous):
    from fieldline.ui import nav, profileform, serverform
    from fieldline.field import availabilityform, calendarsync, timeoffform
    f = ui.form("Settings", "Settings")
    ui.back(f, previous)
    user = session.user()
    p = ui.page()

    p.add(ui.person(user.displayName(), user.username(), None))

    ui.section(p, "Account")
    acct = group()
    acct.add(ui.tap(ui.row(FontImage.MATERIAL_PERSON, "Profile", "Your name and mobile number", chevron()),
                    "profile", lambda e: profileform.show(f, lambda: show(previous))))
    acct.add(ui.tap(ui.row(FontImage.MATERIAL_LOCK, "Password", "Change the password you sign in with",
                           chevron()), "password", lambda e: _password(f)))
    p.add(acct)

    if user.technician():
        ui.section(p, "My schedule")
        work = group()
        work.add(ui.tap(ui.row(FontImage.MATERIAL_SCHEDULE, "Working hours",
                               "The days and hours the planner may give you jobs", chevron()),
                        "availability", lambda e: availabilityform.show(f)))
        work.add(ui.tap(ui.row(FontImage.MATERIAL_BEACH_ACCESS, "Time off",
                               "Ask for days away; your jobs are covered for you", chevron()),
                        "timeOff", lambda e: timeoffform.show(f)))

        def calendar(on):
            prefs.setCalendarSync(on)
            if on:
                calendarsync.request()

        work.add(ui.row(FontImage.MATERIAL_EVENT, "Add jobs to my calendar",
                        "Your planned jobs appear in the phone's calendar",
                        ui.toggle("calendarSync", prefs.calendarSync(), calendar)))
        work.add(ui.row(FontImage.MATERIAL_AUTO_AWESOME, "AI diagnosis",
                        "Photos you take are looked at by the assistant",
                        ui.toggle("aiAssist", prefs.aiAssist(), prefs.setAiAssist)))
        p.add(work)

    ui.section(p, "Notifications")
    notify = group()
    notify.add(ui.row(FontImage.MATERIAL_ASSIGNMENT, "New assignments", "A job is added to your day",
                      ui.toggle("notifyAssignments", prefs.notifyAssignments(), prefs.setNotifyAssignments)))
    notify.add(ui.row(FontImage.MATERIAL_UPDATE, "Schedule changes",
                      "The plan was re-optimized and your day moved",
                      ui.toggle("notifyScheduleChanges", prefs.notifyScheduleChanges(),
                                prefs.setNotifyScheduleChanges)))
    p.add(notify)

    ui.section(p, "Appearance")
    looks = group()
    looks.add(ui.label("Language", "WlLabel"))
    speaking = lang.current()
    for code in lang.CODES:
        tick = Label("", "WlRowIcon")
        if code == speaking:
            ui.icon(tick, FontImage.MATERIAL_CHECK, 3.4)
        row = Container(BorderLayout())
        row.setUIID("WlRow")
        # A language is called what its speakers call it, whatever language
        # the rest of the screen is in.
        row.add(BorderLayout.CENTER, ui.plain(lang.name(code), "WlRowTitle"))
        row.add(BorderLayout.EAST, tick)

        def chosen(e, code=code):
            other = code != lang.current()
            prefs.setLanguage(code)
            if other:
                telemetry.languageChanged(code)
            _again(previous)

        looks.add(ui.tap(row, "language-" + code, chosen))
    looks.add(ui.label("Theme", "WlLabel"))

    def theme(value):
        if value != prefs.theme():
            prefs.setTheme(value)
            telemetry.themeChanged(value)
        _again(previous)

    looks.add(ui.choice("theme", ["System", "Light", "Dark"],
                        [prefs.THEME_SYSTEM, prefs.THEME_LIGHT, prefs.THEME_DARK], prefs.theme(), theme))
    p.add(looks)

    ui.section(p, "Privacy")
    safe = group()
    # Kept on this device and not with the account: it is this installation
    # that reports or does not.
    safe.add(ui.row(FontImage.MATERIAL_INSIGHTS, "Usage statistics",
                    "Share which screens and features are used. Never your name, places or customer details.",
                    ui.toggle("usageStatistics", telemetry.allowed(), telemetry.allow)))
    p.add(safe)

    ui.section(p, "About")
    about = group()
    about.add(ui.row(FontImage.MATERIAL_INFO, "Fieldline", "A sample field service app built with Codename One",
                     None))
    about.add(ui.tap(ui.row(FontImage.MATERIAL_DESCRIPTION, "Terms of service", None, chevron()), "terms",
                     lambda e: _legal(f, "Terms of service",
                                      "Fieldline is a sample. No real technicians are dispatched and no "
                                      "real customer signs anything.", None)))
    about.add(ui.tap(ui.row(FontImage.MATERIAL_POLICY, "Privacy policy", None, chevron()), "privacy",
                     lambda e: _legal(f, "Privacy policy",
                                      "Your position is sent to the server you signed in to while you "
                                      "are working a day, and to nobody else. Your settings are kept with "
                                      "your account on that server.",
                                      "With usage statistics turned on, the app also counts which screens "
                                      "are opened and which features are used, and reports that to "
                                      "Codename One's analytics service under a made-up id for this "
                                      "device. Your name, e-mail, phone number, photos and signatures "
                                      "are never part of it, and turning it off in Settings stops it.")))
    if appconfig.serverSwitchable():
        about.add(ui.tap(ui.row(FontImage.MATERIAL_DNS, "Server address", None, chevron()), "server",
                         lambda e: serverform.show(f)))
    p.add(about)

    p.add(ui.secondary("Sign out", "signOut", lambda e: nav.signOut()))
    p.add(ui.link("Delete my account", "deleteAccount", lambda e: _delete(f)))
    f.add(BorderLayout.CENTER, p)
    f.show()


def _again(previous):
    # Applies the look and the language, and shows everything again in them.
    # A screen that is already built keeps the words and colours it was built
    # with, so the mode's first screen is built anew to go back to, and this
    # one over it.
    from fieldline.ui import nav
    look.apply()
    lang.apply()
    home = nav.build()
    show(previous if home is None else home)


def group():
    g = Container(BoxLayout.y())
    g.setUIID("WlGroup")
    return g


def chevron():
    """The mark at the end of a row that leads somewhere."""
    c = Label("", "WlRowIcon")
    ui.icon(c, FontImage.MATERIAL_CHEVRON_RIGHT, 3.4)
    return c


def _password(previous):
    # Changing the password. The server wants the current one as well as the
    # new: being signed in is what a borrowed phone is, too.
    f = ui.form("Password", "Password")
    ui.back(f, previous)
    p = ui.page()
    current = ui.field(p, "Current password", "current", "", TextArea.PASSWORD)
    replacement = ui.field(p, "New password", "replacement", "At least 8 characters", TextArea.PASSWORD)
    again = ui.field(p, "New password, again", "again", "", TextArea.PASSWORD)
    error = ui.text("", "WlError")
    error.setName("error")
    save = ui.primary("Change password", "submit", None)

    def failed(status, message):
        save.setEnabled(True)
        error.setText(message)
        ui.refresh(f)

    def changed(user):
        ui.say("Your password was changed")
        previous.showBack()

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
    p.add(error).add(save)
    f.add(BorderLayout.CENTER, p)
    f.show()


def _delete(previous):
    # Closing the account, which cannot be taken back, so it is its own screen
    # that says what goes and has one red button.
    from fieldline.ui import nav
    f = ui.form("Delete account", "DeleteAccount")
    ui.back(f, previous)
    p = ui.page()
    p.add(ui.banner(FontImage.MATERIAL_DELETE_FOREVER, "Delete your account?",
                    "Your sign-in, your profile and your settings are removed for good. Jobs "
                    "you signed off stay in the service's records.", "WlBannerIconBad"))
    # Asked for again, as changing the password asks: the server refuses
    # without it.
    password = ui.field(p, "Current password", "password", "", TextArea.PASSWORD)
    error = ui.text("", "WlError")
    error.setName("error")
    p.add(error)
    go = ui.danger("Delete my account", "confirmDelete", None)

    def failed(status, message):
        go.setEnabled(True)
        error.setText(message)
        ui.refresh(f)

    def submit(e):
        go.setEnabled(False)
        closure = AccountClosureDto(password.getText())
        deleted = nav.deleting()
        api.account().deleteAccount(closure, Net.to(lambda gone: deleted(), failed))

    go.addActionListener(submit)
    p.add(go)
    p.add(ui.link("Keep my account", "keep", lambda e: previous.showBack()))
    f.add(BorderLayout.CENTER, p)
    f.show()


def _legal(previous, title, words, more):
    f = ui.form(title, "Legal")
    ui.back(f, previous)
    p = ui.page()
    p.add(ui.text(words, "WlText"))
    if more is not None:
        p.add(ui.text(more, "WlText"))
    f.add(BorderLayout.CENTER, p)
    f.show()
