"""The dashboard: what everything is worth in dollars, the ways to move it,
the charts, and every account."""
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import Button, Command, Container, Dialog, Label, TextField
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codenameone.examples.bastion.api import OpenAccountDto

from bastion.money import amounts, assets
from bastion.net import api, net, session
from bastion.ui import charts, devicesetup, lang, nav, ui


def _firstName(name):
    trimmed = name.strip()
    space = trimmed.find(" ")
    return trimmed[:space] if space > 0 else trimmed


def show():
    user = session.user()
    screen = nav.form("Bastion", None)
    name = None if user is None else user.displayName()
    screen.add(ui.title(lang.tr("Welcome") if name is None else lang.tr("Hello, {0}", _firstName(name))))
    content = Container(BoxLayout.y())
    content.setName("dashboard")
    screen.add(content)
    ui.show(screen, True)
    _load(content)


def _load(content):
    ui.loading(content)

    def gotAccounts(accounts):
        api.exchange().markets(net.to(lambda markets: _fill(content, accounts, markets),
                                      lambda status, message: _fill(content, accounts, [])))

    assets.load(lambda: api.banking().accounts(net.to(
        gotAccounts, lambda status, message: ui.failed(content, message, lambda: _load(content)))))


def _fill(content, accounts, markets):
    from bastion.ui import accountform, exchangeform, transferform
    content.removeAll()
    if not devicesetup.registered():
        content.add(_deviceBanner(content))
    total = 0
    unpriced = []
    for account in accounts:
        if account.asset() == assets.REPORTING:
            total += account.balance()
            continue
        quoted = price(markets, account.asset(), assets.REPORTING)
        if quoted > 0:
            total += amounts.value(account.balance(), assets.decimals(account.asset()), quoted)
        elif account.balance() != 0 and account.asset() not in unpriced:
            unpriced.append(account.asset())
    hero = Container(BoxLayout.y(), "BnHero")
    hero.add(Label(lang.tr("Total balance"), "BnHeroLabel"))
    hero.add(Label(amounts.format(total, assets.REPORTING), "BnHeroAmount"))
    if len(unpriced) > 0:
        note = SpanLabel(lang.tr("Not counted, no dollar price: {0}", ", ".join(unpriced)))
        note.setTextUIID("BnHeroNote")
        hero.add(note)
    content.add(hero)
    move = ui.primary("Move money")
    move.addActionListener(lambda evt: transferform.show(None, False, show))
    pay = ui.secondary("Pay someone")
    pay.addActionListener(lambda evt: transferform.show(None, True, show))
    trade = ui.secondary("Trade")
    trade.addActionListener(lambda evt: exchangeform.show(show))
    content.add(ui.across(move, pay, trade))
    box = Container(BoxLayout.y())
    box.setName("insights")
    content.add(box)
    _insights(box, accounts)
    content.add(ui.section("Accounts"))
    if len(accounts) == 0:
        content.add(ui.empty("You have no accounts yet."))
    for account in accounts:
        detail = kindName(account.kind()) + " - " + account.asset() + (
            " - " + lang.tr("Frozen") if account.frozen() else "")
        row = ui.row(account.name(), detail, amounts.format(account.balance(), account.asset()),
                     "BnRowValueMuted" if account.frozen() else "BnRowValue",
                     _opener(accountform, account.id()))
        row.setName("account-" + account.kind().lower())
        content.add(row)
    opening = ui.secondary("Open an account")
    opening.addActionListener(lambda evt: _openAccount(content))
    content.add(opening)
    content.revalidate()


def _opener(accountform, ident):
    return lambda: accountform.show(ident, show)


