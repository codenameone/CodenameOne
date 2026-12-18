# Python twin of grid-sheet-open.
from java.com.codename1.spreadsheet import Workbook
from java.com.codename1.ui.table import DataGrid


def snippet(input):
    # tag::grid-sheet-open[]
    book = Workbook.read(input, Workbook.Format.XLSX)
    sheet = book.getSheet(0)
    sheet.setHeaderRow(True)

    grid = DataGrid(sheet)
    grid.setColumns(sheet.createColumns())
    # end::grid-sheet-open[]
