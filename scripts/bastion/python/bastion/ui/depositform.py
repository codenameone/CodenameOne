"""Receiving coins: the customer's own deposit address, as text and as a QR
code, and what has crossed the chain."""
from java.com.codename1.ui import Container
from java.com.codename1.ui.layouts import BoxLayout, FlowLayout

from bastion.money import amounts
from bastion.net import api, net
from bastion.ui import lang, nav, qrcode, qrview, ui

_ASSET = "ETH"


def show(back):
    screen = nav.form("Receive crypto", back)
    content = Container(BoxLayout.y())
    screen.add(content)
    ui.show(screen, True)
    _load(content)


def _load(content):
    ui.loading(content)

    def gotAddress(d):
        api.exchange().chainTransfers(net.to(lambda moves: _fill(content, d, moves),
                                             lambda status, message: _fill(content, d, None)))

    api.exchange().depositAddress(_ASSET, net.to(gotAddress, lambda status, message: ui.failed(
        content, message, lambda: _load(content))))


def _fill(content, d, moves):
    content.removeAll()
    if not d.live():
        content.add(ui.wrapped(lang.tr("Coins move on a simulated chain in this server. "
                                       "Connect it to an Ethereum node to receive real Ether here."), "BnRowDetail"))
        content.revalidate()
        return
    content.add(ui.section("Network"))
    content.add(ui.row(lang.tr(d.network()), lang.tr("Send only {0} on this network to this "
                                                     "address. Coins sent on another network are lost.", d.asset()),
                       lang.tr("Chain {0}", str(d.chainId())), "BnBadgeWarn", None))
    uri = "ethereum:" + d.address() + "@" + str(d.chainId())
    data = uri.encode("latin-1")
    if len(data) <= qrcode.MAX_BYTES:
        box = Container(FlowLayout(Container.CENTER))
        box.add(qrview.QrView(qrcode.encode(data)))
        content.add(box)
    content.add(ui.copyable(lang.tr("Your {0} address", d.asset()), d.address(), False))
    content.add(ui.wrapped(lang.tr("Credited after {0} confirmations, usually a few minutes.",
                                   str(d.confirmations())), "BnRowDetail"))
    content.add(ui.section("On the chain"))
    if moves is None or len(moves) == 0:
        content.add(ui.empty("Nothing has crossed the chain yet."))
    else:
        for t in moves:
            content.add(_row(t))
    content.revalidate()


def _row(t):
    incoming = t.direction() == "IN"
    title = ("+" if incoming else "-") + amounts.format(t.amount(), t.asset())
    detail = ((lang.tr("Deposit") if incoming else lang.tr("To {0}", t.address()))
              + ("\n" + t.txHash() if len(t.txHash()) > 0 else "")
              + ("\n" + t.detail() if len(t.detail()) > 0 else ""))
    if t.status() == "CONFIRMED":
        style = "BnBadgeGood"
    elif t.status() == "FAILED":
        style = "BnBadgeBad"
    else:
        style = "BnBadgeWarn"
    tx = t.txHash()
    return ui.row(title, detail, lang.tr(statusName(t.status())), style,
                  (lambda: ui.copy(tx, False)) if len(tx) > 0 else None)


def statusName(status):
    if status == "CONFIRMED":
        return "Final"
    if status == "FAILED":
        return "Failed"
    if status == "BROADCAST":
        return "Confirming"
    return "Sending"