def _insights(box, accounts):
    dollars = [a.id() for a in accounts if a.asset() == assets.REPORTING]
    history = Container(BoxLayout.y())
    allocation = Container(BoxLayout.y())
    box.add(history)
    box.add(allocation)
    if len(dollars) > 0:
        _sumHistory(dollars, 0, None, None, history)

    def got(parts):
        held = 0
        for part in parts:
            held += max(part.usdCents(), 0)
        if held <= 0:
            return
        labels = [part.asset() for part in parts]
        values = [max(part.usdCents(), 0) / 100.0 for part in parts]
        shares = [str(part.basisPoints() // 100) + "." + str(part.basisPoints() % 100 // 10) + "%"
                  for part in parts]
        allocation.add(ui.section("Where your money is"))
        allocation.add(charts.donut("allocation-chart", labels, values, shares))
        if box.getComponentForm() is not None:
            box.getComponentForm().revalidate()

    api.insights().allocation(net.to(got, lambda status, message: None))


def _sumHistory(ids, at, days, total, history):
    if at == len(ids):
        history.add(ui.section("Cash in dollar accounts, 30 days"))
        history.add(charts.line("balance-chart", days, total, "$"))
        if history.getComponentForm() is not None:
            history.getComponentForm().revalidate()
        return

    def got(points):
        d = [0] * len(points) if days is None else days
        t = [0.0] * len(points) if total is None else total
        for i in range(min(len(points), len(d))):
            d[i] = points[i].day()
            t[i] += points[i].balance() / 100.0
        _sumHistory(ids, at + 1, d, t, history)

    api.insights().balanceHistory(ids[at], "30", net.to(got, lambda status, message: None))


def price(markets, base, quote):
    for market in markets:
        if market.base() == base and market.quote() == quote:
            return market.indexPrice()
    return 0


def kindName(kind):
    if kind == "CHECKING":
        return lang.tr("Checking")
    if kind == "SAVINGS":
        return lang.tr("Savings")
    if kind == "WALLET":
        return lang.tr("Wallet")
    return kind


def _deviceBanner(content):
    banner = Container(BoxLayout.y(), "BnBanner")
    banner.add(ui.wrapped(lang.tr("This device cannot sign payments yet"), "BnBannerTitle"))
    why = SpanLabel(lang.tr("Payments to other people and crypto withdrawals "
                            "need a key that lives only on this phone."))
    why.setTextUIID("BnBannerText")
    banner.add(why)
    error = ui.error()
    register = ui.primary("Register this device")
    register.setName("register-device")
    register.addActionListener(lambda evt: devicesetup.register(
        lambda: _load(content), lambda status, message: ui.showError(error, lang.tr(message))))
    banner.add(error)
    banner.add(register)
    return banner


def _openAccount(content):
    labels = []
    choices = []
    for asset in assets.everything():
        if asset.isCrypto():
            labels.append(lang.tr("{0} wallet", asset.name))
            choices.append((asset.code, "WALLET"))
        else:
            labels.append(lang.tr("{0} checking", asset.name))
            choices.append((asset.code, "CHECKING"))
            labels.append(lang.tr("{0} savings", asset.name))
            choices.append((asset.code, "SAVINGS"))
    ids = [c[0] + "/" + c[1] for c in choices]
    which = ui.picker(ids, labels, assets.REPORTING + "/SAVINGS")
    name = ui.field("Name (optional)", TextField.ANY)
    body = Container(BoxLayout.y())
    body.add(which)
    body.add(name)
    opening = Command(lang.tr("Open"))
    if Dialog.show(lang.tr("Open an account"), body, opening, Command(lang.tr("Cancel"))) != opening:
        return
    index = ui.indexOf(ids, ui.pickedId(which))
    if index < 0:
        return
    choice = choices[index]
    title = name.getText().strip() if len(name.getText().strip()) > 0 else labels[index]
    api.banking().open(OpenAccountDto(choice[0], choice[1], title),
                       net.to(lambda account: _load(content),
                              lambda status, message: Dialog.show(lang.tr("Not opened"), lang.tr(message),
                                                                  lang.tr("OK"), None)))
