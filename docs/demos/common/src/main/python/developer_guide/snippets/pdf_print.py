# Python twin of pdf-print (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import FileSystemStorage
from java.com.codename1.printing import Printer


def snippet():
    # tag::pdf-print[]
    path = FileSystemStorage.getInstance().getAppHomePath() + "invoice-1042.pdf"
    if Printer.isPrintingSupported():
        Printer.printPDF(path, None)
    # end::pdf-print[]
