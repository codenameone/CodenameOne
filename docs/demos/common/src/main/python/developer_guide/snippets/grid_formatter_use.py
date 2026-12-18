# Python twin of grid-formatter-use.
from java.com.codename1.l10n import L10NManager
from java.com.codename1.ui.table import DataGrid
from java.com.codename1.ui.table import GridFormatter
from java.java.lang import Boolean, Math, Number
from java.java.text import SimpleDateFormat
from java.java.util import Date, TimeZone


# Column indexes of the orders grid.
PLACED = 3
AMOUNT = 4


# The Money and Day formatters of grid-formatter, here so this twin stands alone.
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


# tag::grid-formatter-use[]
def use_formatters(grid):
    grid.getColumn(AMOUNT).setFormatter(Money())
    grid.getColumn(PLACED).setFormatter(Day()).setEditable(False)
# end::grid-formatter-use[]
