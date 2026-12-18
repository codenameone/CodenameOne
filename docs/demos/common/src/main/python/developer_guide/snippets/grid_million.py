# Python twin of grid-million.
from java.com.codename1.ui.table import AbstractTableModel


# tag::grid-million[]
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
# end::grid-million[]
