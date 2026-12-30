# Python twin of grid-sheet-pdf.
from java.com.codename1.pdf import PdfPageSize
from java.com.codename1.spreadsheet import SheetPdfExport


def snippet(book, output):
    # tag::grid-sheet-pdf[]
    pdf = SheetPdfExport.toPdf(book, PdfPageSize.A4)
    pdf.save(output)
    # end::grid-sheet-pdf[]
