"""One account: its balance, the ways to move money in and out of it, its
charts, its history, a transaction, and its statement."""
from java.com.codename1.components import SpanLabel
from java.com.codename1.io import Preferences
from java.com.codename1.ui import CN, Button, CheckBox, Command, Container, Dialog, FontImage, Label, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codenameone.examples.bastion.api import CashDto
from java.java.lang import System

from bastion.money import amounts, assets
from bastion.net import api, net
from bastion.security import requestsigner
from bastion.ui import charts, devicesetup, lang, nav, printout, receiptform, table, ui

COLUMNS = ("date", "description", "category", "reference", "in", "out", "amount", "balance")
_COLUMN_NAMES = ("Date", "Description", "Category", "Reference", "Money in", "Money out", "Amount", "Balance")
_COLUMN_WEIGHTS = (3, 5, 3, 3, 3, 3, 3, 3)
_COLUMN_NUMERIC = (False, False, False, False, True, True, True, True)
NARROW_DEFAULT = "date,description,amount"
WIDE_DEFAULT = "date,description,category,reference,in,out,balance"
_WIDE_MM = 120.0


def show(accountId, back):
    screen = nav.form("Account", back)
    content = Container(BoxLayout.y())
    screen.add(content)
    ui.show(screen, True)
    _load(accountId, content, back)


def _load(accountId, content, back):
    ui.loading(content)

    def gotAccounts(accounts):
        found = None
        for one in accounts:
            if one.id() == accountId:
                found = one
        if found is None:
            ui.failed(content, "No such account", back)
            return
        api.banking().history(accountId, net.to(
            lambda postings: _fill(content, found, postings, back),
            lambda status, message: ui.failed(content, message, lambda: _load(accountId, content, back))))

    api.banking().accounts(net.to(
        gotAccounts, lambda status, message: ui.failed(content, message, lambda: _load(accountId, content, back))))


def _fill(content, account, postings, back):
    from bastion.ui import cardsform, homeform, transferform, withdrawform
    content.removeAll()
    me = content.getComponentForm()

    def stay():
        ui.show(me, True)

    def again():
        stay()
        _load(account.id(), content, back)

    hero = Container(BoxLayout.y(), "BnHero")
    hero.add(Label(account.name(), "BnHeroLabel"))
    hero.add(Label(amounts.format(account.balance(), account.asset()), "BnHeroAmount"))
    hero.add(Label(homeform.kindName(account.kind()) + " - " + account.asset()
                   + (" - " + lang.tr("Frozen") if account.frozen() else ""), "BnHeroNote"))
    content.add(hero)
    move = ui.primary("Move money")
    move.addActionListener(lambda evt: transferform.show(account.id(), False, again))
    if assets.isCrypto(account.asset()):
        send = ui.secondary("Send")
        send.addActionListener(lambda evt: withdrawform.show(account.id(), again))
        content.add(ui.across(move, send))
    else:
        deposit = ui.secondary("Add money")
        deposit.addActionListener(lambda evt: _cash(account, True, again))
        withdraw = ui.secondary("Withdraw")
        withdraw.addActionListener(lambda evt: _cash(account, False, again))
        content.add(ui.across(move, deposit, withdraw))
    if account.kind() == "CHECKING":
        card = ui.secondary("Order a card")

        def order(retry):
            path = "/api/accounts/" + account.id() + "/card"
            api.banking().issueCard(account.id(), requestsigner.sign("POST", path, None, None),
                                    net.to(lambda issued: cardsform.show(again), retry))

        card.addActionListener(lambda evt: devicesetup.withDevice(
            order, lambda status, message: Dialog.show(lang.tr("No card"), lang.tr(message), lang.tr("OK"), None)))
        content.add(card)
    box = Container(BoxLayout.y())
    content.add(box)
    _charts(box, account)
    head = Container(BorderLayout())
    head.add(BorderLayout.CENTER, ui.section("History"))
    if len(postings) > 0:
        statement = Button(lang.tr("Statement"), "BnLink")
        statement.addActionListener(lambda evt: _statement(account, postings, stay))
        head.add(BorderLayout.EAST, statement)
    content.add(head)
    if len(postings) == 0:
        content.add(ui.empty("Nothing has moved in this account yet."))
    balance = account.balance()
    for posting in postings:
        incoming = posting.amount() > 0
        amount = ("+" if incoming else "") + amounts.format(posting.amount(), posting.asset())
        content.add(ui.row(lang.tr("Money in" if incoming else "Money out"), ui.when(posting.createdAt()),
                           amount, "BnAmountIn" if incoming else "BnAmountOut",
                           _opener(account, posting, balance, stay)))
        balance -= posting.amount()
    content.revalidate()


