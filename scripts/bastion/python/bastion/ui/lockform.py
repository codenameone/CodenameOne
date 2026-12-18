"""The lock screen: a biometric, the PIN, or signing in again."""
from java.com.codename1.ui import TextArea

from bastion.security import keys, lock
from bastion.ui import lang, ui


def show(signInAgain):
    column = ui.landing("Locked", "Bastion is locked", None)
    error = ui.error()
    column.add(error)
    if _biometric():
        unlock = ui.primary("Unlock")
        unlock.addActionListener(lambda evt: _ask(signInAgain, error))
        column.add(unlock)
    if keys.pinEnabled():
        pin = ui.field("PIN", TextArea.NUMERIC | TextArea.PASSWORD)
        pin.setMaxSize(keys.MAX_PIN)
        withPin = ui.secondary("Unlock with PIN") if _biometric() else ui.primary("Unlock with PIN")
        withPin.addActionListener(lambda evt: tryPin(pin, withPin, error, signInAgain))
        pin.setDoneListener(lambda evt: tryPin(pin, withPin, error, signInAgain))
        column.add(pin)
        column.add(withPin)
    if not keys.protectedByUser():
        column.add(ui.muted(lang.tr("No biometric or PIN is set up on this device, so the "
                                    "way back in is your password.")))
    again = ui.secondary("Sign in again") if keys.protectedByUser() else ui.primary("Sign in again")

    def startOver(evt):
        if not keys.protectedByUser() or ui.confirm(
                "Sign in again",
                lang.tr("Signing in again sets this device up from the start: its "
                        "payment key, biometric and PIN are removed."),
                "Sign in again"):
            signInAgain()

    again.addActionListener(startOver)
    column.add(again)
    ui.showLockScreen(column.getComponentForm())
    if _biometric():
        _ask(signInAgain, error)


def _biometric():
    return lock.biometricsAvailable() and keys.biometricEnabled()


def _ask(signInAgain, error):
    def failed(gone):
        if gone:
            show(signInAgain)
            return
        ui.showError(error, lang.tr("Not recognised. Try again, or use your PIN.") if keys.pinEnabled()
                     else lang.tr("Not recognised. Try again."))

    lock.unlockWithBiometric(failed)


def tryPin(pin, withPin, error, signInAgain):
    if not pin.isEnabled():
        return
    typed = pin.getText()
    pin.setText("")
    if len(typed) < keys.MIN_PIN:
        ui.showError(error, lang.tr("Enter your PIN of at least {0} digits.", str(keys.MIN_PIN)))
        return
    pin.setEnabled(False)
    withPin.setEnabled(False)

    def again():
        pin.setEnabled(True)
        withPin.setEnabled(True)

    class Outcome(keys.PinResult):
        def wrong(self, left):
            again()
            ui.showError(error, lang.tr("Wrong PIN. One try left before the keys on this device are erased.")
                         if left == 1 else lang.tr("Wrong PIN. {0} tries left.", str(left)))

        def wiped(self):
            ui.toast("Too many wrong PINs. The keys on this device were erased.")
            signInAgain()

        def failed(self, why):
            again()
            ui.showError(error, lang.tr(why))

    lock.unlockWithPin(typed, Outcome())
