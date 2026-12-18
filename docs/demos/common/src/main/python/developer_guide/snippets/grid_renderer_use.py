# Python twin of grid-renderer-use.
from java.com.codename1.ui.table import DefaultGridCellRenderer, GridCellRenderer
from java.java.lang import Boolean

# Column indexes of the grid this snippet configures.
SHIPPED = 0
AMOUNT = 1
PAID = 2


# The ProgressRenderer of grid-renderer, here so this twin stands alone.
class ProgressRenderer(GridCellRenderer):
    def paint(self, g, cell, x, y, width, height):
        pass

    def getPreferredWidth(self, cell):
        return 0


# tag::grid-renderer-use[]
def use_renderers(grid):
    grid.getColumn(SHIPPED).setRenderer(ProgressRenderer())

    # A renderer that changes one thing: unpaid amounts in red.
    class UnpaidRed(DefaultGridCellRenderer):
        def textColor(self, cell, defaultColor):
            if cell.isGroupRow() or cell.isRowSelected():
                return defaultColor
            modelRow = cell.getGrid().getModelRow(cell.getRow())
            paid = cell.getGrid().getTableModel().getValueAt(modelRow, PAID)
            return 0xc62828 if Boolean.FALSE.equals(paid) else defaultColor

    grid.getColumn(AMOUNT).setRenderer(UnpaidRed())
# end::grid-renderer-use[]