def _opener(account, posting, after, back):
    return lambda: _detail(account, posting, after, back)


def _charts(box, account):
    scale = float(amounts.pow10(assets.decimals(account.asset())))

    def balances(points):
        if len(points) < 2:
            return
        days = [p.day() for p in points]
        values = [p.balance() / scale for p in points]
        box.addComponent(0, ui.section("Balance, 30 days"))
        box.addComponent(1, charts.line("account-balance-chart", days, values,
                                        "$" if account.asset() == assets.REPORTING else ""))
        _refresh(box)

    def flows(days_):
        if len(days_) == 0:
            return
        days = [f.day() for f in days_]
        ins = [f.inflow() / scale for f in days_]
        outs = [abs(f.outflow()) / scale for f in days_]
        box.add(ui.section("Money in and out, 14 days"))
        box.add(charts.inOut("cashflow-chart", days, ins, outs))
        _refresh(box)

    api.insights().balanceHistory(account.id(), "30", net.to(balances, lambda status, message: None))
    api.insights().cashflow(account.asset(), "14", net.to(flows, lambda status, message: None))


def _refresh(box):
    if box.getComponentForm() is not None:
        box.getComponentForm().revalidate()


def _detail(account, posting, after, back):
    screen = nav.form("Transaction", back)
    incoming = posting.amount() > 0
    hero = Container(BoxLayout.y(), "BnHero")
    hero.add(Label(lang.tr("Money in" if incoming else "Money out"), "BnHeroLabel"))
    hero.add(Label(("+" if incoming else "") + amounts.format(posting.amount(), posting.asset()), "BnHeroAmount"))
    hero.add(Label(ui.when(posting.createdAt()), "BnHeroNote"))
    screen.add(hero)
    screen.add(ui.row(describe(posting), category(posting.kind()), None, None, None))
    screen.add(ui.row(lang.tr("Account"), account.name(), account.asset(), "BnRowValueMuted", None))
    screen.add(ui.row(lang.tr("Side"), lang.tr("Credit to your account" if incoming else "Debit from your account"),
                      "Cr" if incoming else "Dr", "BnRowValueMono", None))
    screen.add(ui.row(lang.tr("Balance after"), None, amounts.format(after, posting.asset()), "BnRowValue", None))
    screen.add(ui.copyable(lang.tr("Ledger entry"), posting.entryId(), False))
    screen.add(ui.copyable(lang.tr("Posting"), posting.id(), False))
    screen.add(ui.copyable(lang.tr("Account ID"), account.id(), True))
    screen.add(ui.muted(lang.tr("The other side of this entry is in the bank's books; every "
                                "entry's debits equal its credits.")))

    def report():
        p = (printout.Printout(lang.tr("Transaction"), System.currentTimeMillis())
             .fact(lang.tr("Account"), account.name() + " (" + account.asset() + ")")
             .fact(lang.tr("Ledger entry"), posting.entryId())
             .fact(lang.tr("Posting"), posting.id()))
        p.section(None, [lang.tr("Date"), lang.tr("Description"), lang.tr("Category"), lang.tr("Money in"),
                         lang.tr("Money out")], [3, 5, 3, 3, 3], [False, False, False, True, True]).row(
            ui.when(posting.createdAt()), describe(posting), category(posting.kind()),
            amounts.format(posting.amount(), posting.asset()) if incoming else "",
            "" if incoming else amounts.format(-posting.amount(), posting.asset()))
        return p.total(lang.tr("Balance after"), amounts.format(after, posting.asset()))

    printing = printout.button(report)
    if printing is not None:
        screen.add(printing)
    ui.show(screen, True)


def _wide():
    return CN.getDisplayWidth() >= CN.convertToPixels(_WIDE_MM)


