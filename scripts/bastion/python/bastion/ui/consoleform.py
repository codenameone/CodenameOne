"""The staff console: the books (journal, ledger, statements,
reconciliation, period close), maker-checker approvals for administrators,
and the audit chain, trail, access log and evidence export. Auditors see
all of it read-only. Wide screens get a side list of sections; narrow ones
a picker."""
from java.com.codename1.io import FileSystemStorage, Util
from java.com.codename1.l10n import SimpleDateFormat
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import (Button, CN, Command, Component, Container, Dialog, FontImage, Label, TextArea,
                                   TextField)
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout
from java.com.codename1.ui.plaf import UIManager
from java.com.codename1.ui.table import DataGrid, DefaultGridCellRenderer, DefaultTableModel, GridColumn
from java.com.codenameone.examples.bastion.api import (AdjustmentDto, ClosePeriodDto, DecisionDto,
                                                       ReversalRequestDto)
from java.java.lang import System
from java.java.util import Date

from bastion.money import amounts, assets
from bastion.net import api, net, session
from bastion.security import requestsigner
from bastion.ui import charts, lang, nav, printout, ui
from bastion.ui.table import Table

_WIDE_MM = 165.0
SECTIONS = ("Overview", "Journal", "General ledger", "Trial balance", "Balance sheet", "Income statement",
            "Reconciliation", "Period close", "Approvals", "Audit chain", "Audit trail", "Access log", "Evidence")
_ICONS = (FontImage.MATERIAL_DASHBOARD, FontImage.MATERIAL_MENU_BOOK, FontImage.MATERIAL_ACCOUNT_TREE,
          FontImage.MATERIAL_BALANCE, FontImage.MATERIAL_ACCOUNT_BALANCE, FontImage.MATERIAL_TRENDING_UP,
          FontImage.MATERIAL_COMPARE_ARROWS, FontImage.MATERIAL_EVENT_AVAILABLE, FontImage.MATERIAL_FACT_CHECK,
          FontImage.MATERIAL_LINK, FontImage.MATERIAL_MANAGE_SEARCH, FontImage.MATERIAL_BADGE,
          FontImage.MATERIAL_FILE_DOWNLOAD)
_LEDGER_ROWS = 60
_TRUNCATED = "Only the latest {0} postings are listed; the totals and balances cover them all."


class _Where:
    current = 0


def show():
    assets.load(lambda: Console(_Where.current).start())


def wide():
    return CN.getDisplayWidth() >= CN.convertToPixels(_WIDE_MM)


def _nothing(*args):
    pass


class _BrokenRow(DefaultGridCellRenderer):
    """Paints the row of the first broken link red."""

    def __init__(self, broken, bad):
        super().__init__()
        self.broken = broken
        self.bad = bad

    def paint(self, g, cell, x, y, width, height):
        grid = cell.getGrid()
        seq = grid.getValueAt(cell.getRow(), grid.getColumn(0))
        if self.broken >= 0 and seq is not None and int(str(seq)) == self.broken:
            g.setColor(self.bad)
            g.fillRect(x, y, width, height)
        super().paint(g, cell, x, y, width, height)


