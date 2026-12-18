"""Opening an account, then the steps that make it safe: an authenticator
app, a passkey, a biometric or PIN unlock and this phone's signing key.
Each later step can be skipped and done again from Settings."""
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import CN, Command, Container, Dialog, Label, TextArea, TextField
from java.com.codename1.ui.layouts import BoxLayout, FlowLayout
from java.com.codenameone.examples.bastion.api import RegisterDto, TotpCodeDto, TotpStartDto

from bastion import prefs
from bastion.net import api, net, session
from bastion.security import keys, lock
from bastion.ui import devicesetup, lang, qrcode, qrview, ui, unlocksetup

MIN_PASSWORD = 12
MAX_PASSWORD = 200


def show(back, signedIn):
    screen = ui.form("Open an account", back)
    screen.add(ui.title("Bank with Bastion"))
    screen.add(ui.muted(lang.tr("Takes two minutes. You will set up a second factor and this "
                                "phone's signing key as you go.")))
    name = ui.field("Your name", TextArea.ANY)
    email = ui.field("E-mail", TextArea.EMAILADDR)
    password = ui.field("Password", TextArea.PASSWORD)
    repeat = ui.field("Password again", TextArea.PASSWORD)
    ruleLength = Label("", "BnRule")
    ruleMatch = Label("", "BnRule")
    ruleEmail = Label("", "BnRule")
    error = ui.error()
    go = ui.primary("Create account")

    def check():
        problems = passwordProblems(password.getText(), repeat.getText(), email.getText())
        _rule(ruleLength, lang.tr("At least {0} characters", str(MIN_PASSWORD)), problems[0] is None)
        _rule(ruleMatch, lang.tr("Both passwords match"), problems[1] is None)
        _rule(ruleEmail, lang.tr("Not your e-mail address"), problems[2] is None)
        go.setEnabled(problems[0] is None and problems[1] is None and problems[2] is None
                      and len(name.getText().strip()) > 0 and email.getText().find("@") > 0)

    for field in (password, repeat, email, name):
        field.addDataChangedListener(lambda kind, index: check())
    check()
    for part in (name, email, password, repeat, ruleLength, ruleMatch, ruleEmail, error, go):
        screen.add(part)
    tip = SpanLabel(lang.tr("A few unrelated words make a password that is long and easy to remember."))
    tip.setTextUIID("BnMuted")
    screen.add(tip)

    def refused(status, message):
        go.setEnabled(True)
        ui.showError(error, lang.tr(message))

    def pressed(evt):
        go.setEnabled(False)
        ui.showError(error, None)
        address = session.accountName(email.getText())
        secret = password.getText()

        def needsCode(pending):
            # A brand-new account has no second factor yet.
            session.endPasskeySession()
            ui.showError(error, lang.tr("Sign in to continue."))

        def signedInNow():
            password.setText("")
            repeat.setText("")
            _totpStep(signedIn)

        def registered(user):
            session.keepSessionForPasskey()
            session.signIn(address, secret, needsCode, signedInNow, refused)

        api.account().register(RegisterDto(address, secret, name.getText().strip()), net.to(registered, refused))

    go.addActionListener(pressed)
    ui.show(screen, True)


def passwordProblems(password, repeat, email):
    """Which of length, repeat and email the password fails, as a list of
    three entries that are None when the rule is met."""
    out = [None, None, None]
    length = 0 if password is None else len(password)
    if length < MIN_PASSWORD or length > MAX_PASSWORD:
        out[0] = "length"
    if length == 0 or password != repeat:
        out[1] = "repeat"
    account = session.accountName(email)
    if length > 0 and account is not None and len(account) > 0:
        folded = session.accountName(password)
        at = account.find("@")
        local = account[:at] if at > 0 else account
        if folded == account or (len(local) >= 4 and local in folded):
            out[2] = "email"
    return out


def _rule(label, text, met):
    label.setText(("+ " if met else "- ") + text)
    label.setUIID("BnRuleMet" if met else "BnRule")


def _totpStep(signedIn):
    _totp(lambda: _passkeyStep(signedIn), lambda: _passkeyStep(signedIn))


def totp(done):
    _totp(done, done)


