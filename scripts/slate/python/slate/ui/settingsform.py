"""Settings: the account, and everything about the app a person may want their
own way.

Every control here reads and writes ``prefs`` and nothing else, so this screen
does not know where a setting is kept: ``prefs`` keeps it on the device, and
``net.account`` hears of the change and keeps it with the account. The three
under Appearance change what is already on screen -- the language, light or
dark, miles or kilometres -- and take effect at once: the look and the words
are applied, and the screens are built again in them, this one included."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage, Label, TextArea
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.slate.api import AccountClosureDto, PasswordChangeDto

from slate import appconfig, prefs, telemetry
from slate.net import api, session
from slate.ui import lang, look, ui


def show(previous):
    from slate.pay import walletform
    from slate.ui import nav, profileform, serverform, verifyphoneform
    f = ui.form("Settings", "Settings")
    ui.back(f, previous)
    user = session.user()
    page = ui.page()
    page.add(ui.person(user.displayName(), user.username(), None))
    ui.section(page, "Account")
    acct = group()
    acct.add(ui.tap(ui.row(FontImage.MATERIAL_PERSON, "Profile", "Your name", chevron()), "profile",
                    lambda e: profileform.show(f, lambda: show(previous))))
    acct.add(ui.row(FontImage.MATERIAL_PHONE, user.phone(),
                    None if user.phoneVerified() else "Needed for text reminders",
                    ui.badge("Verified", "SvBadgeGood") if user.phoneVerified()
                    else ui.link("Verify", "verify", lambda e: verifyphoneform.show(lambda: show(previous)))))
    acct.add(ui.tap(ui.row(FontImage.MATERIAL_LOCK, "Password", "Change the password you sign in with",
                           chevron()), "password", lambda e: _password(f)))
    page.add(acct)
    ui.section(page, "Payment")
    pay = group()
    pay.add(ui.tap(ui.row(FontImage.MATERIAL_ACCOUNT_BALANCE_WALLET, "Wallet",
                          "Your cards, and which of them pays by default", chevron()), "wallet",
                   lambda e: walletform.show(f)))
    page.add(pay)
    ui.section(page, "Notifications")
    notify = group()
    notify.add(ui.row(FontImage.MATERIAL_ALARM, "Appointment reminders",
                      "Ahead of every appointment you booked",
                      ui.toggle("notifyBookings", prefs.notifyBookings(), prefs.setNotifyBookings)))
    notify.add(ui.row(FontImage.MATERIAL_RECEIPT, "Receipts", "After every payment",
                      ui.toggle("notifyReceipts", prefs.notifyReceipts(), prefs.setNotifyReceipts)))
    notify.add(ui.row(FontImage.MATERIAL_LOCAL_OFFER, "Offers", "Challenges, offers and news",
                      ui.toggle("notifyPromotions", prefs.notifyPromotions(), prefs.setNotifyPromotions)))
    page.add(notify)
    ui.section(page, "Appearance")
    lk = group()
    lk.add(ui.label("Language", "SvLabel"))
    speaking = lang.current()
    for code in lang.CODES:
        tick = Label("", "SvRowIcon")
        if code == speaking:
            ui.icon(tick, FontImage.MATERIAL_CHECK, 3.4)
        row = Container(BorderLayout())
        row.setUIID("SvRow")
        # A language is called what its speakers call it, whatever language the
        # rest of the screen is in.
        row.add(BorderLayout.CENTER, ui.plain(lang.name(code), "SvRowTitle"))
        row.add(BorderLayout.EAST, tick)

        def chosen(e, code=code):
            other = code != lang.current()
            prefs.setLanguage(code)
            if other:
                telemetry.languageChanged(code)
            _again(previous)

        lk.add(ui.tap(row, "language-" + code, chosen))
    lk.add(ui.label("Theme", "SvLabel"))

    def themed(value):
        if value != prefs.theme():
            prefs.setTheme(value)
            telemetry.themeChanged(value)
        _again(previous)

    lk.add(ui.choice("theme", ["System", "Light", "Dark"], [prefs.THEME_SYSTEM, prefs.THEME_LIGHT, prefs.THEME_DARK],
                     prefs.theme(), themed))
    lk.add(ui.label("Distances", "SvLabel"))

    def measured(value):
        prefs.setUnits(value)
        _again(previous)

    lk.add(ui.choice("units", ["Kilometres", "Miles"], [prefs.UNITS_KM, prefs.UNITS_MILES], prefs.units(), measured))
    page.add(lk)
    ui.section(page, "Privacy")
    safe = group()
    # Kept on this device and not with the account: it is this installation
    # that reports or does not.
    safe.add(ui.row(FontImage.MATERIAL_INSIGHTS, "Usage statistics",
                    "Share which screens and features are used. Never your name, places or payment details.",
                    ui.toggle("usageStatistics", telemetry.allowed(), telemetry.allow)))
    page.add(safe)
    ui.section(page, "About")
    about = group()
    about.add(ui.row(FontImage.MATERIAL_INFO, "Slate", "A sample booking app built with Codename One", None))
    about.add(ui.tap(ui.row(FontImage.MATERIAL_DESCRIPTION, "Terms of service", None, chevron()), "terms",
                     lambda e: _legal(f, "Terms of service",
                                      "Slate is a sample. No real appointments are made and no money "
                                      "changes hands: deposits are simulated.", None)))
    about.add(ui.tap(ui.row(FontImage.MATERIAL_POLICY, "Privacy policy", None, chevron()), "privacy",
                     lambda e: _legal(f, "Privacy policy",
                                      "Your bookings and settings are kept with your account on the "
                                      "server you signed in to. A provider's connected calendars are read "
                                      "for busy times only: no titles, places or guests leave the phone.",
                                      "With usage statistics turned on, the app also counts which screens "
                                      "are opened and which features are used, and reports that to "
                                      "Codename One's analytics service under a made-up id for this "
                                      "device. Your name, e-mail, phone number, places and card details "
                                      "are never part of it, and turning it off in Settings stops it.")))
    if appconfig.serverSwitchable():
        about.add(ui.tap(ui.row(FontImage.MATERIAL_DNS, "Server address", None, chevron()), "server",
                          lambda e: serverform.show(f)))
    page.add(about)
    page.add(ui.secondary("Sign out", "signOut", lambda e: nav.signOut()))
    page.add(ui.link("Delete my account", "deleteAccount", lambda e: _delete(f)))
    f.add(BorderLayout.CENTER, page)
    f.show()


def _again(previous):
    """Applies the look and the language, and shows everything again in them.

    A screen that is already built keeps the words and colours it was built
    with, so the mode's first screen is built anew to go back to, and this one
    over it."""
    from slate.ui import nav
    look.apply()
    lang.apply()
    home = nav.build()
    show(previous if home is None else home)


def group():
    g = Container(BoxLayout.y())
    g.setUIID("SvGroup")
    return g


def chevron():
    """The mark at the end of a row that leads somewhere."""
    c = Label("", "SvRowIcon")
    ui.icon(c, FontImage.MATERIAL_CHEVRON_RIGHT, 3.4)
    return c


def _password(previous):
    """Changing the password. The server wants the current one as well as the
    new: being signed in is what a borrowed phone is, too."""
    f = ui.form("Password", "Password")
    ui.back(f, previous)
    page = ui.page()
    current = ui.field(page, "Current password", "current", "", TextArea.PASSWORD)
    replacement = ui.field(page, "New password", "replacement", "At least 8 characters", TextArea.PASSWORD)
    again = ui.field(page, "New password, again", "again", "", TextArea.PASSWORD)
    error = ui.text("", "SvError")
    error.setName("error")
    save = ui.primary("Change password", "submit", None)

    def changed(user):
        ui.say("Your password was changed")
        previous.showBack()

    def refused(status, message):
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
        api.account().changePassword(change, Net.to(changed, refused))

    save.addActionListener(submit)
    page.add(error).add(save)
    f.add(BorderLayout.CENTER, page)
    f.show()


def _delete(previous):
    """Closing the account, which cannot be taken back, so it is its own screen
    that says what goes and has one red button."""
    from slate.ui import nav
    f = ui.form("Delete account", "DeleteAccount")
    ui.back(f, previous)
    page = ui.page()
    page.add(ui.banner(FontImage.MATERIAL_DELETE_FOREVER, "Delete your account?",
                       "Your sign-in, your profile, your saved cards and your settings are removed "
                       "for good. Appointments you kept stay in the business's records, under the email "
                       "address you signed in with.", "SvBannerIconBad"))
    # Asked for again, as changing the password asks: being signed in is what a
    # borrowed phone is, too, and the server refuses without it.
    password = ui.field(page, "Current password", "password", "", TextArea.PASSWORD)
    error = ui.text("", "SvError")
    error.setName("error")
    page.add(error)
    go = ui.danger("Delete my account", "confirmDelete", None)

    def refused(status, message):
        go.setEnabled(True)
        error.setText(message)
        ui.refresh(f)

    def submit(e):
        go.setEnabled(False)
        closure = AccountClosureDto(password.getText())
        api.account().deleteAccount(closure, Net.to(lambda gone: nav.deleted(), refused))

    go.addActionListener(submit)
    page.add(go)
    page.add(ui.link("Keep my account", "keep", lambda e: previous.showBack()))
    f.add(BorderLayout.CENTER, page)
    f.show()


def _legal(previous, title, words, more):
    f = ui.form(title, "Legal")
    ui.back(f, previous)
    page = ui.page()
    page.add(ui.text(words, "SvText"))
    if more is not None:
        page.add(ui.text(more, "SvText"))
    f.add(BorderLayout.CENTER, page)
    f.show()
