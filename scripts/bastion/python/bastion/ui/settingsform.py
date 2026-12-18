"""Settings: how the app unlocks, how the account signs in, this device's
signing key, the language, and the way to the Security Center."""
from java.com.codename1.components import Switch
from java.com.codename1.ui import CN, Command, Container, Dialog, TextArea, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.bastion.api import PasskeyRemoveDto

from bastion.net import api, net, session
from bastion.security import devicekey, keys, lock, requestsigner
from bastion.ui import devicesetup, lang, nav, onboardingform, securitycenterform, ui, unlocksetup


def show(back):
    screen = nav.form("Settings", back)
    user = session.user()

    def again():
        show(back)

    screen.add(ui.section("Unlock"))
    if lock.biometricsAvailable():
        bio = Switch()
        bio.setValue(keys.biometricEnabled())
        bioError = ui.error()

        def flipped(evt):
            if bio.isValue():
                unlocksetup.biometric(again, bioError)
                bio.setValue(False)
            else:
                keys.disableBiometric()

        bio.addActionListener(flipped)
        row = Container(BorderLayout(), "BnRow")
        row.add(BorderLayout.CENTER, ui.wrapped(lang.tr("Unlock with fingerprint or face"), "BnRowTitle"))
        row.add(BorderLayout.EAST, bio)
        screen.add(row)
        screen.add(bioError)
    else:
        screen.add(ui.row(lang.tr("Unlock with fingerprint or face"),
                          lang.tr("This device has no biometric enrolled. Set an unlock PIN instead."),
                          lang.tr("Off"), "BnBadgeWarn", None))
    pin = keys.pinEnabled()
    screen.add(ui.row(lang.tr("Unlock PIN"),
                      lang.tr("Opens the lock when a biometric cannot. {0} wrong tries erase the keys "
                              "on this device.", str(keys.PIN_ATTEMPTS)) if pin
                      else lang.tr("Without a biometric or a PIN the lock asks for your password."),
                      lang.tr("On" if pin else "Off"), "BnBadgeGood" if pin else "BnBadgeWarn",
                      lambda: _pinDialog(back)))
    screen.add(ui.section("Sign-in"))
    totp = user is not None and user.totpEnabled()
    if totp:
        detail = lang.tr("{0} recovery codes left", str(user.recoveryCodesLeft()))
        tap = lambda: onboardingform.newRecoveryCodes(again)
    else:
        detail = lang.tr("Adds a six-digit code to every password sign-in.")
        tap = lambda: onboardingform.totp(again)
    screen.add(ui.row(lang.tr("Authenticator app"), detail, lang.tr("On" if totp else "Off"),
                      "BnBadgeGood" if totp else "BnBadgeWarn", tap))
    passkeys = Container(BoxLayout.y())
    screen.add(passkeys)
    _loadPasskeys(passkeys)
    screen.add(ui.section("This device"))
    device = devicesetup.registered()
    register = None
    if not device:
        register = lambda: devicesetup.register(again, lambda status, message: ui.toast(message))
    screen.add(ui.row(lang.tr("Payment signing key"),
                      lang.tr("Payments from this phone are signed by a key that never leaves it."
                              if device else "Register this device to sign payments."),
                      lang.tr("On" if device else "Off"), "BnBadgeGood" if device else "BnBadgeWarn", register))
    if device and devicekey.deviceId() is not None:
        screen.add(ui.copyable(lang.tr("Device key ID"), devicekey.deviceId(), False))
    screen.add(ui.section("Language"))
    speaking = lang.current()
    for code in lang.CODES:
        screen.add(ui.row(lang.name(code), None, lang.tr("On") if code == speaking else None,
                          "BnBadgeGood", _chooser(code, back)))
    center = ui.secondary("Security Center")
    center.addActionListener(lambda evt: securitycenterform.show(again))
    screen.add(center)
    ui.show(screen, False)


def _chooser(code, back):
    def chosen():
        lang.choose(code)
        show(back)

    return chosen


