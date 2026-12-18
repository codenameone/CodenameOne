"""Registering this phone's signing key, and offering to when the server
refuses a payment that needs one."""
from java.com.codename1.ui import Command, Dialog, TextArea, TextField
from java.com.codename1.ui.layouts import BoxLayout

from bastion.net import net, session
from bastion.security import devicekey
from bastion.ui import lang


def registered():
    return devicekey.deviceId() is not None and devicekey.ownedBy(session.username())


def _with(method):
    return session.signedInWith(method)


def register(done, failed):
    """Registers a key. The server takes a new paying device only from a
    session that used a second factor; with a passkey alone, the password is
    asked again."""
    user = session.user()
    if user is None:
        failed(401, "Sign in first")
        return
    password = None
    if not _with("mfa") and not _with("otp") and not _with("hwk"):
        _secondFactorFirst()
        return
    if not _with("mfa") and not _with("otp") and not (_with("hwk") and _with("user")):
        box = TextField("", lang.tr("Password"), 20, TextArea.PASSWORD)
        box.setUIID("BnField")
        ok = Command(lang.tr("Continue"))
        if Dialog.show(lang.tr("Confirm it is you"), BoxLayout.encloseY(box), ok,
                       Command(lang.tr("Cancel"))) != ok:
            return
        password = box.getText()

    def refused(status, message):
        if net.refusalCode() == "second-factor-add-device":
            _secondFactorFirst()
        else:
            failed(status, message)

    devicekey.register(user.username(), password, lambda device: done(), refused)


def _secondFactorFirst():
    from bastion.ui import settingsform
    if Dialog.show(lang.tr("Set up a second factor"),
                   lang.tr("Adding a device that signs payments needs a sign-in with an "
                           "authenticator app or a passkey. Set one up in Settings, then sign "
                           "in with it and register this device."),
                   lang.tr("Open Settings"), lang.tr("Not now")):
        settingsform.show(None)


def needsDevice(status, message):
    code = net.refusalCode()
    return status == 403 and code in ("needs-device-signature", "device-not-attested")


def offer(retry, failed):
    if registered():
        return
    if Dialog.show(lang.tr("Sign with this device"),
                   lang.tr("Payments leaving your accounts are signed by a key that never leaves "
                           "this phone. Register this device to continue."),
                   lang.tr("Register"), lang.tr("Not now")):
        register(retry, failed)


def withDevice(attempt, shown):
    """Runs ``attempt`` (which takes the failure handler). Refused for want of
    a device signature, it offers to register this phone and tries again."""
    def refused(status, message):
        if needsDevice(status, message) and not registered():
            offer(lambda: attempt(shown), shown)
        else:
            shown(status, message)

    attempt(refused)
