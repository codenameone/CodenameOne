"""A table of rows under a header, with columns in proportion to their
weights. Too wide for the screen, it scrolls sideways. Every row also goes
into a printable section, so a table on the screen prints as it shows."""
from java.com.codename1.ui import CN, Button, Container, Label
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.table import TableLayout

from bastion.ui import lang, printout

MM_PER_WEIGHT = 9.0


class _Body(Container):
    """The table's body: at least as wide as its columns need when it
    scrolls."""

    def __init__(self, least, scrolls):
        super().__init__(BoxLayout.y(), "BnTable")
        self.least = least
        self.scrolls = scrolls

    def calcPreferredSize(self):
        d = super().calcPreferredSize()
        if self.scrolls:
            d.setWidth(max(d.getWidth(), self.least))
        return d


class Table:
    def __init__(self, headers, weights, numeric, fit=False):
        self.headers = headers
        self.weights = weights
        self.numeric = numeric
        self.rows = Container(BoxLayout.y())
        total = sum(weights)
        head = self._line("BnTableHead")
        translated = [lang.tr(h) for h in headers]
        self._printable = printout.Section(None, translated, weights, numeric)
        for at in range(len(headers)):
            head.add(self._constraint(head, at),
                     _cell(translated[at], "BnCellHeadNum" if numeric[at] else "BnCellHead"))
        least = CN.convertToPixels(MM_PER_WEIGHT * total)
        scrolls = not fit and least > CN.getDisplayWidth() - CN.convertToPixels(8.0)
        body = _Body(least, scrolls)
        body.add(head)
        body.add(self.rows)
        self.outer = Container(BoxLayout.x() if scrolls else BorderLayout())
        self.outer.setScrollableX(scrolls)
        if scrolls:
            self.outer.add(body)
        else:
            self.outer.add(BorderLayout.CENTER, body)

    def component(self):
        return self.outer

    def add(self, cells, tap=None, uiid="BnTableRow", cellUiids=None):
        if uiid == "BnTableTotal":
            self._printable.total(*cells)
        else:
            self._printable.row(*cells)
        row = self._line(uiid)
        for at in range(len(cells)):
            if cellUiids is not None and cellUiids[at] is not None:
                style = cellUiids[at]
            else:
                style = "BnCellNum" if self.numeric[at] else "BnCell"
            row.add(self._constraint(row, at), _cell("" if cells[at] is None else cells[at], style))
        if tap is None:
            self.rows.add(row)
            return row
        lead = Button()
        lead.setUIID("BnRowLead")
        lead.addActionListener(lambda evt: tap())
        whole = Container(BorderLayout())
        whole.add(BorderLayout.CENTER, row)
        whole.add(BorderLayout.WEST, lead)
        whole.setLeadComponent(lead)
        self.rows.add(whole)
        return row

    def note(self, text):
        self._printable.note(text)
        row = Container(BorderLayout(), "BnTableRow")
        row.add(BorderLayout.CENTER, Label(text, "BnCellMuted"))
        self.rows.add(row)

    def printable(self):
        return self._printable

    def size(self):
        return self.rows.getComponentCount()

    def _line(self, uiid):
        layout = TableLayout(1, len(self.headers))
        layout.setGrowHorizontally(True)
        return Container(layout, uiid)

    def _constraint(self, row, column):
        c = row.getLayout().createConstraint()
        total = sum(self.weights)
        used = 0
        for at in range(column):
            used += self.weights[at] * 100 // total
        c.setWidthPercentage(100 - used if column == len(self.weights) - 1
                             else self.weights[column] * 100 // total)
        return c


def _cell(text, uiid):
    label = Label(text, uiid)
    label.setEndsWith3Points(True)
    return label
