"""Paying: a course, a seat in a live class, Pro, or a tip.

The sample pays with a **simulated** card, which the server records as a real
receipt and splits with the creator (70% to them, 30% to the platform). A real
app replaces ``pay`` with a payment provider -- the platform's in-app purchase
through ``CommerceManager`` for digital goods on iOS and Android, a card
processor for the rest -- and the server checks the provider's receipt before
it records one."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage, Label, Sheet
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.lingo.api import PurchaseDto

from lingo import telemetry
from lingo.learn import kit
from lingo.net import api
from lingo.ui import lang, ui


def show(kind, targetId, cents, title, detail, paid):
    """``paid(receipt)`` runs once the payment went through."""
    sheet = Sheet(None, lang.tr("Checkout"))
    c = sheet.getContentPane()
    c.setLayout(BoxLayout.y())
    c.setName("checkout")
    c.add(ui.text(title, "LnCourseTitle"))
    if detail is not None:
        c.add(ui.text(detail, "LnCourseMeta"))
    total = Container(BorderLayout())
    total.add(BorderLayout.CENTER, Label(lang.tr("Total"), "LnCourseMeta"))
    total.add(BorderLayout.EAST, Label(kit.money(cents), "LnMoney"))
    c.add(total)
    card = kit.pill(FontImage.MATERIAL_CREDIT_CARD, lang.tr("Demo card ending 4242"), "LnEngine")
    c.add(BorderLayout.west(card))
    if kind != "pro":
        c.add(ui.text(lang.tr("70% goes to the creator."), "LnCourseMeta"))
    button = ui.primary(lang.tr("Pay {0}", kit.money(cents)), "pay", None)

    def done(receipt):
        sheet.back()
        ui.say(lang.tr("Payment complete"))
        paid(receipt)

    def tapped(e):
        button.setEnabled(False)
        pay(kind, targetId, cents, done, lambda: button.setEnabled(True))

    button.addActionListener(tapped)
    c.add(button)
    sheet.show()


def pay(kind, targetId, cents, paid, failed):
    def ok(receipt):
        telemetry.purchased(kind)
        paid(receipt)

    def refused(status, message):
        ui.fail(status, message)
        failed()

    api.community().purchase(PurchaseDto(kind, targetId, cents, "simulated"), Net.to(ok, refused))