class Console:
    def __init__(self, section):
        user = session.user()
        self.admin = user is not None and user.admin()
        self.wide = wide()
        self.body = None
        self.pane = Container(BoxLayout.y())
        self.form = nav.form("Administration" if self.admin else "Audit", None)
        self.form.setName("console")
        self.pane.setName("console-page")
        if self.wide:
            self.form.setScrollable(False)
            self.form.setLayout(BorderLayout())
            self.side = Container(BoxLayout.y(), "BnSide")
            self.side.setScrollableY(True)
            self.side.setName("console-sections")
            if not self.admin:
                self.side.add(Label(lang.tr("Read-only"), "BnBadgeWarn"))
            for index in range(len(SECTIONS)):
                if not self.admin and SECTIONS[index] == "Approvals":
                    continue
                item = Button(lang.tr(SECTIONS[index]), "BnSideItem")
                FontImage.setMaterialIcon(item, _ICONS[index], 3.4)
                item.addActionListener(self._opener(index))
                self.side.add(item)
            page = Container(BoxLayout.y(), "BnConsolePage")
            page.setScrollableY(True)
            page.add(self.pane)
            self.form.add(BorderLayout.WEST, self.side)
            self.form.add(BorderLayout.CENTER, page)
        else:
            self.side = None
            ids = []
            labels = []
            for index in range(len(SECTIONS)):
                if not self.admin and SECTIONS[index] == "Approvals":
                    continue
                ids.append(str(index))
                labels.append(lang.tr(SECTIONS[index]))
            which = ui.picker(ids, labels, str(section))
            which.setName("console-section")

            def picked(evt):
                chosen = ui.pickedId(which)
                if chosen is not None:
                    self.open(int(chosen))

            which.addActionListener(picked)
            if not self.admin:
                self.form.add(FlowLayout.encloseIn(Label(lang.tr("Read-only"), "BnBadgeWarn")))
            self.form.add(which)
            self.form.add(self.pane)
        was = self.wide

        def resized(evt):
            if wide() != was:
                CN.callSerially(lambda: Console(_Where.current).start())

        self.form.addSizeChangedListener(resized)

    def _opener(self, index):
        return lambda evt: self.open(index)

    def start(self):
        ui.show(self.form, True)
        self.open(_Where.current)

    def open(self, section):
        _Where.current = section
        if self.side is not None:
            for index in range(self.side.getComponentCount()):
                c = self.side.getComponentAt(index)
                if isinstance(c, Button):
                    on = c.getText() == lang.tr(SECTIONS[section])
                    c.setUIID("BnSideItemOn" if on else "BnSideItem")
                    FontImage.setMaterialIcon(c, _ICONS[_indexOf(c.getText())], 3.4)
        name = SECTIONS[section]
        self.pane.removeAll()
        self.pane.add(Label(lang.tr(name), "BnConsoleTitle"))
        body = Container(BoxLayout.y())
        self.body = body
        self.pane.add(body)
        ui.loading(body)
        self.form.revalidate()
        if name == "Overview":
            self.overview(body)
        elif name == "Journal":
            self.journal(body)
        elif name == "General ledger":
            self.ledger(body, "2000", assets.REPORTING)
        elif name == "Trial balance":
            self.trialBalance(body)
        elif name == "Balance sheet":
            self.balanceSheet(body)
        elif name == "Income statement":
            self.incomeStatement(body)
        elif name == "Reconciliation":
            self.reconciliation(body)
        elif name == "Period close":
            self.periods(body)
        elif name == "Approvals":
            self.approvals(body)
        elif name == "Audit chain":
            self.chain(body)
        elif name == "Audit trail":
            self.trail(body, "")
        elif name == "Access log":
            self.accessLog(body)
        else:
            self.evidence(body)

    def done(self, body):
        body.revalidate()
        self.form.revalidate()

    def failed(self, body, retry):
        def refused(status, message):
            ui.failed(body, message, retry)
            self.form.revalidate()

        return refused

    # -- Overview ---------------------------------------------------------

    def overview(self, body):
        body.removeAll()
        tiles = Container(GridLayout(1, 4) if self.wide else GridLayout(2, 2))
        trial = _tile(tiles, "Trial balance")
        recon = _tile(tiles, "Reconciliation")
        chainTile = _tile(tiles, "Audit chain")
        pending = _tile(tiles, "Awaiting approval" if self.admin else "Journal entries")
        body.add(tiles)
        graphs = Container(GridLayout(1, 2) if self.wide else BoxLayout.y())
        body.add(graphs)
        checks = Container(GridLayout(1, 2) if self.wide else BoxLayout.y())
        auditBox = Container(BoxLayout.y())
        ledgerBox = Container(BoxLayout.y())
        verifyAudit = ui.primary("Verify the audit log")

        def checkAudit(evt):
            ui.loading(auditBox)
            api.admin().verifyAudit(net.to(lambda v: self.verified(auditBox, v, "The audit chain is intact."),
                                           self.failed(auditBox, _nothing)))

        verifyAudit.addActionListener(checkAudit)
        verifyLedger = ui.primary("Verify the ledger")

        def checkLedger(evt):
            ui.loading(ledgerBox)
            api.admin().verifyLedger(net.to(lambda v: self.verified(
                ledgerBox, v, "Every entry balances and every balance matches its postings."),
                self.failed(ledgerBox, _nothing)))

        verifyLedger.addActionListener(checkLedger)
        if self.admin:
            body.add(ui.section("Integrity checks"))
            checks.add(BoxLayout.encloseY(verifyAudit, auditBox))
            checks.add(BoxLayout.encloseY(verifyLedger, ledgerBox))
            ui.gaps(checks)
            body.add(checks)
        custody = Container(BoxLayout.y())
        body.add(custody)
        self.done(body)

        def held(c):
            if not c.live():
                return
            backed = c.onChain() >= c.owed()
            custody.add(ui.section("Custody"))
            custody.add(ui.row(lang.tr("Held on chain {0}", str(c.chainId())),
                               lang.tr("Owed to customers {0}", amounts.format(c.owed(), c.asset())),
                               amounts.format(c.onChain(), c.asset()), "BnBadgeGood" if backed else "BnBadgeBad",
                               None))
            custody.add(ui.row(lang.tr("Hot wallet"), c.hotWallet(), amounts.format(c.hotBalance(), c.asset()),
                               "BnRowValue", None))
            custody.add(ui.row(lang.tr("In transit"), lang.tr("Withdrawals not yet confirmed"),
                               amounts.format(c.inTransit(), c.asset()), "BnRowValue", None))
            body.revalidate()

        api.books().custody(net.to(held, _nothing))
        api.books().trialBalance(None, net.to(
            lambda tb: _state(trial, tb.balanced(), "Balanced", "Out of balance"),
            lambda s, m: _state(trial, False, "", "Unavailable")))
        api.books().reconciliation(net.to(
            lambda r: _state(recon, r.clean(), "No breaks", lang.tr("{0} breaks", str(len(r.breaks())))),
            lambda s, m: _state(recon, False, "", "Unavailable")))
        api.audit().chain(net.to(
            lambda c: _state(chainTile, c.intact(), "Intact", lang.tr("Broken at #{0}", str(c.firstBrokenSeq()))),
            lambda s, m: _state(chainTile, False, "", "Unavailable")))
        if self.admin:
            def waiting(found):
                count = 0
                for a in found:
                    if a.status() == "PENDING":
                        count += 1
                pending.setText(str(count))
                pending.setUIID("BnTileValue" if count == 0 else "BnTileValueWarn")
                tiles.revalidate()

            api.admin().approvals(net.to(waiting, lambda s, m: pending.setText("-")))
        api.books().volume("30", net.to(lambda days: self.volumeCharts(graphs, days, pending), _nothing))

    def volumeCharts(self, graphs, days, entries):
        dayList = []
        for d in days:
            if d.day() not in dayList:
                dayList.append(d.day())
        dayList.sort()
        volume = [0.0] * len(dayList)
        count = [0.0] * len(dayList)
        total = 0
        for d in days:
            i = dayList.index(d.day())
            if count[i] == 0:
                count[i] = float(d.dayEntries())
                total += d.dayEntries()
            if d.asset() == assets.REPORTING:
                volume[i] += d.volume() / 100.0
        if not self.admin:
            entries.setText(str(total))
        graphs.removeAll()
        graphs.add(_panel("Dollar volume, 30 days", charts.bars("volume-chart", dayList, volume, "BnChartLine",
                                                                "$", 1.5)))
        graphs.add(_panel("Journal entries a day", charts.bars("entries-chart", dayList, count, "BnChartIn",
                                                               "", 1.5)))
        ui.gaps(graphs)
        graphs.revalidate()
        self.form.revalidate()

    def verified(self, box, v, good):
        box.removeAll()
        if v.intact():
            line = Container(BorderLayout(), "BnRow")
            says = SpanLabel(lang.tr(good))
            says.setTextUIID("BnRowTitle")
            line.add(BorderLayout.CENTER, says)
            line.add(BorderLayout.EAST, BorderLayout.centerCenter(Label(lang.tr("Intact"), "BnBadgeGood")))
            box.add(line)
        else:
            box.add(ui.row(lang.tr("Problems found"), None, str(len(v.problems())), "BnBadgeBad", None))
            for problem in v.problems():
                box.add(ui.muted(problem))
        self.done(box)

    # -- Journal ----------------------------------------------------------

    def journal(self, body):
        def got(entries):
            body.removeAll()
            body.add(ui.muted(lang.tr("Every entry, newest first. Debits and credits of an "
                                      "entry sum to the same amount in each currency. Tap an entry for its legs.")))
            table = Table(["Date", "Entry", "Account", "Debit (Dr)", "Credit (Cr)"], [4, 3, 8, 3, 3],
                          [False, False, False, True, True])
            for e in entries:
                memo = "" if e.memo() is None or len(e.memo()) == 0 else " - " + e.memo()
                table.add([when(e.at()), shortId(e.id()), kindName(e.kind()) + memo, "", ""],
                          self._entryOpener(body, e.id()), "BnTableGroup")
                for leg in e.legs():
                    credit = leg.credit() != 0
                    table.add(["", "", ("      " if credit else "") + leg.code() + " " + leg.accountName()
                               + _owner(leg.owner()), _dr(leg.debit(), leg.asset()), _dr(leg.credit(), leg.asset())])
            if len(entries) == 0:
                table.note(lang.tr("No entries yet."))
            body.add(table.component())
            self.done(body)

        api.books().journal(None, None, "60", net.to(got, self.failed(body, lambda: self.journal(body))))

    def _entryOpener(self, body, entryId):
        return lambda: self.entry(body, entryId)

    def entry(self, body, entryId):
        ui.loading(body)

        def got(e):
            body.removeAll()
            back = ui.secondary("All entries")
            back.addActionListener(lambda evt: self.journal(body))
            body.add(FlowLayout.encloseIn(back))
            body.add(Label(lang.tr("Journal entry {0}", shortId(e.id())), "BnSubTitle"))
            facts = Container(GridLayout(2 if self.wide else 1, 3 if self.wide else 1))
            facts.add(_fact("Posted", when(e.at())))
            facts.add(_fact("Type", kindName(e.kind())))
            facts.add(_fact("Initiated by", e.initiator()))
            facts.add(_fact("Memo", e.memo()))
            facts.add(_fact("Reverses", "-" if e.reverses() is None else shortId(e.reverses())))
            facts.add(_fact("Reversed by", "-" if e.reversedBy() is None else shortId(e.reversedBy())))
            body.add(facts)
            body.add(ui.copyable(lang.tr("Entry id"), e.id(), False))
            legs = Table(["Code", "Account", "Owner", "Asset", "Debit (Dr)", "Credit (Cr)"], [2, 6, 4, 2, 3, 3],
                         [False, False, False, False, True, True])
            held = []
            for leg in e.legs():
                legs.add([leg.code(), leg.accountName(), leg.owner(), leg.asset(), _dr(leg.debit(), leg.asset()),
                          _dr(leg.credit(), leg.asset())])
                if leg.asset() not in held:
                    held.append(leg.asset())
            balanced = True
            for asset in held:
                d = 0
                c = 0
                for leg in e.legs():
                    if leg.asset() == asset:
                        d += leg.debit()
                        c += leg.credit()
                balanced = balanced and d == c
                legs.add(["", lang.tr("Total"), "", asset, amounts.format(d, asset), amounts.format(c, asset)],
                         None, "BnTableTotal")
            body.add(legs.component())
            body.add(FlowLayout.encloseIn(Label(lang.tr("Balanced" if balanced else "Out of balance"),
                                                "BnBadgeGood" if balanced else "BnBadgeBad")))
            legRows = legs.printable()
            _printButton(body, lambda: printout.Printout(lang.tr("Journal entry {0}", shortId(e.id())),
                                                         System.currentTimeMillis())
                         .fact(lang.tr("Entry id"), e.id())
                         .fact(lang.tr("Posted"), when(e.at()))
                         .fact(lang.tr("Type"), kindName(e.kind()))
                         .fact(lang.tr("Memo"), e.memo())
                         .add(legRows))
            if self.admin and e.reversedBy() is None and e.kind() != "REVERSAL":
                reverse = ui.secondary("Reverse this entry")
                reverse.addActionListener(lambda evt: self.reverse(body, e))
                body.add(reverse)
            trailButton = ui.secondary("Audit trail of this entry")

            def toTrail(evt):
                _Where.current = _indexOfSection("Audit trail")
                self.openTrail(e.id())

            trailButton.addActionListener(toTrail)
            body.add(trailButton)
            self.done(body)

        api.books().entry(entryId, net.to(got, self.failed(body, lambda: self.entry(body, entryId))))

    def openTrail(self, subject):
        self.open(_Where.current)
        self.trail(self.body, subject)

    def reverse(self, body, e):
        memo = ui.field("Reason", TextField.ANY)
        password = _password()
        go = Command(lang.tr("Request reversal"))
        if Dialog.show(lang.tr("Reverse entry {0}", shortId(e.id())), BoxLayout.encloseY(
                ui.muted(lang.tr("Above the approval threshold, a second administrator must approve it.")),
                memo, password), go, Command(lang.tr("Cancel"))) != go:
            return

        def raised(a):
            _toastFor(a)
            self.entry(body, e.id())

        api.admin().reverse(e.id(), requestsigner.idempotencyKey(),
                            ReversalRequestDto(memo.getText(), password.getText()),
                            net.to(raised, _notDone))

    # -- Ledger -----------------------------------------------------------

    def ledger(self, body, code, asset):
        def retry():
            self.ledger(body, code, asset)

        def gotChart(chart):
            api.books().generalLedger(code, asset, None, None, net.to(
                lambda gl: self._fillLedger(body, chart, gl, code, asset), self.failed(body, retry)))

        api.books().chart(net.to(gotChart, self.failed(body, retry)))

    def _fillLedger(self, body, chart, gl, code, asset):
        lines = gl.lines()
        body.removeAll()
        ids = [a.code() for a in chart]
        names = [a.code() + " " + a.name() for a in chart]
        account = ui.picker(ids, names, code)
        codes = [a.code for a in assets.everything()]
        currency = ui.picker(codes, codes, asset)
        account.addActionListener(lambda evt: self.ledger(body, ui.pickedId(account), ui.pickedId(currency)))
        currency.addActionListener(lambda evt: self.ledger(body, ui.pickedId(account), ui.pickedId(currency)))
        pickers = Container(BorderLayout())
        pickers.add(BorderLayout.CENTER, account)
        pickers.add(BorderLayout.EAST, currency)
        body.add(pickers)
        table = Table(["Date", "Entry", "Memo", "Owner", "Debit (Dr)", "Credit (Cr)", "Balance"],
                      [3, 2, 5, 3, 3, 3, 3], [False, False, False, False, True, True, True])
        first = max(0, len(lines) - _LEDGER_ROWS)
        if gl.truncated():
            table.note(lang.tr(_TRUNCATED, str(len(lines))))
        if first > 0:
            table.note(lang.tr("Showing the latest {0} of {1} postings.", str(_LEDGER_ROWS), str(len(lines))))
        for at in range(first, len(lines)):
            line = lines[at]
            memo = kindName(line.kind()) if line.memo() is None or len(line.memo()) == 0 else line.memo()
            table.add([when(line.at()), shortId(line.entryId()), memo, line.owner(), _dr(line.debit(), line.asset()),
                       _dr(line.credit(), line.asset()), amounts.format(line.balance(), line.asset())],
                      self._toEntry(line.entryId()))
        if len(lines) == 0:
            table.note(lang.tr("No postings to this account in this currency."))
        body.add(table.component())
        rows = table.printable()
        named = ui.indexOf(ids, code)
        accountName = code if named < 0 else names[named]
        closing = None if len(lines) == 0 else amounts.format(lines[len(lines) - 1].balance(), asset)

        def report():
            p = printout.Printout(lang.tr("General ledger"), System.currentTimeMillis()) \
                .fact(lang.tr("Account"), accountName).fact(lang.tr("Currency"), asset).add(rows)
            return p if closing is None else p.total(lang.tr("Closing balance"), closing)

        _printButton(body, report)
        if len(lines) > 0:
            accountId = lines[0].accountId()
            t = ui.secondary("Show as a T-account")
            t.addActionListener(lambda evt: self.tAccount(body, accountId, code, asset))
            actions = Container(FlowLayout())
            actions.add(t)
            if self.admin and code.startswith("2") and code != "2200":
                adjust = ui.secondary("Raise an adjustment")
                adjust.addActionListener(lambda evt: self.adjust(accountId, asset))
                actions.add(adjust)
            body.add(actions)
        self.done(body)

    def _toEntry(self, entryId):
        def opened():
            _Where.current = _indexOfSection("Journal")
            self.open(_Where.current)
            self.entry(self.body, entryId)

        return opened

    def tAccount(self, body, accountId, code, asset):
        ui.loading(body)

        def got(t):
            body.removeAll()
            back = ui.secondary("General ledger")
            back.addActionListener(lambda evt: self.ledger(body, code, asset))
            body.add(FlowLayout.encloseIn(back))
            body.add(Label(t.code() + " " + t.name() + " (" + t.asset() + ")", "BnSubTitle"))
            body.add(ui.muted(lang.tr("{0} account, normal balance {1}.", className(t.accountClass()),
                                      _side(t.normalBalance()))))
            if t.truncated():
                body.add(ui.muted(lang.tr(_TRUNCATED, str(len(t.debits()) + len(t.credits())))))
            head = Container(GridLayout(1, 2), "BnTHead")
            head.add(Label(lang.tr("Debit (Dr)"), "BnTSide"))
            head.add(Label(lang.tr("Credit (Cr)"), "BnTSide"))
            body.add(head)
            columns = Container(GridLayout(1, 2))
            debits = Container(BoxLayout.y(), "BnTDebit")
            credits = Container(BoxLayout.y(), "BnTCredit")
            openingAmount = amounts.format(t.openingBalance(), t.asset())
            if openingAmount.startswith("-"):
                openingAmount = openingAmount[1:]
            opening = _tLine(lang.tr("Opening balance"), openingAmount, "BnTLineTotal")
            (debits if t.normalBalance() == "DEBIT" else credits).add(opening)
            for line in t.debits():
                debits.add(_tLine(when(line.at()) + "  " + shortId(line.entryId()),
                                  amounts.format(line.debit(), line.asset()), "BnTLine"))
            for line in t.credits():
                credits.add(_tLine(when(line.at()) + "  " + shortId(line.entryId()),
                                   amounts.format(line.credit(), line.asset()), "BnTLine"))
            columns.add(debits)
            columns.add(credits)
            body.add(columns)
            totals = Container(GridLayout(1, 2), "BnTFoot")
            totals.add(_tLine(lang.tr("Total debits"), amounts.format(t.totalDebits(), t.asset()), "BnTLineTotal"))
            totals.add(_tLine(lang.tr("Total credits"), amounts.format(t.totalCredits(), t.asset()), "BnTLineTotal"))
            body.add(totals)
            body.add(ui.row(lang.tr("Closing balance"), _side(t.normalBalance()),
                            amounts.format(t.closingBalance(), t.asset()), "BnRowValue", None))
            self.done(body)

        api.books().tAccount(accountId, None, None, net.to(
            got, self.failed(body, lambda: self.tAccount(body, accountId, code, asset))))

    def adjust(self, accountId, asset):
        amount = ui.field("Amount (negative to debit)", TextField.ANY)
        memo = ui.field("Reason", TextField.ANY)
        password = _password()
        go = Command(lang.tr("Request adjustment"))
        if Dialog.show(lang.tr("Adjustment"), BoxLayout.encloseY(
                ui.muted(lang.tr("Above the approval threshold, a second administrator must approve it.")),
                amount, memo, password), go, Command(lang.tr("Cancel"))) != go:
            return
        text = amount.getText().strip()
        negative = text.startswith("-")
        units = amounts.parse(text[1:] if negative else text, asset)
        if units <= 0:
            Dialog.show(lang.tr("Amount"), ui.amountHint(), lang.tr("OK"), None)
            return
        api.admin().adjust(requestsigner.idempotencyKey(),
                           AdjustmentDto(accountId, -units if negative else units, memo.getText(), password.getText()),
                           net.to(_toastFor, _notDone))

    # -- Statements -------------------------------------------------------

    def trialBalance(self, body):
        def got(tb):
            body.removeAll()
            body.add(FlowLayout.encloseIn(Label(lang.tr("Balanced" if tb.balanced() else "Out of balance"),
                                                "BnBadgeGood" if tb.balanced() else "BnBadgeBad"),
                                          Label(lang.tr("As of {0}", when(tb.asOf())), "BnCellMuted")))
            table = Table(["Code", "Account", "Class", "Asset", "Debit (Dr)", "Credit (Cr)"], [2, 7, 3, 2, 3, 3],
                          [False, False, False, False, True, True])
            for line in tb.lines():
                table.add([line.code(), line.name(), className(line.accountClass()), line.asset(),
                           _dr(line.debit(), line.asset()), _dr(line.credit(), line.asset())])
            for total in tb.totals():
                table.add(["", lang.tr("Total"), "", total.asset(), amounts.format(total.debits(), total.asset()),
                           amounts.format(total.credits(), total.asset())], None,
                          "BnTableTotal" if total.balanced() else "BnTableRowBad")
            body.add(table.component())
            rows = table.printable()
            _printButton(body, lambda: printout.Printout(lang.tr("Trial balance"), System.currentTimeMillis())
                         .fact(lang.tr("Books"), lang.tr("All accounts"))
                         .fact(lang.tr("As of"), when(tb.asOf()))
                         .fact(lang.tr("Status"), lang.tr("Balanced" if tb.balanced() else "Out of balance"))
                         .add(rows))
            self.done(body)

        api.books().trialBalance(None, net.to(got, self.failed(body, lambda: self.trialBalance(body))))

    def balanceSheet(self, body):
        def got(bs):
            body.removeAll()
            body.add(FlowLayout.encloseIn(
                Label(lang.tr("Assets = liabilities + equity" if bs.balanced() else "Out of balance"),
                      "BnBadgeGood" if bs.balanced() else "BnBadgeBad"),
                Label(lang.tr("As of {0}", when(bs.asOf())), "BnCellMuted")))
            body.add(ui.row(lang.tr("Total assets"), lang.tr("Valued in dollars"),
                            amounts.format(bs.totalAssetsUsdCents(), "USD"), "BnRowValue", None))
            tables = self.statement(body, bs.lines(), bs.totals(), ["ASSETS", "LIABILITIES", "EQUITY"])

            def report():
                p = printout.Printout(lang.tr("Balance sheet"), System.currentTimeMillis()) \
                    .fact(lang.tr("Books"), lang.tr("All accounts")).fact(lang.tr("As of"), when(bs.asOf()))
                for s in tables:
                    p.add(s)
                return p.total(lang.tr("Total assets") + " (" + lang.tr("Valued in dollars") + ")",
                               amounts.format(bs.totalAssetsUsdCents(), "USD"))

            _printButton(body, report)
            self.done(body)

        api.books().balanceSheet(None, net.to(got, self.failed(body, lambda: self.balanceSheet(body))))

    def incomeStatement(self, body):
        def got(income):
            body.removeAll()
            body.add(Label(lang.tr("{0} to {1}", when(income.from_()), when(income.to())), "BnCellMuted"))
            body.add(ui.row(lang.tr("Net income"), lang.tr("Valued in dollars"),
                            amounts.format(income.netIncomeUsdCents(), "USD"),
                            "BnAmountIn" if income.netIncomeUsdCents() >= 0 else "BnAmountNegative", None))
            tables = self.statement(body, income.lines(), income.totals(), ["REVENUE", "EXPENSES"])

            def report():
                p = printout.Printout(lang.tr("Income statement"), System.currentTimeMillis()) \
                    .fact(lang.tr("Books"), lang.tr("All accounts")) \
                    .fact(lang.tr("Period"), lang.tr("{0} to {1}", when(income.from_()), when(income.to())))
                for s in tables:
                    p.add(s)
                return p.total(lang.tr("Net income") + " (" + lang.tr("Valued in dollars") + ")",
                               amounts.format(income.netIncomeUsdCents(), "USD"))

            _printButton(body, report)
            self.done(body)

        api.books().incomeStatement(None, None, net.to(got, self.failed(body, lambda: self.incomeStatement(body))))

    def statement(self, body, lines, totals, sections):
        printed = []
        for section in sections:
            body.add(ui.section(className(section)))
            table = Table(["Code", "Account", "Asset", "Amount", "In dollars"], [2, 8, 2, 4, 4],
                          [False, False, False, True, True])
            for line in lines:
                if line.section() == section:
                    table.add([line.code(), line.name(), line.asset(), amounts.format(line.amount(), line.asset()),
                               amounts.format(line.usdCents(), "USD")])
            for total in totals:
                if total.section() == section:
                    table.add(["", lang.tr("Total"), total.asset(), amounts.format(total.amount(), total.asset()),
                               amounts.format(total.usdCents(), "USD")], None, "BnTableTotal")
            if table.size() == 0:
                table.note(lang.tr("Nothing in this section."))
            body.add(table.component())
            printed.append(table.printable().caption(className(section)))
        return printed

    def reconciliation(self, body):
        def got(r):
            body.removeAll()
            body.add(FlowLayout.encloseIn(
                Label(lang.tr("No breaks") if r.clean() else lang.tr("{0} breaks", str(len(r.breaks()))),
                      "BnBadgeGood" if r.clean() else "BnBadgeBad"),
                Label(lang.tr("As of {0}", when(r.at())), "BnCellMuted")))
            body.add(ui.muted(lang.tr("Each control account against the sum of its subledger. "
                                      "A difference is a break and is shown in red.")))
            controls = Table(["Asset", "Code", "Account", "Control", "Subledger", "Difference"], [2, 2, 6, 3, 3, 3],
                             [False, False, False, True, True, True])
            for c in r.controls():
                controls.add([c.asset(), c.code(), c.name(), amounts.format(c.control(), c.asset()),
                              amounts.format(c.subledger(), c.asset()), amounts.format(c.difference(), c.asset())],
                             None, "BnTableRow" if c.difference() == 0 else "BnTableRowBad")
            body.add(controls.component())
            body.add(ui.section("Breaks"))
            breaks = Table(["Type", "Asset", "Reference", "Expected", "Actual", "Difference"], [3, 2, 5, 3, 3, 3],
                           [False, False, False, True, True, True])
            for b in r.breaks():
                breaks.add([b.type(), b.asset(), b.reference(), amounts.format(b.expected(), b.asset()),
                            amounts.format(b.actual(), b.asset()), amounts.format(b.difference(), b.asset())],
                           None, "BnTableRowBad")
            if len(r.breaks()) == 0:
                breaks.note(lang.tr("Every control account agrees with its subledger."))
            body.add(breaks.component())
            self.done(body)

        api.books().reconciliation(net.to(got, self.failed(body, lambda: self.reconciliation(body))))

    def periods(self, body):
        def got(found):
            body.removeAll()
            body.add(ui.muted(lang.tr("Closing a period moves revenue and expense into "
                                      "retained earnings and locks every entry up to its date.")))
            table = Table(["Period", "Closed through", "Closed by", "Closed at", "Entries"], [2, 4, 5, 4, 2],
                          [False, False, False, False, True])
            for p in found:
                table.add(["#" + str(p.seq()), when(p.closedThrough()), p.closedBy(), when(p.closedAt()),
                           str(0 if p.entries() is None else len(p.entries()))])
            if len(found) == 0:
                table.note(lang.tr("No period has been closed yet."))
            body.add(table.component())
            if self.admin:
                close = ui.primary("Close the books through now")

                def closing(evt):
                    password = _password()
                    go = Command(lang.tr("Close period"))
                    if Dialog.show(lang.tr("Close period"), BoxLayout.encloseY(password), go,
                                   Command(lang.tr("Cancel"))) != go:
                        return
                    api.admin().closePeriod(ClosePeriodDto(System.currentTimeMillis(), password.getText()),
                                            net.to(lambda p: self.periods(body), _notDone))

                close.addActionListener(closing)
                body.add(close)
            self.done(body)

        api.books().periods(net.to(got, self.failed(body, lambda: self.periods(body))))

    # -- Approvals --------------------------------------------------------

    def approvals(self, body):
        def got(found):
            body.removeAll()
            body.add(ui.muted(lang.tr("Maker-checker: an adjustment or a reversal raised by one "
                                      "administrator is posted only when another approves it.")))
            table = Table(["Raised", "Type", "Maker", "Amount", "Memo", "Status"], [3, 3, 5, 3, 5, 3],
                          [False, False, False, True, False, False])
            for a in found:
                if a.amount() == 0:
                    amount = "" if a.entryId() is None or len(a.entryId()) == 0 else shortId(a.entryId())
                else:
                    amount = amounts.format(a.amount(), a.asset())
                pending = a.status() == "PENDING"
                table.add([when(a.createdAt()), kindName(a.kind()), a.maker(), amount, a.memo(),
                           statusName(a.status())], self._decider(body, a) if pending else None,
                          "BnTableRowWarn" if pending else "BnTableRow")
            if len(found) == 0:
                table.note(lang.tr("Nothing waiting."))
            body.add(table.component())
            self.done(body)

        api.admin().approvals(net.to(got, self.failed(body, lambda: self.approvals(body))))

    def _decider(self, body, a):
        return lambda: self.decide(body, a)

    def decide(self, body, a):
        reason = ui.field("Reason", TextField.ANY)
        password = _password()
        approve = Command(lang.tr("Approve"))
        reject = Command(lang.tr("Reject"))
        picked = Dialog.show(lang.tr("Decide"), BoxLayout.encloseY(
            ui.muted(lang.tr("{0} raised by {1}", kindName(a.kind()), a.maker())),
            ui.muted("" if a.memo() is None else a.memo()), reason, password),
            [approve, reject, Command(lang.tr("Cancel"))])
        if picked != approve and picked != reject:
            return
        decision = DecisionDto(password.getText(), reason.getText())
        decided = net.to(lambda result: self.approvals(body), _notDone)
        if picked == approve:
            api.admin().approve(a.id(), decision, decided)
        else:
            api.admin().reject(a.id(), decision, decided)

    # -- Audit ------------------------------------------------------------

    def chain(self, body):
        def retry():
            self.chain(body)

        def gotChain(c):
            api.audit().events(None, "80", net.to(lambda found: self._fillChain(body, c, found),
                                                  self.failed(body, retry)))

        api.audit().chain(net.to(gotChain, self.failed(body, retry)))

    def _fillChain(self, body, c, found):
        body.removeAll()
        status = lang.tr("Intact") if c.intact() else lang.tr("Broken at #{0}", str(c.firstBrokenSeq()))
        body.add(FlowLayout.encloseIn(Label(status, "BnBadgeGood" if c.intact() else "BnBadgeBad")))
        facts = Container(GridLayout(1 if self.wide else 3, 3 if self.wide else 1))
        facts.add(_fact("Links checked", str(c.checked())))
        facts.add(_fact("Head", "#" + str(c.headSeq())))
        facts.add(_fact("Head hash", _shortHash(c.headHash())))
        body.add(facts)
        body.add(ui.copyable(lang.tr("Head hash"), c.headHash(), False))
        for problem in c.problems():
            body.add(ui.row(lang.tr("Problem"), problem, None, None, None))
        body.add(ui.muted(lang.tr("Each event's hash covers its own fields and the "
                                  "hash before it, so changing any row breaks every link after it.")))
        rows = self.events(body, found, -1 if c.intact() else c.firstBrokenSeq())
        _printButton(body, lambda: printout.Printout(lang.tr("Audit chain"), System.currentTimeMillis())
                     .fact(lang.tr("Status"), status)
                     .fact(lang.tr("Links checked"), str(c.checked()))
                     .fact(lang.tr("Head"), "#" + str(c.headSeq()))
                     .fact(lang.tr("Head hash"), c.headHash())
                     .add(rows))
        self.done(body)

    def events(self, body, found, broken):
        """The audit events in a DataGrid: a chain runs to thousands of rows,
        which the grid draws without a component per cell."""
        translated = [lang.tr(h) for h in ("#", "Time", "Actor", "Action", "Subject", "Previous hash", "Hash")]
        printable = printout.Section(None, translated, [1, 3, 4, 4, 4, 3, 3],
                                     [True, False, False, False, False, False, False])
        data = []
        for e in found:
            data.append([e.seq(), when(e.at()), e.actor(), e.action(), e.subject(), _shortHash(e.prevHash()),
                         _shortHash(e.hash())])
            printable.row(str(e.seq()), when(e.at()), e.actor(), e.action(), e.subject(), _shortHash(e.prevHash()),
                          _shortHash(e.hash()))
        if len(found) == 0:
            printable.note(lang.tr("No events."))
        grid = DataGrid(DefaultTableModel(translated, data, False))
        grid.getColumn(0).setKind(GridColumn.Kind.NUMBER).setWidthMM(12.0)
        grid.getColumn(1).setWidthMM(30.0)
        for column in range(2, 5):
            grid.getColumn(column).setFlex(1).setMinWidthMM(26.0)
        grid.getColumn(5).setWidthMM(24.0)
        grid.getColumn(6).setWidthMM(24.0)
        grid.setFrozenColumns(1)
        grid.setEmptyText(lang.tr("No events."))
        grid.setDefaultRenderer(_BrokenRow(broken, UIManager.getInstance().getComponentStyle(
            "BnTableRowBad").getBgColor()))
        grid.setPreferredH(CN.convertToPixels(110.0 if self.wide else 90.0))
        search = ui.field("Filter by actor, action or subject", TextField.ANY)

        def filtered(kind, index):
            needle = search.getText().strip().lower()
            if len(needle) == 0:
                grid.setFilter(None)
                return

            def keep(row):
                for column in range(2, 5):
                    v = row.getValue(column)
                    if v is not None and needle in str(v).lower():
                        return True
                return False

            grid.setFilter(keep)

        search.addDataChangedListener(filtered)
        body.add(search)
        body.add(grid)
        if broken >= 0:
            for row in range(grid.getRowCount()):
                seq = grid.getValueAt(row, grid.getColumn(0))
                if seq is not None and int(str(seq)) == broken:
                    grid.scrollToCell(row, 0)
                    break
        return printable

    def trail(self, body, subject):
        body.removeAll()
        field = ui.field("Entry id, account id or e-mail", TextField.ANY)
        field.setText(subject)
        find = ui.primary("Show trail")
        search = Container(BorderLayout())
        search.add(BorderLayout.CENTER, field)
        search.add(BorderLayout.EAST, find)
        body.add(search)
        results = Container(BoxLayout.y())
        body.add(results)
        find.addActionListener(lambda evt: self.loadTrail(results, field.getText().strip()))
        if len(subject) > 0:
            self.loadTrail(results, subject)
        else:
            results.add(ui.muted(lang.tr("Every event that names the subject, oldest first.")))
        self.done(body)

    def loadTrail(self, results, subject):
        ui.loading(results)

        def got(found):
            results.removeAll()
            rows = self.events(results, found, -1)
            _printButton(results, lambda: printout.Printout(lang.tr("Audit trail"), System.currentTimeMillis())
                         .fact(lang.tr("Subject"), subject).add(rows))
            self.done(results)

        api.audit().trail(subject, net.to(got, self.failed(results, lambda: self.loadTrail(results, subject))))

    def accessLog(self, body):
        def got(found):
            body.removeAll()
            body.add(ui.muted(lang.tr("Every read of the books and the audit log by staff is "
                                      "itself an audit event.")))
            table = Table(["Time", "Staff member", "Action", "Subject", "Address"], [3, 5, 4, 5, 3],
                          [False, False, False, False, False])
            for e in found:
                table.add([when(e.at()), e.actor(), e.action(), e.subject(), e.address()])
            if len(found) == 0:
                table.note(lang.tr("No events."))
            body.add(table.component())
            rows = table.printable()
            _printButton(body, lambda: printout.Printout(lang.tr("Access log"), System.currentTimeMillis()).add(rows))
            self.done(body)

        api.audit().accessLog("100", net.to(got, self.failed(body, lambda: self.accessLog(body))))

    def evidence(self, body):
        body.removeAll()
        body.add(ui.muted(lang.tr("A signed-off copy for an external auditor: the file, who "
                                  "made it and when, and its SHA-256 so it can be checked later.")))
        result = Container(BoxLayout.y())
        for name, label in (("journal", "Journal"), ("trial-balance", "Trial balance"),
                            ("audit-chain", "Audit chain")):
            csv = ui.secondary("CSV")
            csv.addActionListener(self._exporter(result, name, "csv"))
            json = ui.secondary("JSON")
            json.addActionListener(self._exporter(result, name, "json"))
            row = Container(BorderLayout(), "BnRow")
            row.add(BorderLayout.CENTER, Label(lang.tr(label), "BnRowTitle"))
            row.add(BorderLayout.EAST, BoxLayout.encloseX(csv, json))
            body.add(row)
        body.add(result)
        self.done(body)

    def _exporter(self, result, name, kind):
        return lambda evt: self.export(result, name, kind)

    def export(self, result, name, kind):
        ui.loading(result)

        def got(e):
            result.removeAll()
            file = e.name() + "." + e.format()
            result.add(ui.row(file, lang.tr("Made by {0}, {1}", e.generatedBy(), when(e.generatedAt())),
                              lang.tr("Saved"), "BnBadgeGood", None))
            result.add(ui.copyable("SHA-256", e.sha256(), False))
            preview = TextArea(_head(e.content()))
            preview.setEditable(False)
            preview.setUIID("BnCode")
            preview.setRows(8)
            result.add(preview)
            _printButton(result, lambda: evidencePrintout(e))
            _save(file, e.content())
            self.done(result)

        api.audit().evidence(name, kind, None, net.to(got, self.failed(result, lambda: self.export(result, name, kind))))


