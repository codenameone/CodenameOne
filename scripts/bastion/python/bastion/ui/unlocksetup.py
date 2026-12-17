"""Setting up what opens the lock: a biometric, or a PIN."""
from java.com.codename1.ui import TextArea

from bastion.security import keys
from bastion.ui import lang, ui


def biometric(done, error):
    keys.enableBiometric(lang.tr("Let your biometric unlock Bastion"), done,
                         lambda why: ui.showError(error, lang.tr(why)))


class PinFields:
    """A new PIN, typed twice."""

    def __init__(self):
        self.pin = ui.field("New PIN", TextArea.NUMERIC | TextArea.PASSWORD)
        self.again = ui.field("The same PIN again", TextArea.NUMERIC | TextArea.PASSWORD)
        self.pin.setMaxSize(keys.MAX_PIN)
        self.again.setMaxSize(keys.MAX_PIN)

    def save(self, done, error):
        typed = self.pin.getText()
        if typed != self.again.getText():
            ui.showError(error, lang.tr("The two PINs are not the same."))
            return
        if not keys.validPin(typed):
            ui.showError(error, lang.tr("Choose 6 to 12 digits that are not a simple run."))
            return

        def saved():
            self.pin.setText("")
            self.again.setText("")
            done()

        keys.setPin(typed, saved, lambda why: ui.showError(error, lang.tr(why)))
