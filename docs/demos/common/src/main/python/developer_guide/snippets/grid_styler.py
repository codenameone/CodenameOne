# Python twin of grid-styler.
from java.com.codename1.ui.table import GridCellStyler
from java.java.lang import Number


# tag::grid-styler[]
class Highlights(GridCellStyler):
    # Fills the best month green and puts a loss in red.
    def number(self, grid, row, column):
        v = grid.getValueAt(row, column)
        return v.doubleValue() if isinstance(v, Number) else 0

    def getTextStyle(self, grid, row, column):
        return GridCellStyler.BOLD if self.number(grid, row, column) >= 400 else 0

    def getTextColor(self, grid, row, column):
        return 0xc62828 if self.number(grid, row, column) < 0 else -1

    def getFillColor(self, grid, row, column):
        return 0xc8e6c9 if self.number(grid, row, column) >= 400 else -1

    def getAlignment(self, grid, row, column):
        return -1

    def getVerticalAlignment(self, grid, row, column):
        return -1
# end::grid-styler[]
