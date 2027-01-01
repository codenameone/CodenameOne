# Python twin of grid-sheet.
from java.com.codename1.ui.table import DataGrid


def snippet(model, Highlights):
    # tag::grid-sheet[]
    grid = DataGrid(model)
    grid.setStriped(False)
    grid.setGridLines(True, True)
    grid.setRowNumbersVisible(True)
    grid.setSelectionMode(DataGrid.SelectionMode.CELL_RANGE)
    # The title and the headings stay on the screen, and so does the first column.
    grid.setFrozenRows(2)
    grid.setFrozenColumns(1)
    grid.setMergedCells([[0, 0, 0, 4]])
    grid.setRowHeightMM(0, 12)
    highlights = Highlights()
    for i in range(1, grid.getColumnCount()):
        grid.getColumn(i).setStyler(highlights)
    # end::grid-sheet[]