def _statement(account, postings, back):
    screen = nav.form("Statement", back)

    def stay():
        ui.show(screen, True)

    opening = account.balance()
    moneyIn = 0
    moneyOut = 0
    for posting in postings:
        opening -= posting.amount()
        if posting.amount() > 0:
            moneyIn += posting.amount()
        else:
            moneyOut -= posting.amount()
    asset = account.asset()
    head = Container(BoxLayout.y(), "BnStatementHead")
    head.add(Label(account.name(), "BnRowTitle"))
    period = "" if len(postings) == 0 else lang.tr("{0} to {1}", ui.day(postings[len(postings) - 1].createdAt()),
                                                   ui.day(postings[0].createdAt()))
    from bastion.ui import homeform
    ui.addDetail(head, homeform.kindName(account.kind()) + " - " + asset
                 + (" - " + period if len(period) > 0 else ""))
    wide = _wide()
    totals = Container(GridLayout(1 if wide else 2, 4 if wide else 2))
    totals.add(_fact("Opening balance", amounts.format(opening, asset)))
    totals.add(_fact("Closing balance", amounts.format(account.balance(), asset)))
    totals.add(_fact("Money in", amounts.format(moneyIn, asset)))
    totals.add(_fact("Money out", amounts.format(moneyOut, asset)))
    head.add(totals)
    screen.add(head)
    holder = Container(BoxLayout.y())
    screen.add(holder)

    def fill():
        holder.removeAll()
        holder.add(_statementTable(account, postings, opening, stay))
        screen.revalidate()

    fill()
    if printout.supported():
        screen.getToolbar().addMaterialCommandToRightBar(
            "", FontImage.MATERIAL_PRINT,
            lambda evt: printout.printIt(statementPrintout(account, postings, opening, moneyIn, moneyOut, period)))

    def columns(evt):
        if _chooseColumns():
            fill()

    screen.getToolbar().addMaterialCommandToRightBar("", FontImage.MATERIAL_VIEW_COLUMN, columns)
    was = [wide]

    def resized(evt):
        now = _wide()
        if now != was[0]:
            was[0] = now
            fill()

    screen.addSizeChangedListener(resized)
    ui.show(screen, True)


def statementPrintout(account, postings, opening, moneyIn, moneyOut, period):
    from bastion.ui import homeform
    asset = account.asset()
    p = (printout.Printout(lang.tr("Statement"), System.currentTimeMillis())
         .fact(lang.tr("Account"), account.name() + " - " + homeform.kindName(account.kind()) + " - " + asset)
         .fact(lang.tr("Account ID"), account.id())
         .fact(lang.tr("Period"), period))
    headers = []
    weights = []
    numeric = []
    for at, key in enumerate(COLUMNS):
        if key != "amount":
            headers.append(lang.tr(_COLUMN_NAMES[at]))
            weights.append(_COLUMN_WEIGHTS[at])
            numeric.append(_COLUMN_NUMERIC[at])
    section = p.section(None, headers, weights, numeric)
    running = opening
    for posting in reversed(postings):
        running += posting.amount()
        credit = posting.amount() > 0
        section.row(ui.when(posting.createdAt()), describe(posting), category(posting.kind()),
                    shortReference(posting.entryId()),
                    amounts.format(posting.amount(), asset) if credit else "",
                    "" if credit else amounts.format(-posting.amount(), asset),
                    amounts.format(running, asset))
    if len(postings) == 0:
        section.note(lang.tr("No movements in this period."))
    return (p.total(lang.tr("Opening balance"), amounts.format(opening, asset))
            .total(lang.tr("Money in"), amounts.format(moneyIn, asset))
            .total(lang.tr("Money out"), amounts.format(moneyOut, asset))
            .total(lang.tr("Closing balance"), amounts.format(account.balance(), asset)))


def _fact(label, value):
    box = Container(BoxLayout.y(), "BnFact")
    name = SpanLabel(lang.tr(label))
    name.setTextUIID("BnFactLabel")
    box.add(name)
    box.add(Label(value, "BnFactValue"))
    return box


def _columnsKey():
    return "bastion.statement.columns.wide" if _wide() else "bastion.statement.columns.narrow"


def chosenColumns():
    saved = Preferences.get(_columnsKey(), WIDE_DEFAULT if _wide() else NARROW_DEFAULT)
    return pickColumns(saved)


def pickColumns(csv):
    """The columns a saved list names, in table order; the date always."""
    listed = "," + ("" if csv is None else csv) + ","
    return [key for at, key in enumerate(COLUMNS) if at == 0 or ("," + key + ",") in listed]


def _chooseColumns():
    current = chosenColumns()
    box = Container(BoxLayout.y())
    boxes = []
    for at, key in enumerate(COLUMNS):
        one = CheckBox(lang.tr(_COLUMN_NAMES[at]))
        one.setUIID("BnCheck")
        one.setSelected(key in current)
        one.setEnabled(at != 0)
        box.add(one)
        boxes.append(one)
    ok = Command(lang.tr("Show"))
    if Dialog.show(lang.tr("Columns"), box, ok, Command(lang.tr("Cancel"))) != ok:
        return False
    picked = [key for at, key in enumerate(COLUMNS) if at == 0 or boxes[at].isSelected()]
    Preferences.set(_columnsKey(), ",".join(picked))
    return True


