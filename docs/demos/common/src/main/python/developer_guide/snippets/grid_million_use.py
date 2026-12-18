# Python twin of grid-million-use.
from java.com.codename1.l10n import L10NManager
from java.com.codename1.ui.table import AbstractTableModel
from java.com.codename1.ui.table import DataGrid
from java.com.codename1.ui.table import GridFormatter
from java.java.lang import Boolean, Math, Number
from java.java.text import SimpleDateFormat
from java.java.util import Date, TimeZone


# The Ledger model of grid-million, here so this twin stands alone.
class Ledger(AbstractTableModel):
    # A million rows computed when they're painted: nothing is stored.
    def getRowCount(self):
        return 1000000

    def getColumnCount(self):
        return 3

    def getColumnName(self, i):
        return "Entry" if i == 0 else ("Account" if i == 1 else "Balance")

    def isCellEditable(self, row, column):
        return False

    def getValueAt(self, row, column):
        if column == 0:
            return row + 1
        if column == 1:
            return "ACC-" + str(1000 + row % 997)
        return (row * 7919 % 200000) / 100.0 - 1000

    def setValueAt(self, row, column, o):
        pass

    # The rows never change, so there is no one to tell.
    def addDataChangeListener(self, d):
        pass

    def removeDataChangeListener(self, d):
        pass


# The Money formatter of grid-formatter.
class Money(GridFormatter):
    # Amounts with a currency sign and two decimals, read back without them.
    def format(self, value):
        if not isinstance(value, Number):
            return ""
        d = value.doubleValue()
        cents = Math.round(Math.abs(d) * 100)
        fraction = str(100 + cents % 100)[1:]
        whole = L10NManager.getInstance().format(int(cents // 100))
        return ("-$" if d < 0 else "$") + whole + "." + fraction

    def parse(self, text, previous):
        digits = ""
        for c in text:
            if "0" <= c <= "9" or c == "." or c == "-":
                digits += c
        try:
            return float(digits)
        except ValueError:
            return previous


class Day(GridFormatter):
    # Dates as day, month and year, in a zone of the app's choosing.
    def __init__(self):
        super().__init__()
        self.dayFormat = SimpleDateFormat("MMM d, yyyy")
        self.dayFormat.setTimeZone(TimeZone.getTimeZone("UTC"))

    def format(self, value):
        return self.dayFormat.format(value) if isinstance(value, Date) else ""

    def parse(self, text, previous):
        return previous


# tag::grid-million-use[]
def million():
    grid = DataGrid(Ledger())
    grid.getColumn(1).setFlex(1)
    grid.getColumn(2).setFormatter(Money())
# end::grid-million-use[]
