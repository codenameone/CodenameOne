"""Signing in: a passkey when the platform has them, the device's own
unlock when a session is stored behind a biometric, and the e-mail and
password, followed by the authenticator code when the account has one."""
from java.com.codename1.ui import Label, TextArea

from bastion.net import session
from bastion.security import keys, lock
from bastion.ui import lang, ui

PASSKEY = 0
DEVICE = 1
PASSWORD = 2


def strongest(passkeys, biometricSession):
    """The way in the screen leads with: the strongest the device has."""
    if passkeys:
        return PASSKEY
    return DEVICE if biometricSession else PASSWORD


def biometricSession():
    return session.hasStoredSession() and keys.exists() and keys.biometricEnabled()


def _button(text, lead):
    return ui.primary(text) if lead else ui.secondary(text)


def show(signedIn):
    from bastion.ui import onboardingform
    column = ui.landing("Sign in", "Bastion", "Your bank, locked down.")
    column.add(Label(lang.tr("Sign in"), "BnLandingHeading"))
    error = ui.error()
    passkeys = session.passkeysSupported()
    device = biometricSession()
    best = strongest(passkeys, device)
    if passkeys:
        passkey = _button("Sign in with a passkey", best == PASSKEY)

        def withPasskey(evt):
            ui.showError(error, None)
            session.signInWithPasskey(signedIn, lambda status, message: ui.showError(error, lang.tr(message)))

        passkey.addActionListener(withPasskey)
        column.add(passkey)
    if device:
        unlock = _button("Unlock with fingerprint or face", best == DEVICE)
        unlock.addActionListener(lambda evt: lock.lockAtStart())
        column.add(unlock)
    if best != PASSWORD:
        column.add(ui.muted(lang.tr("Or sign in with your e-mail and password. An account "
                                    "with a passkey takes its password only with a recovery code.")))
    email = ui.field("E-mail", TextArea.EMAILADDR)
    password = ui.field("Password", TextArea.PASSWORD)
    go = _button("Sign in", best == PASSWORD)
    for part in (email, password, error, go):
        column.add(part)

    def refused(status, message):
        go.setEnabled(True)
        ui.showError(error, lang.tr(message))

    def signIn(evt):
        go.setEnabled(False)
        ui.showError(error, None)
        session.signIn(email.getText(), password.getText(), lambda pending: _codeStep(pending, signedIn),
                       signedIn, refused)
        password.setText("")

    go.addActionListener(signIn)
    join = ui.secondary("Open an account")
    join.addActionListener(lambda evt: onboardingform.show(lambda: show(signedIn), signedIn))
    column.add(join)
    ui.show(column.getComponentForm(), False)


def _codeStep(pending, signedIn):
    column = ui.landing("Verification", "Enter your code", None)
    column.add(ui.muted(lang.tr("Open your authenticator app and enter the six-digit code, "
                                "or one of your recovery codes.")))
    code = ui.field("Code", TextArea.ANY)
    error = ui.error()
    go = ui.primary("Continue")
    for part in (code, error, go):
        column.add(part)

    def refused(status, message):
        go.setEnabled(True)
        code.setText("")
        ui.showError(error, lang.tr(message))

    def submit(evt):
        go.setEnabled(False)
        session.submitCode(pending, code.getText(), signedIn, refused)

    go.addActionListener(submit)
    if session.passkeysSupported():
        passkey = ui.secondary("Sign in with a passkey")
        passkey.addActionListener(lambda evt: session.signInWithPasskey(
            signedIn, lambda status, message: ui.showError(error, lang.tr(message))))
        column.add(passkey)
    ui.show(column.getComponentForm(), True)
