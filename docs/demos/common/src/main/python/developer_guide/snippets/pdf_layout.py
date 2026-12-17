# Python twin of pdf-layout (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import FileSystemStorage, Util
from java.com.codename1.pdf import PdfDocument, PdfFont, PdfImage, PdfLayout, PdfPageSize, PdfParagraph, PdfTable
from java.com.codename1.ui import CN


def decorate(page, number, count):
    page.getCanvas().setFont(PdfFont.HELVETICA, 9).setFillColor(0x757575) \
        .drawText("Page " + str(number) + " of " + str(count), 48, page.getHeight() - 24)


def snippet():
    # tag::pdf-layout[]
    fontTtf = Util.readInputStream(CN.getResourceAsStream("/NotoSans-Regular.ttf"))
    logoPng = Util.readInputStream(CN.getResourceAsStream("/logo.png"))
    body = PdfFont.loadTrueType(fontTtf)
    doc = PdfDocument().setTitle("Invoice 1042")
    layout = PdfLayout(doc, PdfPageSize.A4, 48)
    layout.setPageDecorator(decorate)
    layout.addImage(PdfImage.create(logoPng), 120, PdfParagraph.ALIGN_LEFT)
    layout.add(PdfParagraph("Invoice 1042", PdfFont.HELVETICA_BOLD, 22).setSpaceAfter(12))
    layout.add(PdfParagraph("Thank you for your order. Payment is due within ", body, 11)
            .append("30 days", PdfFont.HELVETICA_BOLD, 11)
            .append(". Questions? ", body, 11)
            .appendLink("Contact us", "mailto:billing@example.com", body, 11, 0x1565c0)
            .setAlignment(PdfParagraph.ALIGN_JUSTIFY))
    items = PdfTable(4, 1, 1.5).setHeaderRows(1).setFont(body, 10).setBorder(0.5, 0xbdbdbd)
    items.addCell("Item").addCell("Qty").addCell("Price")
    for i in range(1, 61):
        items.addCell("Widget " + str(i)).addCell("1").addCell("$9.90")
    layout.add(items)
    layout.finish()
    path = FileSystemStorage.getInstance().getAppHomePath() + "invoice-1042.pdf"
    out = FileSystemStorage.getInstance().openOutputStream(path)
    try:
        doc.save(out)
    finally:
        Util.cleanup(out)
    # end::pdf-layout[]
