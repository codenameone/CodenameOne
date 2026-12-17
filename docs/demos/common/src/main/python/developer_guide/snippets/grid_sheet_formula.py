# Python twin of grid-sheet-formula.
from java.com.codename1.spreadsheet import Workbook


def snippet():
    # tag::grid-sheet-formula[]
    book = Workbook()
    sheet = book.addSheet("Orders")
    sheet.addRow("Item", "Units", "Price", "Total")
    sheet.addRow("Bolt", 40.0, 0.25)
    sheet.addRow("Bracket", 12.0, 3.5)
    sheet.setCellFormula("D2", "=B2*C2")
    sheet.setCellFormula("D3", "=B3*C3")
    sheet.setCellFormula("D4", "=SUM(D2:D3)")
    sheet.setCellFormat(3, 3, "#,##0.00")

    total = sheet.getCellValue("D4")      # 52.0
    sheet.setCellValue("B2", 100.0)
    total = sheet.getCellValue("D4")      # 67.0
    shown = sheet.getCellText(3, 3)       # "67.00"
    # end::grid-sheet-formula[]