def _pinDialog(back):
    dialog = Dialog(lang.tr("Unlock PIN"), BoxLayout.y())
    error = ui.error()
    fields = unlocksetup.PinFields()

    def done():
        dialog.dispose()
        show(back)

    save = ui.primary("Change PIN" if keys.pinEnabled() else "Set PIN")
    save.addActionListener(lambda evt: fields.save(done, error))
    dialog.add(error)
    dialog.add(fields.pin)
    dialog.add(fields.again)
    dialog.add(save)
    if keys.pinEnabled():
        remove = ui.secondary("Remove PIN")
        remove.addActionListener(lambda evt: keys.removePin(done, lambda why: ui.showError(error, lang.tr(why))))
        dialog.add(remove)
    cancel = ui.secondary("Cancel")
    cancel.addActionListener(lambda evt: dialog.dispose())
    dialog.add(cancel)
    dialog.show()


def _loadPasskeys(box):
    def failed(status, message):
        box.removeAll()
        box.add(ui.muted(lang.tr(message)))
        box.revalidate()

    api.account().passkeys(net.to(lambda found: _fillPasskeys(box, found), failed))


def _fillPasskeys(box, found):
    box.removeAll()
    for passkey in found:
        label = lang.tr("Passkey") if passkey.label() is None or len(passkey.label()) == 0 else passkey.label()
        box.add(ui.row(label, lang.tr("Last used {0}", ui.when(passkey.lastUsed())), lang.tr("Remove"),
                       "BnBadgeWarn", _remover(box, passkey, label)))
        box.add(ui.copyable(lang.tr("Passkey ID"), passkey.id(), False))
    if session.passkeysSupported():
        adding = ui.secondary("Add a passkey")
        adding.addActionListener(lambda evt: _addPasskey(box))
        box.add(adding)
    elif len(found) == 0:
        box.add(ui.muted(lang.tr("This device cannot create passkeys.")))
    box.revalidate()


def _remover(box, passkey, label):
    return lambda: _removePasskey(box, passkey, label)


def _removePasskey(box, passkey, label):
    if not Dialog.show(lang.tr("Remove passkey"), lang.tr("Remove {0}? It will no longer sign in to this account.",
                                                          label), lang.tr("Remove"), lang.tr("Cancel")):
        return
    passkeyId = passkey.id()
    signedBody = PasskeyRemoveDto(None)
    signature = requestsigner.sign("POST", "/api/account/passkeys/" + passkeyId + "/remove", None, signedBody)
    if signature is None:
        _removePasskeyWithPassword(box, passkeyId)
        return

    def failed(status, message):
        if status == 403:
            _removePasskeyWithPassword(box, passkeyId)
        else:
            ui.toast(lang.tr(message))

    api.account().removePasskey(passkeyId, signature, signedBody, net.to(lambda left: _fillPasskeys(box, left), failed))


def _password():
    """Asks for the password again; None when the customer cancels."""
    password = TextField("", lang.tr("Password"), 20, TextArea.PASSWORD)
    password.setUIID("BnField")
    ok = Command(lang.tr("Continue"))
    if Dialog.show(lang.tr("Confirm it is you"), BoxLayout.encloseY(password), ok, Command(lang.tr("Cancel"))) != ok:
        return None
    return password.getText()


def _removePasskeyWithPassword(box, passkeyId):
    password = _password()
    if password is None:
        return
    api.account().removePasskey(passkeyId, None, PasskeyRemoveDto(password), net.to(
        lambda left: _fillPasskeys(box, left), lambda status, message: ui.toast(lang.tr(message))))


def _addPasskey(box):
    user = session.user()
    if user is None:
        return
    password = _password()
    if password is None:
        return

    def failed(status, message):
        session.endPasskeySession()
        ui.toast(lang.tr(message))

    def ceremony():
        session.addPasskey(lang.tr("Bastion on {0}", CN.getPlatformName()), lambda: _loadPasskeys(box), failed)

    def needsCode(pending):
        code = TextField("", lang.tr("Code from your app"), 10, TextArea.NUMERIC)
        code.setUIID("BnField")
        go = Command(lang.tr("Continue"))
        if Dialog.show(lang.tr("Authenticator code"), code, go, Command(lang.tr("Cancel"))) != go:
            session.endPasskeySession()
            return
        session.submitCode(pending, code.getText(), ceremony, failed)

    session.keepSessionForPasskey()
    session.signIn(user.username(), password, needsCode, ceremony, failed)
