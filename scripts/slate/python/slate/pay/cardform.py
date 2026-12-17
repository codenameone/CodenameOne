"""Adding a card: typed here against a server that takes no real payments, or
on the payment provider's own page when it has one."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import CN, Container, FontImage, Label, TextArea
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codenameone.examples.slate.api import CardDto

from slate import telemetry
from slate.net import api
from slate.pay import cards
from slate.ui import lang, ui

_waiting = None
_NO_CARD = CardDto(None, 0, 0, None, None)


def _mask(d):
    shown = []
    for i in range(16):
        if i > 0 and i % 4 == 0:
            shown.append("  ")
        shown.append(d[i] if i < len(d) else "*")
    return "".join(shown)


class CardForm:
    def __init__(self, previous, added):
        self.previous = previous
        self.added = added
        self.form = ui.form("Add a card", "Card")
        self.page = ui.page()
        self.error = ui.text("", "SvError")
        self.setupId = None
        ui.back(self.form, previous)
        self.error.setName("error")
        self.form.add(BorderLayout.CENTER, self.page)

    def begin(self, setup):
        self.setupId = setup.id()
        if setup.hosted():
            self._hosted(setup.url())
        else:
            self._typed()
        ui.refresh(self.form)

    def _hosted(self, url):
        page = self.page
        page.add(ui.banner(FontImage.MATERIAL_LOCK, "Your card goes straight to the bank",
                           "The payment provider's own page opens in your browser. Slate never sees "
                           "the number. Come back here when you have finished.", "SvBannerIcon"))
        page.add(self.error)

        def open_(e):
            global _waiting
            _waiting = self
            CN.execute(url)

        page.add(ui.primary("Open the secure page", "openHosted", open_))
        page.add(ui.secondary("I have finished", "finishHosted", lambda e: self.finish(_NO_CARD)))

    def _typed(self):
        page = self.page
        number = ui.plain(_mask(""), "SvCardNumber")
        holder = ui.plain("", "SvCardSmall")
        expires = ui.plain("MM/YY", "SvCardSmall")
        brand = ui.plain("", "SvCardBrand")
        face = Container(BorderLayout())
        face.setUIID("SvCardFace")
        face.add(BorderLayout.NORTH, brand)
        face.add(BorderLayout.CENTER, number)
        foot = Container(BorderLayout())
        foot.add(BorderLayout.CENTER, holder)
        foot.add(BorderLayout.EAST, expires)
        face.add(BorderLayout.SOUTH, foot)
        page.add(face)
        digits = ui.field(page, "Card number", "cardNumber", "4242 4242 4242 4242", TextArea.NUMERIC)
        pair = Container(GridLayout(1, 2))
        left = Container(BoxLayout.y())
        right = Container(BoxLayout.y())
        left.setUIID("SvPairLeft")
        right.setUIID("SvPairRight")
        expiry = ui.field(left, "Expires", "cardExpiry", "MM/YY", TextArea.NUMERIC)
        cvc = ui.field(right, "Security code", "cardCvc", "123", TextArea.NUMERIC)
        pair.add(left).add(right)
        page.add(pair)
        name = ui.field(page, "Name on the card", "cardHolder", "")

        # Each field is written back in the shape a card has it in. Writing it
        # back is itself a change, so the listener stops when there is nothing
        # left to correct.
        def digitsChanged(type, index):
            shaped = cards.group(digits.getText())
            if shaped != digits.getText():
                digits.setText(shaped)
            number.setText(_mask(cards.digits(shaped)))
            brand.setText(cards.brand(cards.digits(shaped)))
            face.revalidate()

        def expiryChanged(type, index):
            shaped = cards.expiry(expiry.getText())
            if shaped != expiry.getText():
                expiry.setText(shaped)
            expires.setText("MM/YY" if len(shaped) == 0 else shaped)
            face.revalidate()

        def nameChanged(type, index):
            holder.setText(name.getText())
            face.revalidate()

        digits.addDataChangedListener(digitsChanged)
        expiry.addDataChangedListener(expiryChanged)
        name.addDataChangedListener(nameChanged)
        page.add(ui.text("This server takes no real payments. Use the test card "
                         "4242 4242 4242 4242 with any date ahead and any three digits.", "SvNotice"))
        page.add(self.error)

        def save(e):
            wrong = cards.check(digits.getText(), expiry.getText(), cvc.getText())
            if wrong is not None:
                self.error.setText(lang.tr(wrong))
                ui.refresh(self.form)
                return
            card = CardDto(cards.digits(digits.getText()), cards.month(expiry.getText()),
                           cards.year(expiry.getText()), cvc.getText().strip(), name.getText().strip())
            self.finish(card)

        page.add(ui.primary("Save card", "saveCard", save))

    def finish(self, card):
        global _waiting
        _waiting = None
        self.error.setText("")

        def done(method):
            telemetry.cardAdded()
            self.added()

        def refused(status, message):
            self.error.setText(message)
            ui.refresh(self.form)

        api.payments().completeSetup(self.setupId, card, Net.to(done, refused))


def show(previous, added):
    card = CardForm(previous, added)
    card.form.show()

    def refused(status, message):
        ui.fail(status, message)
        previous.showBack()

    api.payments().startSetup(Net.to(card.begin, refused))


def resumed():
    if _waiting is not None:
        _waiting.finish(_NO_CARD)
