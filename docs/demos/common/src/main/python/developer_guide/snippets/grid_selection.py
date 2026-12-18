# Python twin of grid-selection.
from java.com.codename1.ui.table import DataGrid
from java.java.lang import System

ORDER = 0


def snippet(grid):
    # tag::grid-selection[]
    grid.setSelectionMode(DataGrid.SelectionMode.MULTIPLE_ROWS)

    def on_selection(oldRow, newRow):
        rows = grid.getSelectedRows()
        System.out.println(str(len(rows)) + " selected")

    grid.addSelectionListener(on_selection)

    # A double tap, or Enter, on a row that isn't edited.
    def on_open(e):
        modelRow = grid.getModelRow(grid.getSelectedRow())
        System.out.println("open " + str(grid.getTableModel().getValueAt(modelRow, ORDER)))

    grid.addActionListener(on_open)
    # end::grid-selection[]
