"""Settings: the account, privacy, notifications, appearance and the legal text."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage, Label, TextArea
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.parley.api import AccountClosureDto, PasswordChangeDto

from parley import appconfig, prefs, telemetry
from parley.net import api, session
from parley.ui import lang, look, nav, ui


def group():
    g = Container(BoxLayout.y())
    g.setUIID("PlGroup")
    return g


def chevron():
    c = Label("", "PlRowIcon")
    ui.icon(c, FontImage.MATERIAL_CHEVRON_RIGHT, 3.4)
    return c


def show(previous):
    from parley.ui import (blockedform, devicesform, privacyform, profileform, serverform, verifyphoneform)
    form = ui.form("Settings", "Settings")
    ui.back(form, previous)
    user = session.user()
    page = ui.page()
    page.add(ui.person(user.displayName(), user.username(), None))
    ui.section(page, "Account")
    acct = group()
    acct.add(ui.tap(ui.row(FontImage.MATERIAL_PERSON, "Profile", "Your name and about", chevron()), "profile",
                    lambda e: profileform.show(form, lambda: show(previous))))
    acct.add(ui.row(FontImage.MATERIAL_PHONE, user.phone(),
                    None if user.phoneVerified() else "Lets contacts find you by number",
                    ui.badge("Verified", "PlBadgeGood") if user.phoneVerified()
                    else ui.link("Verify", "verify", lambda e: verifyphoneform.show(lambda: show(previous)))))
    acct.add(ui.tap(ui.row(FontImage.MATERIAL_LOCK, "Password", "Change the password you sign in with",
                           chevron()), "password", lambda e: _password(form)))
    page.add(acct)
    ui.section(page, "Privacy and security")
    secure = group()
    secure.add(ui.tap(ui.row(FontImage.MATERIAL_LOCK, "Privacy",
                             "Last seen, read receipts, disappearing messages, app lock", chevron()),
                      "privacySettings", lambda e: privacyform.show(form)))
    secure.add(ui.tap(ui.row(FontImage.MATERIAL_DEVICES, "Linked devices",
                             "The phones and browsers signed in as you", chevron()), "devices",
                      lambda e: devicesform.show(form)))
    secure.add(ui.tap(ui.row(FontImage.MATERIAL_BLOCK, "Blocked", "People who cannot message or call you",
                             chevron()), "blocked", lambda e: blockedform.show(form)))
    page.add(secure)
    ui.section(page, "Notifications")
    notify = group()
    notify.add(ui.row(FontImage.MATERIAL_CHAT, "Messages", "From one person",
                      ui.toggle("notifyMessages", prefs.notifyMessages(), prefs.setNotifyMessages)))
    notify.add(ui.row(FontImage.MATERIAL_GROUPS, "Groups", "From groups and channels",
                      ui.toggle("notifyGroups", prefs.notifyGroups(), prefs.setNotifyGroups)))
    notify.add(ui.row(FontImage.MATERIAL_CALL, "Calls", "Ring for incoming calls",
                      ui.toggle("notifyCalls", prefs.notifyCalls(), prefs.setNotifyCalls)))
    notify.add(ui.text("A notification says only that something arrived. What it says is fetched and "
                       "decrypted on this device.", "PlMuted"))
    page.add(notify)
    ui.section(page, "Appearance")
    looks = group()
    looks.add(ui.label("Language", "PlLabel"))
    speaking = lang.current()
    for code in lang.CODES:
        tick = Label("", "PlRowIcon")
        if code == speaking:
            ui.icon(tick, FontImage.MATERIAL_CHECK, 3.4)
        row = Container(BorderLayout())
        row.setUIID("PlRow")
        # A language is called what its speakers call it, whatever language
        # the rest of the screen is in.
        row.add(BorderLayout.CENTER, ui.plain(lang.name(code), "PlRowTitle"))
        row.add(BorderLayout.EAST, tick)

        def picked(e, code=code):
            other = code != lang.current()
            prefs.setLanguage(code)
            if other:
                telemetry.languageChanged(code)
            _again(previous)

        looks.add(ui.tap(row, "language-" + code, picked))
    looks.add(ui.label("Theme", "PlLabel"))

    def themed(value):
        if value != prefs.theme():
            prefs.setTheme(value)
            telemetry.themeChanged(value)
        _again(previous)

    looks.add(ui.choice("theme", ["System", "Light", "Dark"],
                        [prefs.THEME_SYSTEM, prefs.THEME_LIGHT, prefs.THEME_DARK], prefs.theme(), themed))
    page.add(looks)
    ui.section(page, "Usage")
    safe = group()
    # Kept on this device and not with the account: it is this installation
    # that reports or does not.
    safe.add(ui.row(FontImage.MATERIAL_INSIGHTS, "Usage statistics",
                    "Share which screens and features are used. Never your name, your contacts or anything "
                    "you write.", ui.toggle("usageStatistics", telemetry.allowed(), telemetry.allow)))
    page.add(safe)
    ui.section(page, "About")
    about = group()
    about.add(ui.row(FontImage.MATERIAL_INFO, "Parley", "A sample messenger built with Codename One", None))
    about.add(ui.tap(ui.row(FontImage.MATERIAL_DESCRIPTION, "Terms of service", None, chevron()), "terms",
                     lambda e: _legal(form, "Terms of service",
                                      "Parley is a sample. Use it to try the code, not to keep secrets that "
                                      "matter: nobody has audited it.", None)))
    about.add(ui.tap(ui.row(FontImage.MATERIAL_POLICY, "Privacy policy", None, chevron()), "privacy",
                     lambda e: _legal(
                         form, "Privacy policy",
                         "Messages, photos, voice messages and calls are end-to-end encrypted: they are "
                         "encrypted on your device for each device of the people you talk to, and the "
                         "server you signed in to stores only ciphertext until each device has fetched it. "
                         "It does know who you talk to and when, your name, number and settings. Chats "
                         "linked to Telegram or WhatsApp, and the demo bot, are not end-to-end encrypted, "
                         "and say so.",
                         "With usage statistics turned on, the app also counts which screens are opened and "
                         "which features are used, and reports that to Codename One's analytics service "
                         "under a made-up id for this device. Your name, e-mail, phone number, contacts and "
                         "messages are never part of it, and turning it off in Settings stops it.")))
    if appconfig.serverSwitchable():
        about.add(ui.tap(ui.row(FontImage.MATERIAL_DNS, "Server address", None, chevron()), "server",
                         lambda e: serverform.show(form)))
    page.add(about)
    page.add(ui.secondary("Sign out", "signOut", lambda e: nav.signOut()))
    page.add(ui.link("Delete my account", "deleteAccount", lambda e: _delete(form)))
    form.add(BorderLayout.CENTER, page)
    form.show()


def _again(previous):
    look.apply()
    lang.apply()
    home = nav.build()
    show(previous if home is None else home)


def _password(previous):
    form = ui.form("Password", "Password")
    ui.back(form, previous)
    page = ui.page()
    current = ui.field(page, "Current password", "current", "", TextArea.PASSWORD)
    replacement = ui.field(page, "New password", "replacement", "At least 8 characters", TextArea.PASSWORD)
    again = ui.field(page, "New password, again", "again", "", TextArea.PASSWORD)
    error = ui.text("", "PlError")
    error.setName("error")
    save = ui.primary("Change password", "submit", None)

    def submit(e):
        if replacement.getText() != again.getText():
            error.setText(lang.tr("The two new passwords are not the same."))
            ui.refresh(form)
            return
        change = PasswordChangeDto(current.getText(), replacement.getText())
        save.setEnabled(False)
        error.setText("")

        def changed(user):
            ui.say("Your password was changed")
            previous.showBack()

        def failed(status, message):
            save.setEnabled(True)
            error.setText(message)
            ui.refresh(form)

        api.account().changePassword(change, Net.to(changed, failed))

    save.addActionListener(submit)
    page.add(error).add(save)
    form.add(BorderLayout.CENTER, page)
    form.show()


def _delete(previous):
    form = ui.form("Delete account", "DeleteAccount")
    ui.back(form, previous)
    page = ui.page()
    page.add(ui.banner(FontImage.MATERIAL_DELETE_FOREVER, "Delete your account?",
                       "Your sign-in, your profile, your saved cards and your settings are removed for good. "
                       "Deliveries you took stay in the service's records, under the email address you "
                       "signed in with.", "PlBannerIconBad"))
    # Asked for again, as changing the password asks: being signed in is what
    # a borrowed phone is, too, and the server refuses without it.
    password = ui.field(page, "Current password", "password", "", TextArea.PASSWORD)
    error = ui.text("", "PlError")
    error.setName("error")
    page.add(error)
    go = ui.danger("Delete my account", "confirmDelete", None)

    def submit(e):
        go.setEnabled(False)
        closure = AccountClosureDto(password.getText())

        def failed(status, message):
            go.setEnabled(True)
            error.setText(message)
            ui.refresh(form)

        api.account().deleteAccount(closure, Net.to(lambda gone: nav.deleted(), failed))

    go.addActionListener(submit)
    page.add(go)
    page.add(ui.link("Keep my account", "keep", lambda e: previous.showBack()))
    form.add(BorderLayout.CENTER, page)
    form.show()


def _legal(previous, title, words, more):
    form = ui.form(title, "Legal")
    ui.back(form, previous)
    page = ui.page()
    page.add(ui.text(words, "PlText"))
    if more is not None:
        page.add(ui.text(more, "PlText"))
    form.add(BorderLayout.CENTER, page)
    form.show()