def _statementTable(account, postings, opening, stay):
    asset = account.asset()
    keys = chosenColumns()
    headers = []
    weights = []
    numeric = []
    for key in keys:
        column = COLUMNS.index(key)
        headers.append(_COLUMN_NAMES[column])
        weights.append(_COLUMN_WEIGHTS[column])
        numeric.append(_COLUMN_NUMERIC[column])
    fitted = sum(weights) <= 11
    grid = table.Table(headers, weights, numeric, fitted)
    running = opening
    for posting in reversed(postings):
        running += posting.amount()
        after = running
        credit = posting.amount() > 0
        cells = []
        styles = []
        for key in keys:
            style = None
            if key == "date":
                cell = ui.day(posting.createdAt()) if fitted else ui.when(posting.createdAt())
            elif key == "description":
                cell = describe(posting)
            elif key == "category":
                cell = category(posting.kind())
            elif key == "reference":
                cell = shortReference(posting.entryId())
            elif key == "in":
                cell = amounts.format(posting.amount(), asset) if credit else ""
            elif key == "out":
                cell = "" if credit else amounts.format(-posting.amount(), asset)
                style = "BnCellNumOut"
            elif key == "amount":
                cell = ("+" if credit else "") + amounts.format(posting.amount(), asset)
                style = None if credit else "BnCellNumOut"
            else:
                cell = amounts.format(after, asset)
            cells.append(cell)
            styles.append(style)
        grid.add(cells, _opener(account, posting, after, stay), "BnTableRow", styles)
    return grid.component()


def describe(posting):
    text = posting.memo()
    if text is not None and len(text) > 0:
        return receiptform.memo(text)
    return category(posting.kind())


def category(kind):
    if kind == "CARD":
        return lang.tr("Card")
    if kind in ("TRANSFER", "PAYMENT"):
        return lang.tr("Transfer")
    if kind in ("DEPOSIT", "CAPITAL"):
        return lang.tr("Deposit")
    if kind == "WITHDRAWAL":
        return lang.tr("Cash withdrawal")
    if kind == "CRYPTO_OUT":
        return lang.tr("Crypto withdrawal")
    if kind in ("TRADE", "ORDER_HOLD", "ORDER_RELEASE"):
        return lang.tr("Trade")
    return lang.tr("Other")


def shortReference(entryId):
    if entryId is None:
        return ""
    return entryId if len(entryId) <= 8 else entryId[:8]


def _cash(account, deposit, done):
    amount = ui.field("Amount", TextField.DECIMAL)
    go = Command(lang.tr("Add" if deposit else "Withdraw"))
    if Dialog.show(lang.tr("Add money" if deposit else "Withdraw cash"), amount, go,
                   Command(lang.tr("Cancel"))) != go:
        return
    units = amounts.parse(amount.getText(), account.asset())
    if units <= 0:
        Dialog.show(lang.tr("Amount"), ui.amountHint(), lang.tr("OK"), None)
        return
    cash = CashDto(units, receiptform.MEMO_DEPOSIT if deposit else receiptform.MEMO_WITHDRAWAL)
    key = keyFor(account.id() + ("|in|" if deposit else "|out|") + str(units))

    def ok(receipt):
        forgetKey()
        done()

    def attempt(failed):
        if deposit:
            api.banking().deposit(account.id(), key, cash, net.to(ok, failed))
        else:
            target = "/api/accounts/" + account.id() + "/withdraw"
            api.banking().withdraw(account.id(), key, requestsigner.sign("POST", target, key, cash), cash,
                                   net.to(ok, failed))

    devicesetup.withDevice(attempt, lambda status, message: Dialog.show(
        lang.tr("Not done"), lang.tr(message), lang.tr("OK"), None))


_tried = {"action": None, "key": None}


def keyFor(action):
    """The idempotency key for an action: the same one while the same
    action is retried, so a retry after a lost answer never pays twice."""
    if _tried["key"] is None or action != _tried["action"]:
        _tried["action"] = action
        _tried["key"] = requestsigner.idempotencyKey()
    return _tried["key"]


def forgetKey():
    _tried["action"] = None
    _tried["key"] = None
