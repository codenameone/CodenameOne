# Python twin of grid-sheet-formula-bar.
from java.com.codename1.spreadsheet import FormulaBar
from java.com.codename1.ui import Container
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.table import DataGrid


def snippet(sheet):
    # tag::grid-sheet-formula-bar[]
    sheet.setHeaderRow(True)
    grid = DataGrid(sheet)
    grid.setColumns(sheet.createColumns())
    sheetView = Container(BorderLayout())
    sheetView.add(BorderLayout.NORTH, FormulaBar(sheet, grid))
    sheetView.add(BorderLayout.CENTER, grid)
    # end::grid-sheet-formula-bar[]
