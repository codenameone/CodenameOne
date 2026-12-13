# Python twin of pdf-viewer (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import FileSystemStorage, Util
from java.com.codename1.pdf.ui import PdfViewer
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::pdf-viewer[]
    path = FileSystemStorage.getInstance().getAppHomePath() + "invoice-1042.pdf"
    pdf = Util.readInputStream(FileSystemStorage.getInstance().openInputStream(path))
    viewer = PdfViewer(pdf)
    form = Form("Invoice", BorderLayout())
    form.add(BorderLayout.CENTER, viewer)
    form.show()
    viewer.setPage(2)
    # end::pdf-viewer[]
