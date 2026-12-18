"""Settings: the account, and everything about the app a person may want their
own way.

Every control here reads and writes ``prefs`` and nothing else, so this screen
does not know where a setting is kept: ``prefs`` keeps it on the device, and
``net.account`` hears of the change and keeps it with the account. The two
under Appearance change what is already on screen -- the language, light or
dark -- and take effect at once: the look and the words
are applied, and the screens are built again in them, this one included."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage, Label, TextArea
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.plaza.api import AccountClosureDto, PasswordChangeDto

from plaza import appconfig, prefs, telemetry
from plaza.net import api, session
from plaza.ui import lang, look, ui


def show(previous):
    from plaza.ui import nav, profileform, serverform, verifyphoneform
    f = ui.form("Settings", "Settings")
    ui.back(f, previous)
    user = session.user()
    page = ui.page()
    page.add(ui.person(user.displayName(), user.username(), None))
    ui.section(page, "Account")
    acct = group()
    acct.add(ui.tap(ui.row(FontImage.MATERIAL_PERSON, "Profile", "Name, bio and website", chevron()), "profile",
                    lambda e: profileform.show(f, lambda: show(previous))))
    acct.add(ui.row(FontImage.MATERIAL_PHONE, user.phone(),
                    None if user.phoneVerified() else "Needed before you can post",
                    ui.badge("Verified", "PzBadgeGood") if user.phoneVerified()
                    else ui.link("Verify", "verify", lambda e: verifyphoneform.show(lambda: show(previous)))))
    acct.add(ui.tap(ui.row(FontImage.MATERIAL_LOCK, "Password", "Change the password you sign in with",
                           chevron()), "password", lambda e: _password(f)))
    page.add(acct)
    ui.section(page, "Notifications")
    notify = group()
    notify.add(ui.row(FontImage.MATERIAL_REPLY, "Replies", "Someone answers your post",
                      ui.toggle("notifyReplies", prefs.notifyReplies(), prefs.setNotifyReplies)))
    notify.add(ui.row(FontImage.MATERIAL_FAVORITE, "Reactions", "Someone reacts to your post",
                      ui.toggle("notifyReactions", prefs.notifyReactions(), prefs.setNotifyReactions)))
    notify.add(ui.row(FontImage.MATERIAL_PERSON_ADD, "New followers", "Someone starts following you",
                      ui.toggle("notifyFollows", prefs.notifyFollows(), prefs.setNotifyFollows)))
    notify.add(ui.row(FontImage.MATERIAL_ALTERNATE_EMAIL, "Mentions", "Someone mentions you",
                      ui.toggle("notifyMentions", prefs.notifyMentions(), prefs.setNotifyMentions)))
    page.add(notify)
    ui.section(page, "Appearance")
    lk = group()
    lk.add(ui.label("Language", "PzLabel"))
    speaking = lang.current()
    for code in lang.CODES:
        tick = Label("", "PzRowIcon")
        if code == speaking:
            ui.icon(tick, FontImage.MATERIAL_CHECK, 3.4)
        row = Container(BorderLayout())
        row.setUIID("PzRow")
        # A language is called what its speakers call it, whatever language the
        # rest of the screen is in.
        row.add(BorderLayout.CENTER, ui.plain(lang.name(code), "PzRowTitle"))
        row.add(BorderLayout.EAST, tick)

        def chosen(e, code=code):
            other = code != lang.current()
            prefs.setLanguage(code)
            if other:
                telemetry.languageChanged(code)
            _again(previous)

        lk.add(ui.tap(row, "language-" + code, chosen))
    lk.add(ui.label("Theme", "PzLabel"))

    def themed(value):
        if value != prefs.theme():
            prefs.setTheme(value)
            telemetry.themeChanged(value)
        _again(previous)

    lk.add(ui.choice("theme", ["System", "Light", "Dark"], [prefs.THEME_SYSTEM, prefs.THEME_LIGHT, prefs.THEME_DARK],
                     prefs.theme(), themed))
    page.add(lk)
    ui.section(page, "Privacy")
    safe = group()
    safe.add(ui.row(FontImage.MATERIAL_LOCK, "Private account", "Only people you approve see your posts",
                    ui.toggle("privateAccount", prefs.privateAccount(), prefs.setPrivateAccount)))
    safe.add(ui.row(FontImage.MATERIAL_VISIBILITY, "Show sensitive posts",
                    "Show posts marked sensitive without a warning",
                    ui.toggle("showSensitive", prefs.showSensitive(), prefs.setShowSensitive)))
    # Kept on this device and not with the account: it is this installation
    # that reports or does not.
    safe.add(ui.row(FontImage.MATERIAL_INSIGHTS, "Usage statistics",
                    "Share which screens and features are used. Never your name or what you post.",
                    ui.toggle("usageStatistics", telemetry.allowed(), telemetry.allow)))
    page.add(safe)
    ui.section(page, "About")
    about = group()
    about.add(ui.row(FontImage.MATERIAL_INFO, "Plaza", "A sample social network built with Codename One", None))
    about.add(ui.tap(ui.row(FontImage.MATERIAL_DESCRIPTION, "Terms of service", None, chevron()), "terms",
                     lambda e: _legal(f, "Terms of service",
                                      "Plaza is a sample. Nothing you post here is seen by anyone but "
                                      "the people on the server you signed in to.", None)))
    about.add(ui.tap(ui.row(FontImage.MATERIAL_POLICY, "Privacy policy", None, chevron()), "privacy",
                     lambda e: _legal(f, "Privacy policy",
                                      "Your posts are sent to the server you signed in to, and to nobody "
                                      "else. Your settings are kept with your account on that server.",
                                      "With usage statistics turned on, the app also counts which screens "
                                      "are opened and which features are used, and reports that to "
                                      "Codename One's analytics service under a made-up id for this "
                                      "device. Your name, e-mail, phone number and posts "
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
    from plaza.ui import nav
    look.apply()
    lang.apply()
    home = nav.build()
    show(previous if home is None else home)


def group():
    g = Container(BoxLayout.y())
    g.setUIID("PzGroup")
    return g


def chevron():
    """The mark at the end of a row that leads somewhere."""
    c = Label("", "PzRowIcon")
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
    error = ui.text("", "PzError")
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
    from plaza.ui import nav
    f = ui.form("Delete account", "DeleteAccount")
    ui.back(f, previous)
    page = ui.page()
    page.add(ui.banner(FontImage.MATERIAL_DELETE_FOREVER, "Delete your account?",
                       "Your sign-in, your profile, your posts and your settings are removed "
                       "for good.", "PzBannerIconBad"))
    # Asked for again, as changing the password asks: being signed in is what a
    # borrowed phone is, too, and the server refuses without it.
    password = ui.field(page, "Current password", "password", "", TextArea.PASSWORD)
    error = ui.text("", "PzError")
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
    page.add(ui.text(words, "PzText"))
    if more is not None:
        page.add(ui.text(more, "PzText"))
    f.add(BorderLayout.CENTER, page)
    f.show()