def _totp(done, skipped):
    password = None
    if not session.signedInWith("mfa") and not session.signedInWith("otp") and not (
            session.signedInWith("hwk") and session.signedInWith("user")):
        field = TextField("", lang.tr("Password"), 20, TextArea.PASSWORD)
        field.setUIID("BnField")
        ok = Command(lang.tr("Continue"))
        if Dialog.show(lang.tr("Confirm it is you"), BoxLayout.encloseY(field), ok,
                       Command(lang.tr("Cancel"))) != ok:
            skipped()
            return
        password = field.getText()
    screen = ui.form("Authenticator app", None)
    screen.add(ui.title("Add a second factor"))
    screen.add(ui.muted(lang.tr("Scan this with an authenticator app. From now on a sign-in with "
                                "your password also asks for the code it shows.")))
    content = Container(BoxLayout.y())
    screen.add(content)
    later = ui.secondary("Not now")
    later.addActionListener(lambda evt: skipped())
    screen.add(later)
    ui.show(screen, True)
    ui.loading(content)
    api.account().startTotp(TotpStartDto(password), net.to(
        lambda enrollment: _showSecret(content, enrollment, password, done),
        lambda status, message: ui.failed(content, message, lambda: _totp(done, skipped))))


def _showSecret(content, enrollment, password, done):
    content.removeAll()
    uri = enrollment.otpauthUri().encode("utf-8")
    if len(uri) <= qrcode.MAX_BYTES:
        box = Container(FlowLayout(Container.CENTER))
        box.add(qrview.QrView(qrcode.encode(uri)))
        content.add(box)
    content.add(ui.section("Or enter this key"))
    content.add(ui.keyGroups(group(enrollment.secret())))
    copy = ui.secondary("Copy key")
    copy.addActionListener(lambda evt: ui.copy(enrollment.secret(), True))
    opening = ui.secondary("Open authenticator")
    opening.addActionListener(lambda evt: CN.execute(enrollment.otpauthUri()))
    content.add(ui.across(copy, opening))
    code = ui.field("Six-digit code", TextArea.NUMERIC)
    error = ui.error()
    confirm = ui.primary("Turn on")
    content.add(code)
    content.add(error)
    content.add(confirm)

    def refused(status, message):
        confirm.setEnabled(True)
        code.setText("")
        ui.showError(error, lang.tr(message))

    def confirmed(codes):
        session.refreshUser(lambda: _recoveryCodes(codes.codes(), done),
                            lambda status, message: _recoveryCodes(codes.codes(), done))

    def pressed(evt):
        confirm.setEnabled(False)
        api.account().confirmTotp(TotpCodeDto(code.getText().strip(), password), net.to(confirmed, refused))

    confirm.addActionListener(pressed)
    content.revalidate()


def newRecoveryCodes(done):
    code = ui.field("Six-digit code", TextArea.NUMERIC)
    ok = Command(lang.tr("Continue"))
    if Dialog.show(lang.tr("New recovery codes"), code, ok, Command(lang.tr("Cancel"))) != ok:
        return

    def made(codes):
        session.refreshUser(lambda: _recoveryCodes(codes.codes(), done),
                            lambda status, message: _recoveryCodes(codes.codes(), done))

    api.account().newRecoveryCodes(TotpCodeDto(code.getText().strip(), None), net.to(
        made, lambda status, message: Dialog.show(lang.tr("Not changed"), lang.tr(message), lang.tr("OK"), None)))


def _recoveryCodes(codes, done):
    screen = ui.form("Recovery codes", None)
    screen.add(ui.title("Save your recovery codes"))
    screen.add(ui.muted(lang.tr("Each signs you in once if you lose your phone. Keep them "
                                "somewhere safe and offline. They will not be shown again.")))
    grid = Container(BoxLayout.y(), "BnPanel")
    for one in codes:
        grid.add(Label(one, "BnSecret"))
    screen.add(grid)
    copy = ui.secondary("Copy codes")
    copy.addActionListener(lambda evt: ui.copy("".join(one + "\n" for one in codes), True))
    screen.add(copy)
    saved = ui.primary("I have saved them")
    saved.addActionListener(lambda evt: done())
    screen.add(saved)
    ui.show(screen, True)