def _indexOf(translated):
    for index in range(len(SECTIONS)):
        if lang.tr(SECTIONS[index]) == translated:
            return index
    return 0


def _indexOfSection(name):
    for index in range(len(SECTIONS)):
        if SECTIONS[index] == name:
            return index
    return 0


def _panel(title, chart):
    box = Container(BoxLayout.y(), "BnPanel")
    box.add(Label(lang.tr(title), "BnPanelTitle"))
    box.add(chart)
    return box


def _tile(tiles, caption):
    tile = Container(BoxLayout.y(), "BnTile")
    value = Label("...", "BnTileValue")
    tile.add(value)
    tile.add(Label(lang.tr(caption), "BnTileLabel"))
    tiles.add(tile)
    return value


def _state(value, good, yes, no):
    value.setText(lang.tr(yes if good else no))
    value.setUIID("BnTileValueGood" if good else "BnTileValueBad")
    value.getParent().revalidate()


def _toastFor(a):
    ui.toast("Posted." if a.status() == "EXECUTED" else "Sent for approval.")


def _notDone(status, message):
    Dialog.show(lang.tr("Not done"), lang.tr(message), lang.tr("OK"), None)


def _tLine(left, right, uiid):
    line = Container(BorderLayout(), uiid)
    line.add(BorderLayout.CENTER, Label(left, "BnCell"))
    line.add(BorderLayout.EAST, Label(right, "BnCellNum"))
    return line


