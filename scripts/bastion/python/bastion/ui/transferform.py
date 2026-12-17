"""Moving money: between the customer's own accounts, or to a payee. A
payment leaving the customer's accounts is signed by this device's key."""
from java.com.codename1.ui import TextField
from java.com.codename1.ui import Container
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codenameone.examples.bastion.api import TransferDto

from bastion.money import amounts
from bastion.net import api, net
from bastion.security import requestsigner
from bastion.ui import devicesetup, lang, nav, receiptform, ui

_TARGET = "/api/transfers"


def show(fromId, toPayee, back):
    screen = nav.form("Pay someone" if toPayee else "Move money", back)
    content = Container(BoxLayout.y())
    screen.add(content)
    ui.show(screen, True)
    _load(content, fromId, toPayee, back)


def _load(content, fromId, toPayee, back):
    ui.loading(content)

    def retry():
        _load(content, fromId, toPayee, back)

    def gotAccounts(accounts):
        api.banking().payees(net.to(lambda payees: _fill(content, accounts, payees, fromId, toPayee, back),
                                    lambda status, message: ui.failed(content, message, retry)))

    api.banking().accounts(net.to(gotAccounts, lambda status, message: ui.failed(content, message, retry)))


def partner(accounts, fromId):
    """The account a move from ``fromId`` most likely goes to: another in
    the same asset, else any other."""
    asset = None
    for account in accounts:
        if account.id() == fromId:
            asset = account.asset()
    other = None
    for account in accounts:
        if account.id() != fromId:
            if account.asset() == asset:
                return account.id()
            if other is None:
                other = account.id()
    return other if other is not None else fromId


def _fill(content, everything, payees, fromId, toPayee, back):
    content.removeAll()
    accounts = []
    initial = 0
    for account in everything:
        if not account.frozen():
            if account.id() == fromId:
                initial = len(accounts)
            accounts.append(account)
    if len(accounts) == 0:
        content.add(ui.empty("You have no account that can send money."))
        content.revalidate()
        return
    fromLabels = labels(accounts)
    accountIds = ids(accounts)
    source = ui.picker(accountIds, fromLabels, accountIds[min(initial, len(accountIds) - 1)])
    target = Container(BoxLayout.y())
    state = {"to": None, "payee": toPayee, "ids": [], "tried": None, "key": None}

    def chosen(index):
        state["payee"] = index == 1
        target.removeAll()
        shown = _payeeLabels(payees) if state["payee"] else labels(accounts)
        state["ids"] = _payeeIds(payees) if state["payee"] else accountIds
        if len(shown) == 0:
            target.add(ui.empty("Add a payee first, under Payees."))
            state["to"] = None
        else:
            initialTo = state["ids"][0] if state["payee"] else partner(accounts, ui.pickedId(source))
            state["to"] = ui.picker(state["ids"], shown, initialTo)
            target.add(state["to"])
        target.revalidate()

    mode = ui.segments(["My accounts", "A payee"], 1 if toPayee else 0, chosen)
    amount = ui.field("Amount", TextField.DECIMAL)
    memo = ui.field("Note (optional)", TextField.ANY)
    error = ui.error()
    review = ui.primary("Review")
    content.add(mode)
    content.add(ui.section("From"))
    content.add(source)
    content.add(ui.section("To"))
    content.add(target)
    content.add(ui.section("Amount"))
    for part in (amount, memo, error, review):
        content.add(part)

    def reviewed(evt):
        ui.showError(error, None)
        sending = accounts[max(0, ui.indexOf(accountIds, ui.pickedId(source)))]
        if state["to"] is None:
            ui.showError(error, lang.tr("Choose who to pay."))
            return
        picked = ui.indexOf(state["ids"], ui.pickedId(state["to"]))
        if picked < 0:
            ui.showError(error, lang.tr("Choose who to pay."))
            return
        units = amounts.parse(amount.getText(), sending.asset())
        if units <= 0:
            ui.showError(error, ui.amountHint())
            return
        if units > sending.balance():
            ui.showError(error, lang.tr("That is more than this account holds."))
            return
        toId = None
        payeeId = None
        if state["payee"]:
            p = payees[picked]
            payeeId = p.id()
            toName = p.nickname()
        else:
            dest = accounts[picked]
            if dest.id() == sending.id():
                ui.showError(error, lang.tr("Choose two different accounts."))
                return
            toId = dest.id()
            toName = dest.name()
        note = memo.getText().strip()
        transfer = TransferDto(sending.id(), toId, payeeId, units, None if len(note) == 0 else note)
        if not ui.confirm("Confirm", lang.tr("Send {0} from {1} to {2}?", amounts.format(units, sending.asset()),
                                             sending.name(), toName), "Send"):
            return
        # The same transfer tried again keeps its key: the server answers a
        # retry with the first one's receipt instead of paying twice.
        if state["tried"] is None or not state["tried"].equals(transfer):
            state["tried"] = transfer
            state["key"] = requestsigner.idempotencyKey()
        _send(review, error, transfer, toName, state["key"], back)

    review.addActionListener(reviewed)
    content.revalidate()


def _send(review, error, transfer, toName, key, back):
    review.setEnabled(False)

    def attempt(failed):
        api.banking().transfer(key, requestsigner.sign("POST", _TARGET, key, transfer), transfer,
                               net.to(lambda receipt: receiptform.show(receipt, toName, back), failed))

    def refused(status, message):
        review.setEnabled(True)
        ui.showError(error, lang.tr(message))

    devicesetup.withDevice(attempt, refused)


def labels(accounts):
    return [a.name() + " (" + amounts.format(a.balance(), a.asset()) + ")" for a in accounts]


def ids(accounts):
    return [a.id() for a in accounts]


def _payeeIds(payees):
    return [p.id() for p in payees]


def _payeeLabels(payees):
    return [p.nickname() + " - " + p.email() for p in payees]