def _passkeyStep(signedIn):
    if not session.canAddPasskey():
        session.endPasskeySession()
        _biometricStep(signedIn)
        return
    screen = ui.form("Passkey", None)
    screen.add(ui.title("Sign in with a passkey"))
    screen.add(ui.muted(lang.tr("A passkey is kept by your phone and unlocked by your face, "
                                "fingerprint or screen lock. It cannot be phished, and replaces both the "
                                "password and the code.")))
    error = ui.error()
    create = ui.primary("Create a passkey")

    def failed(status, message):
        ui.showError(error, lang.tr(message))
        create.setEnabled(False)

    def pressed(evt):
        create.setEnabled(False)
        session.addPasskey(lang.tr("Bastion on {0}", CN.getPlatformName()), lambda: _biometricStep(signedIn), failed)

    create.addActionListener(pressed)
    following = ui.secondary("Continue")

    def skip(evt):
        session.endPasskeySession()
        _biometricStep(signedIn)

    following.addActionListener(skip)
    screen.add(error)
    screen.add(create)
    screen.add(following)
    ui.show(screen, False)


def _biometricStep(signedIn):
    if not lock.biometricsAvailable():
        _pinStep(signedIn)
        return
    screen = ui.form("Unlock", None)
    screen.add(ui.title("Unlock with your face or fingerprint?"))
    screen.add(ui.muted(lang.tr("Bastion locks itself when you leave it. With this on, the "
                                "phone keeps the key to your session and payments where only your biometric "
                                "releases it. The device passcode is never accepted.")))
    error = ui.error()
    yes = ui.primary("Use biometrics")
    yes.addActionListener(lambda evt: unlocksetup.biometric(lambda: _pinStep(signedIn), error))
    no = ui.secondary("Not now")

    def declined(evt):
        keys.disableBiometric()
        _pinStep(signedIn)

    no.addActionListener(declined)
    screen.add(error)
    screen.add(yes)
    screen.add(no)
    ui.show(screen, False)


def _pinStep(signedIn):
    if keys.pinEnabled():
        _deviceStep(signedIn)
        return
    screen = ui.form("Unlock PIN", None)
    screen.add(ui.title("Choose an unlock PIN"))
    screen.add(ui.muted(lang.tr("For when a biometric is not available or you would rather "
                                "not use one: {0} to {1} digits, not your card PIN. {2} wrong tries in a row "
                                "erase the keys on this device.", str(keys.MIN_PIN), str(keys.MAX_PIN),
                                str(keys.PIN_ATTEMPTS))))
    error = ui.error()
    fields = unlocksetup.PinFields()
    setting = ui.primary("Set PIN")
    setting.addActionListener(lambda evt: fields.save(lambda: _deviceStep(signedIn), error))
    no = ui.secondary("Not now")
    no.addActionListener(lambda evt: _deviceStep(signedIn))
    for part in (error, fields.pin, fields.again, setting, no):
        screen.add(part)
    ui.show(screen, True)


def _deviceStep(signedIn):
    def finish():
        user = session.user()
        prefs.setOnboarded(None if user is None else user.username())
        signedIn()

    if devicesetup.registered():
        finish()
        return
    screen = ui.form("This device", None)
    screen.add(ui.title("Let this phone sign your payments"))
    screen.add(ui.muted(lang.tr("Bastion makes a key on this phone and gives the bank only its "
                                "public half. Payments to other people and crypto withdrawals must carry its "
                                "signature, so a stolen password alone cannot move your money.")))
    error = ui.error()
    register = ui.primary("Register this device")

    def refused(status, message):
        register.setEnabled(True)
        ui.showError(error, lang.tr(message))

    def pressed(evt):
        register.setEnabled(False)
        devicesetup.register(finish, refused)

    register.addActionListener(pressed)
    later = ui.secondary("Later")
    later.addActionListener(lambda evt: finish())
    screen.add(error)
    screen.add(register)
    screen.add(later)
    ui.show(screen, False)


def group(secret):
    """The secret in groups of four, as an authenticator app shows it."""
    return " ".join(secret[at:at + 4] for at in range(0, len(secret), 4))
