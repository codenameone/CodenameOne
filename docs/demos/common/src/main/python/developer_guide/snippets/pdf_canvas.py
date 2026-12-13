# Python twin of pdf-canvas (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.pdf import PdfDocument, PdfFont, PdfPageSize


def canvas():
    # tag::pdf-canvas[]
    doc = PdfDocument().setTitle("Ticket")
    page = doc.addPage(PdfPageSize.A5)
    c = page.getCanvas()
    c.setFillColor(0x1565c0).fillRect(0, 0, page.getWidth(), 60)
    c.setFillColor(0xffffff).setFont(PdfFont.HELVETICA_BOLD, 20).drawText("Boarding pass", 16, 38)
    c.setStrokeColor(0x9e9e9e).setDash([4, 3], 0).drawLine(16, 120, page.getWidth() - 16, 120)
    c.setFillColor(0x212121).setFont(PdfFont.HELVETICA, 12).drawText("Gate B12, seat 14C", 16, 150)
    pdf = doc.toByteArray()
    # end::pdf-canvas[]
    return pdf
