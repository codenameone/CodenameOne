"""The wallet: the cards on file, and which one pays unless told otherwise."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout

from slate import prefs, telemetry
from slate.net import api
from slate.ui import lang, ui


def label(method):
    if method is None or method.kind() == "cash":
        return lang.tr("Cash")
    if method.label() is None or len(method.label()) == 0:
        return method.brand() + " " + method.last4()
    return method.label()


def _expiry(method):
    year = method.expYear() % 100
    return ("0" if method.expMonth() < 10 else "") + str(method.expMonth()) + "/" + ("0" if year < 10 else "") + str(year)


class WalletForm:
    def __init__(self, previous, chosen, picked):
        self.previous = previous
        self.picked = picked
        self.chosen = chosen
        self.list = Container(BoxLayout.y())
        self.form = ui.form("Wallet" if picked is None else "Pay with", "Wallet")
        ui.back(self.form, previous)
        page = ui.page()
        page.add(ui.text("Tap a card to make it the one that pays unless you say otherwise." if picked is None
                         else "Choose how to pay.", "SvMuted"))
        self.list.setName("methods")
        page.add(self.list)

        def added():
            self.form.showBack()
            self.load()

        from slate.pay import cardform
        page.add(ui.secondary("Add a card", "addCard", lambda e: cardform.show(self.form, added)))
        self.form.add(BorderLayout.CENTER, page)

    def load(self):
        api.payments().methods(Net.to(self._fill, ui.fail))

    def _fill(self, methods):
        self.list.removeAll()
        for i, method in enumerate(methods or []):
            cash = method.kind() == "cash"
            marked = method.isDefault() if self.picked is None else method.id() == self.chosen
            row = Container(BorderLayout())
            row.setUIID("SvOptionPicked" if marked else "SvOption")
            icon = Label("", "SvOptionIcon")
            ui.icon(icon, FontImage.MATERIAL_PAYMENTS if cash else FontImage.MATERIAL_CREDIT_CARD, 4.0)
            row.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(icon))
            lines = Container(BoxLayout.y())
            lines.add(ui.plain(label(method), "SvRowTitle"))
            lines.add(ui.plain(lang.tr("Pay at the front desk") if cash else lang.tr("Expires {0}", _expiry(method)),
                               "SvRowDetail"))
            row.add(BorderLayout.CENTER, lines)
            end = Container(FlowLayout(Label.RIGHT, Label.CENTER))
            if method.isDefault():
                end.add(ui.badge("Default", "SvBadgeGood"))
            row.add(BorderLayout.EAST, end)
            ui.tap(row, "method-cash" if cash else "method-" + str(i), lambda e, m=method: self._choose(m))
            self.list.add(row)
            if not cash and self.picked is None:
                # Its own line under the card, so that a tap meant for the card
                # is never a tap on Remove.
                self.list.add(FlowLayout.encloseRight(
                    ui.link("Remove this card", "remove-" + str(i), lambda e, m=method: self._remove(m))))
        ui.refresh(self.form)

    def _remove(self, method):
        def gone(x):
            telemetry.cardRemoved()
            if method.id() == prefs.paymentMethod():
                prefs.setPaymentMethod(prefs.PAYMENT_CASH)
            self.load()

        api.payments().remove(method.id(), Net.to(gone, ui.fail))

    def _choose(self, method):
        if self.picked is not None:
            self.previous.showBack()
            self.picked(method)
            return

        def made(x):
            prefs.setPaymentMethod(method.id())
            self.load()

        api.payments().makeDefault(method.id(), Net.to(made, ui.fail))


def show(previous):
    wallet = WalletForm(previous, None, None)
    wallet.form.show()
    wallet.load()


def pick(previous, chosen, picked):
    wallet = WalletForm(previous, chosen, picked)
    wallet.form.show()
    wallet.load()
