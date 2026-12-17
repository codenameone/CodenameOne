"""Sending coins out: only to an address on the customer's own list, and
only once a new address has waited out its delay. Every change to the list
and every withdrawal is signed by this device."""
from java.com.codename1.ui import Command, Container, Dialog, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.bastion.api import CryptoWithdrawalDto, NewCryptoAddressDto
from java.java.lang import System

from bastion.money import amounts, assets
from bastion.net import api, net
from bastion.security import requestsigner
from bastion.ui import devicesetup, lang, nav, receiptform, transferform, ui

_ADDRESSES = "/api/crypto/addresses"


def show(walletId, back):
    screen = nav.form("Send crypto", back)
    content = Container(BoxLayout.y())
    screen.add(content)
    ui.show(screen, True)
    _load(content, walletId, back)


def _load(content, walletId, back):
    ui.loading(content)

    def retry():
        _load(content, walletId, back)

    def gotAccounts(accounts):
        api.exchange().addresses(net.to(lambda addresses: _fill(content, accounts, addresses, walletId, back),
                                        lambda status, message: ui.failed(content, message, retry)))

    api.banking().accounts(net.to(gotAccounts, lambda status, message: ui.failed(content, message, retry)))


def _fill(content, accounts, addresses, walletId, back):
    content.removeAll()

    def again():
        _load(content, walletId, back)

    wallets = []
    initial = 0
    for account in accounts:
        if assets.isCrypto(account.asset()) and not account.frozen():
            if account.id() == walletId:
                initial = len(wallets)
            wallets.append(account)
    now = System.currentTimeMillis()
    if len(wallets) == 0:
        content.add(ui.empty("Open a crypto wallet to send coins from."))
    else:
        content.add(_sendPanel(wallets, initial, addresses, now, back))
    content.add(ui.section("Your addresses"))
    adding = ui.secondary("Add an address")
    adding.addActionListener(lambda evt: _addAddress(again))
    if len(addresses) == 0:
        content.add(ui.empty("No addresses yet. Coins can be sent only to an address on this list."))
    for address in addresses:
        waiting = address.usableAt() > now
        detail = address.asset() + " - " + address.address() + (
            "\n" + lang.tr("Usable from {0}", ui.when(address.usableAt())) if waiting else "")
        line = Container(BorderLayout())
        line.add(BorderLayout.CENTER, ui.row(address.label(), detail, lang.tr("Waiting" if waiting else "Ready"),
                                             "BnBadgeWarn" if waiting else "BnBadgeGood", _remover(address, again)))
        line.add(BorderLayout.EAST, ui.copyButton(address.label(), address.address(), False))
        content.add(line)
    content.add(adding)
    content.revalidate()


def _remover(address, again):
    return lambda: _remove(address, again)


def _sendPanel(wallets, initial, addresses, now, back):
    panel = Container(BoxLayout.y(), "BnPanel")
    walletIds = transferform.ids(wallets)
    wallet = ui.picker(walletIds, transferform.labels(wallets), walletIds[min(initial, len(walletIds) - 1)])
    target = Container(BoxLayout.y())
    state = {"to": None, "usable": [], "ids": [], "tried": None, "key": None}

    def chosenWallet():
        return wallets[max(0, ui.indexOf(walletIds, ui.pickedId(wallet)))]

    def retarget():
        source = chosenWallet()
        usable = [a for a in addresses if a.asset() == source.asset() and a.usableAt() <= now]
        state["usable"] = usable
        state["ids"] = [a.id() for a in usable]
        target.removeAll()
        if len(usable) == 0:
            state["to"] = None
            target.add(ui.empty(lang.tr("No {0} address is ready yet.", source.asset())))
        else:
            state["to"] = ui.picker(state["ids"], [a.label() + " - " + shorten(a.address()) for a in usable], None)
            target.add(state["to"])
        target.revalidate()

    wallet.addActionListener(lambda evt: retarget())
    retarget()
    amount = ui.field("Amount", TextField.DECIMAL)
    error = ui.error()
    send = ui.primary("Review")
    for part in (ui.section("From"), wallet, ui.section("To"), target, amount, error, send):
        panel.add(part)

    def refused(status, message):
        send.setEnabled(True)
        ui.showError(error, lang.tr(message))

    def pressed(evt):
        ui.showError(error, None)
        source = chosenWallet()
        if state["to"] is None:
            ui.showError(error, lang.tr("Choose an address."))
            return
        address = state["usable"][max(0, ui.indexOf(state["ids"], ui.pickedId(state["to"])))]
        units = amounts.parse(amount.getText(), source.asset())
        if units <= 0 or units > source.balance():
            ui.showError(error, lang.tr("Enter an amount." if units <= 0 else "That is more than this wallet holds."))
            return
        withdrawal = CryptoWithdrawalDto(address.id(), units)
        if not ui.confirm("Confirm", lang.tr("Send {0} to {1}? This cannot be undone.",
                                             amounts.format(units, source.asset()), address.address()), "Send"):
            return
        if state["tried"] is None or not state["tried"].equals(withdrawal):
            state["tried"] = withdrawal
            state["key"] = requestsigner.idempotencyKey()
        send.setEnabled(False)
        key = state["key"]
        path = "/api/accounts/" + source.id() + "/crypto-withdraw"

        def attempt(failed):
            api.exchange().withdrawCrypto(source.id(), key, requestsigner.sign("POST", path, key, withdrawal),
                                          withdrawal, net.to(lambda receipt: receiptform.show(
                                              receipt, address.address(), back), failed))

        devicesetup.withDevice(attempt, refused)

    send.addActionListener(pressed)
    return panel


def _addAddress(done):
    codes = [asset.code for asset in assets.everything() if asset.isCrypto()]
    coin = ui.picker(codes, codes, None)
    address = ui.field("Address", TextField.ANY)
    label = ui.field("Label, like My hardware wallet", TextField.ANY)
    body = Container(BoxLayout.y())
    body.add(coin)
    body.add(address)
    body.add(label)
    ok = Command(lang.tr("Add"))
    if Dialog.show(lang.tr("Add an address"), body, ok, Command(lang.tr("Cancel"))) != ok:
        return
    added = NewCryptoAddressDto(ui.pickedId(coin), address.getText().strip(), label.getText().strip())

    def saved(result):
        Dialog.show(lang.tr("Address added"), lang.tr("For your safety it can be used from {0}.",
                                                      ui.when(result.usableAt())), lang.tr("OK"), None)
        done()

    def attempt(failed):
        api.exchange().addAddress(requestsigner.sign("POST", _ADDRESSES, None, added), added, net.to(saved, failed))

    devicesetup.withDevice(attempt, lambda status, message: Dialog.show(
        lang.tr("Not added"), lang.tr(message), lang.tr("OK"), None))


def _remove(address, done):
    if not ui.confirm("Remove address", lang.tr("Remove {0}? Adding it again starts a new wait.", address.label()),
                      "Remove"):
        return

    def attempt(retry):
        api.exchange().removeAddress(address.id(),
                                     requestsigner.sign("DELETE", _ADDRESSES + "/" + address.id(), None, None),
                                     net.to(lambda gone: done(), retry))

    devicesetup.withDevice(attempt, lambda status, message: Dialog.show(
        lang.tr("Not removed"), lang.tr(message), lang.tr("OK"), None))


def shorten(address):
    if address is None or len(address) <= 16:
        return address
    return address[:8] + "..." + address[-6:]
