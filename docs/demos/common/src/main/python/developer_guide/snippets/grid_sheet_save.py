# Python twin of grid-sheet-save.
from java.com.codename1.spreadsheet import Workbook


def snippet(grid, output):
    # tag::grid-sheet-save[]
    book = Workbook.fromGrid(grid)
    book.write(output, Workbook.Format.XLSX)
    # end::grid-sheet-save[]
