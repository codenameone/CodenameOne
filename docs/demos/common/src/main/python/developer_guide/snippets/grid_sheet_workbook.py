# Python twin of grid-sheet-workbook.
from java.com.codename1.ui import Tabs
from java.com.codename1.ui.table import DataGrid


def snippet(book):
    # tag::grid-sheet-workbook[]
    tabs = Tabs()
    for i in range(book.getSheetCount()):
        sheet = book.getSheet(i)
        sheet.setHeaderRow(True)
        grid = DataGrid(sheet)
        grid.setColumns(sheet.createColumns())
        tabs.addTab(sheet.getName(), grid)
    # end::grid-sheet-workbook[]