def _save(file, content):
    fs = FileSystemStorage.getInstance()
    path = fs.getAppHomePath() + file
    out = None
    try:
        out = fs.openOutputStream(path)
        out.write(content.encode("utf-8"))
    except Exception:
        ui.toast("Could not save the file.")
        return
    finally:
        Util.cleanup(out)
    CN.execute(path)


def evidencePrintout(e):
    p = printout.Printout(lang.tr("Evidence"), System.currentTimeMillis()) \
        .fact(lang.tr("File"), e.name() + "." + e.format()) \
        .fact(lang.tr("Made by"), e.generatedBy() + ", " + when(e.generatedAt())) \
        .fact("SHA-256", e.sha256())
    file = p.section(None, [e.name() + "." + e.format()], [1], [False])
    content = "" if e.content() is None else e.content()
    start = 0
    while start < len(content):
        end = content.find("\n", start)
        if end < 0:
            end = len(content)
        file.row(content[start:end])
        start = end + 1
    return p


def _printButton(body, source):
    button = printout.button(source)
    if button is not None:
        body.add(FlowLayout.encloseIn(button))


def _head(content):
    lines = 0
    for index in range(len(content)):
        if content[index] == "\n":
            lines += 1
            if lines == 12:
                return content[:index] + "\n..."
    return content


