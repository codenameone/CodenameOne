"""The customer's cards: each drawn, with freezing, the daily limit and
what it was used for."""
import math

from java.com.codename1.ui import CN, Command, Component, Container, Dialog, Label, TextField
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout
from java.com.codenameone.examples.bastion.api import CardLimitDto
from java.java.util import Calendar

from bastion.money import amounts
from bastion.net import api, net, session
from bastion.security import requestsigner
from bastion.ui import cardface, devicesetup, lang, nav, ui

_RECENT = 8


def show(back):
    screen = nav.form("Cards", back)
    content = Container(BoxLayout.y())
    screen.add(content)
    ui.show(screen, True)
    _load(content)


def _load(content):
    ui.loading(content)

    def retry():
        _load(content)

    def gotCards(cards):
        api.banking().accounts(net.to(lambda accounts: _fill(content, cards, accounts),
                                      lambda status, message: ui.failed(content, message, retry)))

    api.banking().cards(net.to(gotCards, lambda status, message: ui.failed(content, message, retry)))


def _fill(content, cards, accounts):
    content.removeAll()
    if len(cards) == 0:
        content.add(ui.empty("No cards yet. Order one from a checking account."))
    user = session.user()
    if user is None:
        holder = ""
    else:
        holder = user.username() if user.displayName() is None else user.displayName()
    for card in cards:
        _card(content, card, _accountOf(accounts, card.accountId()), holder)
    content.revalidate()


def _card(content, card, account, holder):
    asset = "USD" if account is None else account.asset()
    face = Container(FlowLayout(Component.CENTER))
    face.add(cardface.CardFace(card.last4(), holder, cardface.expiryOf(card.createdAt()), card.frozen()))
    content.add(face)
    freeze = ui.secondary("Unfreeze" if card.frozen() else "Freeze")

    def toggled(evt):
        freeze.setEnabled(False)

        def failed(status, message):
            freeze.setEnabled(True)
            Dialog.show(lang.tr("Not changed"), lang.tr(message), lang.tr("OK"), None)

        if card.frozen():
            # Freezing is always allowed; unfreezing moves money again, so
            # it is signed.
            def unfreeze(retry):
                api.banking().unfreezeCard(
                    card.id(), requestsigner.sign("POST", "/api/cards/" + card.id() + "/unfreeze", None, None),
                    net.to(lambda c: _load(content), retry))

            devicesetup.withDevice(unfreeze, failed)
        else:
            api.banking().freezeCard(card.id(), net.to(lambda c: _load(content), failed))

    freeze.addActionListener(toggled)
    limit = ui.secondary("Daily limit")
    limit.addActionListener(lambda evt: _limit(content, card, asset))
    content.add(ui.across(freeze, limit))
    content.add(ui.section("Card details"))
    content.add(ui.row(lang.tr("Status"), None, lang.tr("Frozen" if card.frozen() else "Active"),
                       "BnRowValueMuted" if card.frozen() else "BnAmountIn", None))
    content.add(ui.row(lang.tr("Type"), None, lang.tr("Virtual debit"), None, None))
    content.add(ui.row(lang.tr("Account"), None, "" if account is None else account.name(), None, None))
    content.add(ui.row(lang.tr("Expires"), None, cardface.expiryOf(card.createdAt()), None, None))
    content.add(ui.copyable(lang.tr("Card ID"), card.id(), True))
    used = Container(BoxLayout.y(), "BnRow")
    content.add(used)
    recent = Container(BoxLayout.y())
    content.add(recent)
    _showUse(used, card, asset, 0)
    api.banking().history(card.accountId(), net.to(
        lambda postings: _payments(used, recent, card, asset, postings), lambda status, message: None))


def _showUse(used, card, asset, spent):
    used.removeAll()
    top = Container(BorderLayout())
    top.add(BorderLayout.CENTER, Label(lang.tr("Daily limit"), "BnRowTitle"))
    top.add(BorderLayout.EAST, Label(amounts.format(card.dailyLimit(), asset), "BnRowValue"))
    used.add(top)
    most = max(1, card.dailyLimit())
    used.add(Meter(min(spent, most) / most))
    ui.addDetail(used, lang.tr("{0} used today, {1} left", amounts.format(spent, asset),
                               amounts.format(max(0, card.dailyLimit() - spent), asset)))


def _payments(used, recent, card, asset, postings):
    from bastion.ui import accountform
    today = _startOfToday()
    spent = 0
    shown = 0
    recent.removeAll()
    recent.add(ui.section("Recent card payments"))
    for posting in postings:
        if posting.kind() != "CARD":
            continue
        if posting.createdAt() >= today and posting.amount() < 0:
            spent -= posting.amount()
        if shown < _RECENT:
            incoming = posting.amount() > 0
            recent.add(ui.row(accountform.describe(posting), ui.when(posting.createdAt()),
                              ("+" if incoming else "") + amounts.format(posting.amount(), asset),
                              "BnAmountIn" if incoming else "BnAmountOut", None))
            shown += 1
    if shown == 0:
        recent.add(ui.empty("This card has not been used yet."))
    _showUse(used, card, asset, spent)
    if recent.getComponentForm() is not None:
        recent.getComponentForm().revalidate()


def _startOfToday():
    now = Calendar.getInstance()
    now.set(Calendar.HOUR_OF_DAY, 0)
    now.set(Calendar.MINUTE, 0)
    now.set(Calendar.SECOND, 0)
    now.set(Calendar.MILLISECOND, 0)
    return now.getTime().getTime()


class Meter(Component):
    """How much of the day's limit is used, as a filled bar."""

    def __init__(self, used):
        super().__init__()
        self.used = used
        self.setUIID("BnMeterHigh" if used > 0.8 else "BnMeter")

    def calcPreferredSize(self):
        return Dimension(CN.convertToPixels(20.0), CN.convertToPixels(1.4))

    def paint(self, g):
        w = int(math.floor(self.getWidth() * self.used + 0.5))
        if w <= 0:
            return
        g.setColor(self.getStyle().getFgColor())
        anti = g.isAntiAliased()
        g.setAntiAliased(True)
        x = self.getX() + self.getWidth() - w if self.isRTL() else self.getX()
        g.fillRoundRect(x, self.getY(), w, self.getHeight(), self.getHeight(), self.getHeight())
        g.setAntiAliased(anti)


def _limit(content, card, asset):
    amount = ui.field("Daily limit", TextField.DECIMAL)
    amount.setText(amounts.plain(card.dailyLimit(), asset))
    ok = Command(lang.tr("Save"))
    if Dialog.show(lang.tr("Daily limit"), amount, ok, Command(lang.tr("Cancel"))) != ok:
        return
    units = amounts.parse(amount.getText(), asset)
    if units < 0:
        Dialog.show(lang.tr("Daily limit"), ui.amountHint(), lang.tr("OK"), None)
        return
    limit = CardLimitDto(units)

    def attempt(retry):
        api.banking().cardLimit(card.id(), requestsigner.sign("PUT", "/api/cards/" + card.id() + "/limit", None, limit),
                                limit, net.to(lambda c: _load(content), retry))

    devicesetup.withDevice(attempt, lambda status, message: Dialog.show(
        lang.tr("Not changed"), lang.tr(message), lang.tr("OK"), None))


def _accountOf(accounts, accountId):
    for account in accounts:
        if account.id() == accountId:
            return account
    return None
