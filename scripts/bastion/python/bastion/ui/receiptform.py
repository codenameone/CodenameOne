"""The receipt at the end of a payment."""
from java.com.codename1.ui import Container, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.java.lang import System

from bastion.money import amounts
from bastion.net import api, net
from bastion.ui import lang, printout, ui

MEMO_DEPOSIT = "@cash-in"
MEMO_WITHDRAWAL = "@cash-out"


def memo(text):
    """A memo as a person reads it: the bank's own markers in words."""
    if text == MEMO_DEPOSIT:
        return lang.tr("Deposit")
    if text == MEMO_WITHDRAWAL:
        return lang.tr("Cash withdrawal")
    return text


def show(receipt, toName, done):
    screen = ui.finished("Receipt", done)
    asset = receipt.asset()
    hero = Container(BoxLayout.y(), "BnHero")
    hero.add(Label(lang.tr("Sent"), "BnHeroLabel"))
    hero.add(Label(amounts.format(receipt.amount(), asset), "BnHeroAmount"))
    hero.add(Label(ui.when(receipt.createdAt()), "BnHeroNote"))
    screen.add(hero)
    screen.add(ui.row(lang.tr("Status"), None, lang.tr("Completed"), "BnAmountIn", None))
    source = ui.row(lang.tr("From"), None, "", "BnRowValue", None)
    screen.add(source)
    if toName is not None and len(toName) > 0:
        screen.add(ui.row(lang.tr("To"), None, toName, None, None) if len(toName) <= 24
                   else ui.copyable(lang.tr("To"), toName, False))
    screen.add(ui.row(lang.tr("Amount"), None, amounts.format(receipt.amount(), asset), None, None))
    screen.add(ui.row(lang.tr("Fee"), None, amounts.format(0, asset), "BnRowValueMuted", None))
    balance = ui.row(lang.tr("Balance after"), None, "", None, None)
    screen.add(balance)
    screen.add(ui.row(lang.tr("When"), None, ui.when(receipt.createdAt()), None, None))
    if receipt.memo() is not None and len(receipt.memo()) > 0:
        screen.add(ui.fact(lang.tr("Note"), memo(receipt.memo())))
    screen.add(ui.copyable(lang.tr("Reference"), receipt.entryId(), False))
    known = {"from": "", "after": ""}
    to = "" if toName is None else toName
    printing = printout.button(lambda: report(receipt, known["from"], to, known["after"]))
    ok = ui.primary("Done")
    ok.addActionListener(lambda evt: done())
    screen.add(ok if printing is None else ui.across(printing, ok))
    ui.show(screen, True)

    def got(accounts):
        for account in accounts:
            if account.id() == receipt.fromAccountId():
                _setValue(source, account.name())
                _setValue(balance, amounts.format(account.balance(), account.asset()))
                known["from"] = account.name()
                known["after"] = amounts.format(account.balance(), account.asset())

    api.banking().accounts(net.to(got, lambda status, message: None))


def report(receipt, fromName, toName, balanceAfter):
    asset = receipt.asset()
    p = (printout.Printout(lang.tr("Receipt"), System.currentTimeMillis())
         .fact(lang.tr("Account"), fromName)
         .fact(lang.tr("Reference"), receipt.entryId())
         .fact(lang.tr("When"), ui.when(receipt.createdAt())))
    p.section(None, [lang.tr("Date"), lang.tr("Description"), lang.tr("To"), lang.tr("Amount")],
              [3, 5, 5, 3], [False, False, False, True]).row(
        ui.when(receipt.createdAt()), "" if receipt.memo() is None else memo(receipt.memo()), toName,
        amounts.format(receipt.amount(), asset))
    p.total(lang.tr("Amount"), amounts.format(receipt.amount(), asset)).total(
        lang.tr("Fee"), amounts.format(0, asset))
    if balanceAfter is not None and len(balanceAfter) > 0:
        p.total(lang.tr("Balance after"), balanceAfter)
    return p


def _setValue(row, value):
    layout = row.getLayout()
    east = layout.getEast() if isinstance(layout, BorderLayout) else None
    if isinstance(east, Label):
        east.setText(value)
        row.revalidate()