def _fact(label, value):
    box = Container(BoxLayout.y(), "BnFact")
    box.add(Label(lang.tr(label), "BnFactLabel"))
    v = Label("-" if value is None or len(value) == 0 else value, "BnFactValue")
    v.setEndsWith3Points(True)
    box.add(v)
    return box


def _password():
    field = TextField("", lang.tr("Your password"), 20, TextArea.PASSWORD)
    field.setUIID("BnField")
    return field


def _dr(units, asset):
    return "" if units == 0 else amounts.format(units, asset)


def _owner(owner):
    return "" if owner is None or len(owner) == 0 or owner.startswith("@") else " (" + owner + ")"


def shortId(value):
    if value is None:
        return ""
    return value if len(value) <= 8 else value[:8]


def _shortHash(value):
    if value is None:
        return ""
    return value if len(value) <= 10 else value[:10]


def when(millis):
    return "" if millis <= 0 else SimpleDateFormat("yyyy-MM-dd HH:mm").format(Date(millis))


def _side(normal):
    return lang.tr("debit" if normal == "DEBIT" else "credit")


def className(c):
    if c == "ASSET" or c == "ASSETS":
        return lang.tr("Assets")
    if c == "LIABILITY" or c == "LIABILITIES":
        return lang.tr("Liabilities")
    if c == "EQUITY":
        return lang.tr("Equity")
    if c == "REVENUE":
        return lang.tr("Revenue")
    if c == "EXPENSE" or c == "EXPENSES":
        return lang.tr("Expenses")
    return c


def statusName(s):
    if s == "PENDING":
        return lang.tr("Pending")
    if s == "EXECUTED":
        return lang.tr("Approved")
    if s == "REJECTED":
        return lang.tr("Rejected")
    return s


_KINDS = {"TRANSFER": "Transfer", "DEPOSIT": "Deposit", "WITHDRAWAL": "Withdrawal", "TRADE": "Trade",
          "ADJUSTMENT": "Adjustment", "REVERSAL": "Reversal", "CLOSING": "Closing entry", "CAPITAL": "Capital",
          "ORDER_HOLD": "Order hold", "ORDER_RELEASE": "Order release", "CRYPTO_OUT": "Crypto withdrawal"}


def kindName(k):
    if k is None:
        return ""
    return lang.tr(_KINDS[k]) if k in _KINDS else k
