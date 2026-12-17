# Python twin of pdf-rtl (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Util
from java.com.codename1.pdf import PdfDocument, PdfFont, PdfLayout, PdfPageSize, PdfParagraph
from java.com.codename1.ui import CN


def snippet():
    # tag::pdf-rtl[]
    hebrewAndArabic = PdfFont.loadTrueType(
            Util.readInputStream(CN.getResourceAsStream("/NotoSansHebrewArabic.ttf")))
    layout = PdfLayout(PdfDocument(), PdfPageSize.A4, 48)
    layout.add(PdfParagraph("\u05e9\u05dc\u05d5\u05dd \u05e2\u05d5\u05dc\u05dd (Hello world)",
            hebrewAndArabic, 14))
    layout.add(PdfParagraph("\u0645\u0631\u062d\u0628\u0627 \u0628\u0627\u0644\u0639\u0627\u0644\u0645",
            hebrewAndArabic, 14).setAlignment(PdfParagraph.ALIGN_JUSTIFY))
    # end::pdf-rtl[]
