# Python twin of grid-sheet-chart.
from java.com.codename1.spreadsheet import SheetChart, Workbook


def snippet(book, output):
    # tag::grid-sheet-chart[]
    sheet = book.getSheet("Budget")
    sheet.addChart(SheetChart(SheetChart.COLUMN, 0, 0, 4, 2)
            .withTitle("Planned and spent")
            .withPlace(6, 0, 15, 6))
    book.write(output, Workbook.Format.XLSX)
    # end::grid-sheet-chart[]
