# Python twin of grid-sheet-password.
from java.com.codename1.spreadsheet import Workbook


def snippet(input, output):
    # tag::grid-sheet-password[]
    book = Workbook.read(input, Workbook.Format.XLSX, "correct horse")
    book.getSheet(0).setCellValue("B2", 4200.0)
    book.write(output, Workbook.Format.XLSX, "correct horse")
    # end::grid-sheet-password[]
